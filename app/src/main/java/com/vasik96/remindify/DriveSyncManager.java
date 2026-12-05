package com.vasik96.remindify;

import android.accounts.Account;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.api.client.http.ByteArrayContent;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.DriveScopes;
import com.google.api.services.drive.model.File;
import com.google.api.services.drive.model.FileList;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DriveSyncManager {

    private static final String TAG = "DriveSyncManager";
    private static final String FILE_NAME = "reminders.json";
    private static final String PREFS = "drive_prefs";
    private static final String KEY_LINKED = "drive_linked";
    private static final String KEY_EMAIL = "drive_email";

    public interface SyncCallback {
        void onSuccess(int addedCount);
        void onFailure(Exception e);
    }

    /**
     * Uploads local JSON directly to Drive (overwriting cloud file).
     * Call this on local creation, edits, and deletions.
     */
    public static void pushLocalToDrive(Context context) {
        if (!isLinked(context)) return;

        String email = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_EMAIL, null);
        if (email == null) return;

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                Account account = new Account(email, "com.google");
                String scope = "oauth2:" + DriveScopes.DRIVE_APPDATA;
                String accessToken = GoogleAuthUtil.getToken(context, account, scope);

                Drive driveService = new Drive.Builder(
                        new NetHttpTransport(),
                        GsonFactory.getDefaultInstance(),
                        request -> request.getHeaders().setAuthorization("Bearer " + accessToken))
                        .setApplicationName("Remindify")
                        .build();

                // Get current local array
                JSONArray localArray = FileHandling.loadRemindersFromFile(context);
                ByteArrayContent content = new ByteArrayContent(
                        "application/json",
                        localArray.toString().getBytes(StandardCharsets.UTF_8)
                );

                // Find existing file on Drive
                FileList fileList = driveService.files().list()
                        .setSpaces("appDataFolder")
                        .setQ("name = '" + FILE_NAME + "' and trashed = false")
                        .setFields("files(id)")
                        .execute();

                if (!fileList.getFiles().isEmpty()) {
                    String fileId = fileList.getFiles().get(0).getId();
                    driveService.files().update(fileId, null, content).execute();
                } else {
                    File fileMetadata = new File();
                    fileMetadata.setName(FILE_NAME);
                    fileMetadata.setParents(Collections.singletonList("appDataFolder"));
                    driveService.files().create(fileMetadata, content).execute();
                }

                Log.d(TAG, "Successfully pushed local updates to Google Drive");

            } catch (Exception e) {
                Log.e(TAG, "Failed to push local updates to Google Drive", e);
            } finally {
                executor.shutdown();
            }
        });
    }

    /**
     * Performs a 2-way merge between local reminders and Google Drive AppData reminders.
     * Use this mainly on App Start, Manual Refresh, or initial Sign-In.
     */
    public static void syncReminders(Context context, SyncCallback callback) {
        if (FirestoreSyncManager.isMigrated(context)) {
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() -> callback.onSuccess(0));
            }
            return;
        }

        if (!isLinked(context)) {
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() ->
                        callback.onFailure(new IllegalStateException("Google account not connected"))
                );
            }
            return;
        }

        String email = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_EMAIL, null);

        if (email == null) {
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() ->
                        callback.onFailure(new IllegalStateException("Account email not found"))
                );
            }
            return;
        }

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                Account account = new Account(email, "com.google");
                String scope = "oauth2:" + DriveScopes.DRIVE_APPDATA;

                String accessToken = GoogleAuthUtil.getToken(context, account, scope);

                Drive driveService = new Drive.Builder(
                        new NetHttpTransport(),
                        GsonFactory.getDefaultInstance(),
                        request -> request.getHeaders().setAuthorization("Bearer " + accessToken))
                        .setApplicationName("Remindify")
                        .build();

                FileList fileList = driveService.files().list()
                        .setSpaces("appDataFolder")
                        .setQ("name = '" + FILE_NAME + "' and trashed = false")
                        .setFields("files(id, name)")
                        .execute();

                JSONArray remoteJsonArray = new JSONArray();
                String fileId = null;

                if (!fileList.getFiles().isEmpty()) {
                    File file = fileList.getFiles().get(0);
                    fileId = file.getId();

                    ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
                    driveService.files().get(fileId).executeMediaAndDownloadTo(outputStream);
                    String remoteJsonStr = outputStream.toString(StandardCharsets.UTF_8.name());

                    if (!remoteJsonStr.trim().isEmpty()) {
                        remoteJsonArray = new JSONArray(remoteJsonStr);
                    }
                }

                JSONArray localJsonArray = FileHandling.loadRemindersFromFile(context);

                Set<String> existingIds = new HashSet<>();
                JSONArray mergedArray = new JSONArray();

                for (int i = 0; i < localJsonArray.length(); i++) {
                    JSONObject obj = localJsonArray.getJSONObject(i);
                    String id = obj.optString("id", null);
                    if (id != null && !id.isEmpty()) {
                        existingIds.add(id);
                    }
                    mergedArray.put(obj);
                }

                int newlyAddedFromDrive = 0;
                for (int i = 0; i < remoteJsonArray.length(); i++) {
                    JSONObject obj = remoteJsonArray.getJSONObject(i);
                    String id = obj.optString("id", null);
                    if (id != null && !existingIds.contains(id)) {
                        mergedArray.put(obj);
                        existingIds.add(id);
                        newlyAddedFromDrive++;
                    }
                }

                // Pass false so saving locally doesn't trigger another sync callback loop!
                FileHandling.overwriteRemindersToFile(context, mergedArray, false);
                NotificationScheduler.scheduleNotificationsAfterBoot(context);
                ClosestReminderWidget.updateWidgetDetails(context);

                ByteArrayContent content = new ByteArrayContent(
                        "application/json",
                        mergedArray.toString().getBytes(StandardCharsets.UTF_8)
                );

                if (fileId == null) {
                    File fileMetadata = new File();
                    fileMetadata.setName(FILE_NAME);
                    fileMetadata.setParents(Collections.singletonList("appDataFolder"));

                    driveService.files().create(fileMetadata, content)
                            .setFields("id")
                            .execute();
                } else {
                    driveService.files().update(fileId, null, content).execute();
                }

                int finalAddedCount = newlyAddedFromDrive;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (callback != null) {
                        callback.onSuccess(finalAddedCount);
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "Failed to sync reminders with Google Drive", e);
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (callback != null) {
                        callback.onFailure(e);
                    }
                });
            } finally {
                executor.shutdown();
            }
        });
    }

    public static boolean isLinked(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_LINKED, false);
    }
}
