package com.vasik96.remindify.ui.notes;

import android.content.Context;
import android.content.SharedPreferences;

public class NotesConfig {
    public static boolean is_auth_needed(Context context) {
        SharedPreferences sharedPreferences = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
        return sharedPreferences.getBoolean("notes_auth_bool", true);
    }

    public static void save_auth_value(Context context, boolean value) {
        SharedPreferences sharedPreferences = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
        sharedPreferences.edit().putBoolean("notes_auth_bool", value).apply();
    }
}
