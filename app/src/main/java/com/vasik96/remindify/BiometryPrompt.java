package com.vasik96.remindify;

import android.content.Context;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import android.widget.Toast;

import java.util.concurrent.Executor;

public class BiometryPrompt {

    private final Context context;
    private final AuthenticationCallback authenticationCallback;
    private int failedAttempts = 0;

    public BiometryPrompt(Context context, AuthenticationCallback authenticationCallback) {
        if (!(context instanceof FragmentActivity)) {
            throw new IllegalArgumentException("Context must be an instance of FragmentActivity");
        }
        this.context = context;
        this.authenticationCallback = authenticationCallback;
    }

    public void promptAuthentication() {
        Executor executor = ContextCompat.getMainExecutor(context);

        BiometricPrompt.AuthenticationCallback callback = new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                if (authenticationCallback != null) {
                    authenticationCallback.onAuthenticationSucceeded();
                }
                failedAttempts = 0;
            }

            @Override
            public void onAuthenticationError(int errorCode, CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                handleAuthenticationError(errorCode);
            }

            @Override
            public void onAuthenticationFailed() {
                super.onAuthenticationFailed();
                failedAttempts++;
                if (failedAttempts >= 5) {
                    Toast.makeText(context, R.string.biometry_failed, Toast.LENGTH_SHORT).show();
                    if (authenticationCallback != null) {
                        authenticationCallback.onAuthenticationFailed();
                    }
                }
            }
        };

        BiometricPrompt biometricPrompt = new BiometricPrompt((FragmentActivity) context, executor, callback);

        BiometricPrompt.PromptInfo.Builder promptInfoBuilder = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(context.getString(R.string.biometry_title))
                .setSubtitle(context.getString(R.string.biometry_subtitle));

        BiometricManager biometricManager = BiometricManager.from(context);
        int biometricsAvailable = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);

        if (biometricsAvailable == BiometricManager.BIOMETRIC_SUCCESS) {
            promptInfoBuilder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            promptInfoBuilder.setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        }

        BiometricPrompt.PromptInfo promptInfo = promptInfoBuilder.build();
        biometricPrompt.authenticate(promptInfo);
    }

    private void handleAuthenticationError(int errorCode) {
        switch (errorCode) {
            case BiometricPrompt.ERROR_LOCKOUT:
                Toast.makeText(context, R.string.biometry_failed, Toast.LENGTH_SHORT).show();
                if (authenticationCallback != null) {
                    authenticationCallback.onAuthenticationFailed();
                }
                failedAttempts = 0;
                break;

            case BiometricPrompt.ERROR_NEGATIVE_BUTTON:
            case BiometricPrompt.ERROR_CANCELED:
            case BiometricPrompt.ERROR_USER_CANCELED:
                if (authenticationCallback != null) {
                    authenticationCallback.onAuthenticationFailed();
                }
                break;

            default:
                if (authenticationCallback != null) {
                    authenticationCallback.onAuthenticationFailed();
                }
                break;
        }
    }

    public interface AuthenticationCallback {
        boolean onAuthenticationSucceeded();
        void onAuthenticationFailed();
    }
}
