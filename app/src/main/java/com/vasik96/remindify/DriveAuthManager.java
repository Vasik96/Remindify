package com.vasik96.remindify;

import android.accounts.Account;
import android.app.Activity;
import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.api.services.drive.DriveScopes;

import java.security.MessageDigest;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;

public class DriveAuthManager {

    private static final String TAG = "DriveAuthManager";
    private static final String PREFS = "drive_prefs";
    private static final String KEY_LINKED = "drive_linked";
    private static final String KEY_EMAIL = "drive_email";

    public interface AuthCallback {
        void onSuccess(String email);
        void onFailure();
    }

    private final AppCompatActivity activity;
    private final ActivityResultLauncher<IntentSenderRequest> driveAuthLauncher;
    private AuthCallback currentCallback;

    public DriveAuthManager(@NonNull AppCompatActivity activity) {
        this.activity = activity;

        // Register launcher in activity's result registry
        this.driveAuthLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        try {
                            AuthorizationResult ar = Identity.getAuthorizationClient(activity)
                                    .getAuthorizationResultFromIntent(result.getData());
                            onDriveAuthorized(ar);
                        } catch (ApiException e) {
                            Log.w(TAG, "Drive authorization failed, code=" + e.getStatusCode());
                            toast(R.string.drive_failed_toast);
                            notifyFailure();
                        }
                    } else {
                        Log.w(TAG, "User cancelled Drive authorization");
                        notifyFailure();
                    }
                });
    }

    /**
     * Step 1: Trigger Credential Manager bottom sheet UI
     */
    public void startSignIn(@NonNull AuthCallback callback) {
        this.currentCallback = callback;
        CredentialManager cm = CredentialManager.create(activity);

        // Generate a simple nonce required by GetGoogleIdOption
        String rawNonce = UUID.randomUUID().toString();
        String hashedNonce = hashNonce(rawNonce);

        // Use GetGoogleIdOption to force modern Credential Manager BottomSheet UI
        GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(activity.getString(R.string.default_web_client_id))
                .setNonce(hashedNonce)
                .setAutoSelectEnabled(false)
                .build();

        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build();

        cm.getCredentialAsync(
                activity,
                request,
                null,
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        Credential credential = response.getCredential();
                        if (credential instanceof CustomCredential
                                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                .equals(credential.getType())) {

                            GoogleIdTokenCredential googleIdTokenCredential =
                                    GoogleIdTokenCredential.createFrom(((CustomCredential) credential).getData());

                            String email = googleIdTokenCredential.getId();
                            String idToken = googleIdTokenCredential.getIdToken();

                            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                    .edit()
                                    .putString(KEY_EMAIL, email)
                                    .apply();

                            // Step 1.5: sign in to Firebase, then continue to the Drive step
                            firebaseSignIn(idToken, () -> requestDrivePermissions(email));

                        } else {
                            notifyFailure();
                        }
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (!(e instanceof GetCredentialCancellationException)) {
                            Log.e(TAG, "Credential Manager sign-in failed", e);
                            toast(R.string.drive_failed_toast);
                        }
                        notifyFailure();
                    }
                });
    }

    private void firebaseSignIn(String idToken, Runnable next) {
        AuthCredential firebaseCred = GoogleAuthProvider.getCredential(idToken, null);
        FirebaseAuth.getInstance().signInWithCredential(firebaseCred)
                .addOnSuccessListener(r -> {
                    Log.d(TAG, "Firebase user: " + Objects.requireNonNull(r.getUser()).getUid());
                    FirestoreSyncManager.start(activity);
                    next.run();
                })
                .addOnFailureListener(e -> {
                    // Don't block Drive while the migration is in progress
                    Log.e(TAG, "Firebase sign-in failed", e);
                    next.run();
                });
    }

    public static boolean isFirebaseSignedIn() {
        return FirebaseAuth.getInstance().getCurrentUser() != null;
    }

    /**
     * Step 2: Request Drive API scope access via Google Identity Authorization
     */
    private void requestDrivePermissions(String email) {
        AuthorizationRequest driveRequest = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(DriveScopes.DRIVE_APPDATA)))
                .setAccount(new Account(email, "com.google"))
                .build();

        Identity.getAuthorizationClient(activity)
                .authorize(driveRequest)
                .addOnSuccessListener(authorizationResult -> {
                    if (authorizationResult.hasResolution()) {
                        if (authorizationResult.getPendingIntent() != null) {
                            driveAuthLauncher.launch(new IntentSenderRequest.Builder(
                                    authorizationResult.getPendingIntent().getIntentSender()).build());
                        } else {
                            notifyFailure();
                        }
                    } else {
                        onDriveAuthorized(authorizationResult);
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Drive authorization request failed", e);
                    toast(R.string.drive_failed_toast);
                    notifyFailure();
                });
    }

    private void onDriveAuthorized(AuthorizationResult ar) {
        setLinked(true);
        toast(R.string.drive_connected_toast);

        // Auto-sync reminders right after signing in
        DriveSyncManager.syncReminders(activity, new DriveSyncManager.SyncCallback() {
            @Override
            public void onSuccess(int addedCount) {
                Log.d("DriveAuthManager", "Auto-sync completed. Added " + addedCount + " items.");
                if (currentCallback != null) {
                    String email = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .getString(KEY_EMAIL, "");
                    currentCallback.onSuccess(email);
                }
            }

            @Override
            public void onFailure(Exception e) {
                Log.w("DriveAuthManager", "Auto-sync failed on sign-in", e);
                if (currentCallback != null) {
                    String email = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .getString(KEY_EMAIL, "");
                    currentCallback.onSuccess(email); // Still report sign-in success
                }
            }
        });
    }

    public static void signOut(Context context, Runnable onComplete) {
        FirestoreSyncManager.stop(context);
        FirebaseAuth.getInstance().signOut();

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LINKED, false)
                .remove(KEY_EMAIL)
                .apply();

        CredentialManager.create(context).clearCredentialStateAsync(
                new ClearCredentialStateRequest(),
                null,
                ContextCompat.getMainExecutor(context),
                new CredentialManagerCallback<Void, ClearCredentialException>() {
                    @Override
                    public void onResult(Void result) {
                        if (onComplete != null) onComplete.run();
                    }

                    @Override
                    public void onError(@NonNull ClearCredentialException e) {
                        Log.w(TAG, "Failed to clear credential state", e);
                        if (onComplete != null) onComplete.run();
                    }
                });
    }

    private void setLinked(boolean linked) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LINKED, linked)
                .apply();
    }

    private void notifyFailure() {
        if (currentCallback != null) {
            currentCallback.onFailure();
        }
    }

    private void toast(int resId) {
        Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show();
    }

    private static String hashNonce(String rawNonce) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawNonce.getBytes());
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            return rawNonce;
        }
    }
}
