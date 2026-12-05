package com.vasik96.remindify.ui.notes;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Keeps the notes unlocked for the rest of the app session after one successful
 * biometric unlock. The lock comes back when the app is launched again (new process
 * or the main activity is closed) or after it has been in the background for 5+ minutes.
 */
public final class NotesLock implements Application.ActivityLifecycleCallbacks {

    private static final long RELOCK_AFTER_MS = 5 * 60 * 1000L;

    private static boolean unlocked = false;
    private static long backgroundSince = 0L;   // elapsedRealtime, 0 = in foreground
    private static int startedActivities = 0;

    private NotesLock() {
    }

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new NotesLock());
    }

    public static boolean isUnlocked() {
        return unlocked;
    }

    public static void markUnlocked() {
        unlocked = true;
    }

    public static void lock() {
        unlocked = false;
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        if (startedActivities++ == 0 && backgroundSince > 0) {
            if (SystemClock.elapsedRealtime() - backgroundSince >= RELOCK_AFTER_MS) lock();
            backgroundSince = 0L;
        }
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        if (--startedActivities <= 0) {
            startedActivities = 0;
            backgroundSince = SystemClock.elapsedRealtime();
        }
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        // closing the app (not a rotation / theme change) counts as the end of the launch
        if (activity.isFinishing() && !activity.isChangingConfigurations()) lock();
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }
}
