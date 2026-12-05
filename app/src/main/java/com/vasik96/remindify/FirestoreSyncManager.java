package com.vasik96.remindify;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentChange;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.WriteBatch;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public class FirestoreSyncManager {

    private static final String TAG = "FirestoreSync";
    private static final String PREFS = "firestore_prefs";
    private static final String HASH_PREFIX = "h_";   // h_<id> -> hash of last synced content
    private static final String KEY_MIGRATED = "migrated";
    private static final String KEY_UID = "uid";

    public interface ChangeListener { void onRemoteChange(); }

    private static ListenerRegistration registration;
    private static String activeUid;
    private static ChangeListener changeListener;

    public static void setChangeListener(ChangeListener l) { changeListener = l; }

    /** True once this account's local reminders have been uploaded. */
    public static boolean isMigrated(Context c) {
        return FirebaseAuth.getInstance().getCurrentUser() != null
                && prefs(c).getBoolean(KEY_MIGRATED, false);
    }

    /** Call on app start and right after Firebase sign-in. Safe to call repeatedly. */
    public static synchronized void start(Context context) {
        Context app = context.getApplicationContext();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || user.getUid().equals(activeUid)) return;

        stopListener();
        activeUid = user.getUid();

        SharedPreferences p = prefs(app);
        if (!activeUid.equals(p.getString(KEY_UID, null))) {
            // different account than last time: forget what we knew about the old one
            p.edit().clear().putString(KEY_UID, activeUid).apply();
        }

        CollectionReference col = collection(activeUid);

        if (!p.getBoolean(KEY_MIGRATED, false)) {
            Task<Void> upload = push(app);
            if (upload == null) {
                p.edit().putBoolean(KEY_MIGRATED, true).apply();
            } else {
                upload.addOnSuccessListener(v -> {
                    p.edit().putBoolean(KEY_MIGRATED, true).apply();
                    Log.d(TAG, "Initial upload finished");
                });
            }
        }

        registration = col.addSnapshotListener((snap, e) -> {
            if (e != null) { Log.w(TAG, "Listen failed", e); return; }
            if (snap != null) applyRemote(app, snap);
        });
        Log.d(TAG, "Listening for " + activeUid);
    }

    public static synchronized void stop(Context context) {
        stopListener();
        prefs(context).edit().clear().apply();
    }

    /** Called from FileHandling after every local change. */
    public static void pushAll(Context context) {
        push(context.getApplicationContext());
    }

    /* ---------------- local -> cloud ---------------- */

    private static synchronized Task<Void> push(Context app) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || !user.getUid().equals(activeUid)) return null;

        CollectionReference col = collection(user.getUid());
        SharedPreferences p = prefs(app);
        SharedPreferences.Editor ed = p.edit();
        WriteBatch batch = FirebaseFirestore.getInstance().batch();
        Set<String> localIds = new HashSet<>();
        int ops = 0;

        JSONArray local = FileHandling.loadRemindersFromFile(app);
        try {
            for (int i = 0; i < local.length(); i++) {
                JSONObject obj = local.getJSONObject(i);
                String id = obj.optString("id", "");
                if (id.isEmpty()) continue;
                localIds.add(id);

                TreeMap<String, Object> map = toMap(obj);
                String hash = hashOf(map);
                if (hash.equals(p.getString(HASH_PREFIX + id, null))) continue;   // unchanged

                Map<String, Object> data = new HashMap<>(map);
                data.put("updatedAt", FieldValue.serverTimestamp());
                batch.set(col.document(id), data);
                ed.putString(HASH_PREFIX + id, hash);
                ops++;
            }
        } catch (JSONException e) {
            Log.e(TAG, "Failed to read local reminders", e);
            return null;
        }

        // ids we synced before that are gone locally = deleted by the user
        for (String key : new ArrayList<>(p.getAll().keySet())) {
            if (!key.startsWith(HASH_PREFIX)) continue;
            String id = key.substring(HASH_PREFIX.length());
            if (!localIds.contains(id)) {
                batch.delete(col.document(id));
                ed.remove(key);
                ops++;
            }
        }

        if (ops == 0) return null;
        ed.apply();
        Log.d(TAG, "Pushing " + ops + " change(s)");
        Task<Void> task = batch.commit();
        task.addOnFailureListener(e -> Log.e(TAG, "Push failed", e));
        return task;
    }

    /* ---------------- cloud -> local ---------------- */

    private static void applyRemote(Context app, QuerySnapshot snap) {
        SharedPreferences.Editor ed = prefs(app).edit();
        JSONArray local = FileHandling.loadRemindersFromFile(app);
        List<JSONObject> items = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        boolean changed = false;

        try {
            for (int i = 0; i < local.length(); i++) {
                JSONObject o = local.getJSONObject(i);
                items.add(o);
                String id = o.optString("id", "");
                if (!id.isEmpty()) index.put(id, items.size() - 1);
            }

            for (DocumentChange ch : snap.getDocumentChanges()) {
                DocumentSnapshot d = ch.getDocument();
                if (d.getMetadata().hasPendingWrites()) continue;   // our own write, already local

                String id = d.getId();
                Integer pos = index.get(id);

                if (ch.getType() == DocumentChange.Type.REMOVED) {
                    ed.remove(HASH_PREFIX + id);
                    if (pos != null) { items.set(pos, null); index.remove(id); changed = true; }
                    continue;
                }

                Map<String, Object> data = new HashMap<>(d.getData());
                data.remove("updatedAt");
                JSONObject remote = new JSONObject(data);
                remote.put("id", id);

                if (pos != null) {
                    JSONObject localObj = items.get(pos);
                    boolean localDelivered = localObj.optBoolean("delivered", false);
                    boolean remoteDelivered = remote.optBoolean("delivered", false);
                    if (localDelivered || remoteDelivered) {
                        remote.put("delivered", true);
                    }
                }

                String hash = hashOf(toMap(remote));
                ed.putString(HASH_PREFIX + id, hash);

                if (pos == null) {
                    items.add(remote);
                    index.put(id, items.size() - 1);
                    changed = true;
                } else if (!hash.equals(hashOf(toMap(items.get(pos))))) {
                    items.set(pos, remote);
                    changed = true;
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "Failed to apply remote changes", e);
            return;
        }

        ed.apply();
        if (!changed) return;

        JSONArray out = new JSONArray();
        for (JSONObject o : items) if (o != null) out.put(o);

        FileHandling.overwriteRemindersToFile(app, out, false);   // false = don't push back
        NotificationScheduler.scheduleNotificationsAfterBoot(app);
        ClosestReminderWidget.updateWidgetDetails(app);
        if (changeListener != null) changeListener.onRemoteChange();
        Log.d(TAG, "Applied remote changes");
    }

    /* ---------------- helpers ---------------- */

    private static CollectionReference collection(String uid) {
        return FirebaseFirestore.getInstance()
                .collection("users").document(uid).collection("reminders");
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void stopListener() {
        if (registration != null) registration.remove();
        registration = null;
        activeUid = null;
    }

    private static TreeMap<String, Object> toMap(JSONObject o) throws JSONException {
        TreeMap<String, Object> m = new TreeMap<>();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            m.put(k, wrap(o.get(k)));
        }
        return m;
    }

    private static Object wrap(Object v) throws JSONException {
        if (v == JSONObject.NULL) return null;
        if (v instanceof JSONObject) return toMap((JSONObject) v);
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            List<Object> l = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) l.add(wrap(a.get(i)));
            return l;
        }
        return v;
    }

    private static String hashOf(TreeMap<String, Object> map) {
        return UUID.nameUUIDFromBytes(map.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }
}