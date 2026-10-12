package com.vasik96.remindify;

import static com.vasik96.remindify.AppThemeDialog.DARK_THEME;
import static com.vasik96.remindify.AppThemeDialog.LIGHT_THEME;
import static com.vasik96.remindify.AppThemeDialog.PREF_THEME_KEY;
import static com.vasik96.remindify.AppThemeDialog.SYSTEM_DEFAULT;
import static com.vasik96.remindify.ui.settings.SettingsFragment.WIDGET_TRANSPARENCY;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.icu.util.Calendar;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.widget.RemoteViews;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Implementation of App Widget functionality.
 */
public class ClosestReminderWidget extends AppWidgetProvider {



    public static void updateAppWidget(Context context, AppWidgetManager appWidgetManager, int appWidgetId) {
        JSONArray reminders = FileHandling.loadRemindersFromFile(context);
        ReminderItem closestReminder = getClosestReminder(reminders);

        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.closest_reminder_widget);



        //get current app theme
        SharedPreferences sharedPreferences = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);

        String currentTheme = sharedPreferences.getString(PREF_THEME_KEY, SYSTEM_DEFAULT);
        float transparency = sharedPreferences.getFloat(WIDGET_TRANSPARENCY, 0f);



        Context themedContext = context;

        switch (currentTheme) {
            case LIGHT_THEME:
                themedContext = new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Light);
                break;
            case DARK_THEME:
                themedContext = new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Dark);
                break;
            case SYSTEM_DEFAULT:
            default:
                int nightModeFlags = context.getResources().getConfiguration().uiMode &
                        Configuration.UI_MODE_NIGHT_MASK;

                if (nightModeFlags == Configuration.UI_MODE_NIGHT_YES) {
                    themedContext = new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Dark);
                }
                else if (nightModeFlags == Configuration.UI_MODE_NIGHT_NO) {
                    themedContext = new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Light);
                }
                break;
        }

        Log.d("w_theming", "[w_theming] setting widget transparency, widget is not daynight themed");


        /*
        int alpha = Math.round(transparency * 255f);

        int color_to_apply = MaterialColors.getColor(
                themedContext,
                com.google.android.material.R.attr.colorOnSecondary,
                Color.MAGENTA
        );

        color_to_apply = ColorUtils.setAlphaComponent(color_to_apply, alpha);


        views.setInt(
                android.R.id.background,
                "setBackgroundColor",
                color_to_apply
        );*/

        /*
        int alpha = Math.round(transparency * 255f);
        int colorToApply = MaterialColors.getColor(
                themedContext,
                com.google.android.material.R.attr.colorOnSecondary,
                Color.MAGENTA
        );
        colorToApply = ColorUtils.setAlphaComponent(colorToApply, alpha);

// On Android 12+ (Api 31+), setBackgroundColor works with system clipToOutline
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setInt(android.R.id.background, "setBackgroundColor", colorToApply);
        } else {
            views.setInt(android.R.id.background, "setBackgroundColor", colorToApply);
        }*/






        views.setTextViewText(R.id.appwidget_label, themedContext.getString(R.string.closest_reminder));

        if (closestReminder != null) {
            views.setTextViewText(R.id.appwidget_reminder_name, closestReminder.getName());
            views.setTextViewText(R.id.appwidget_reminder_date, closestReminder.getFormattedDate());
            views.setTextViewText(R.id.appwidget_reminder_time, closestReminder.getFormattedTime());

            int d_textColor = getWidgetTextColor(themedContext);

            views.setTextColor(R.id.appwidget_reminder_date, d_textColor);
            views.setTextColor(R.id.appwidget_reminder_time, d_textColor);
            views.setTextColor(R.id.appwidget_label, d_textColor);

            int textColor;
            if (closestReminder.isImportant()) {
                textColor = Color.RED;
            } else {
                TypedValue typedValue = new TypedValue();
                themedContext.getTheme().resolveAttribute(android.R.attr.textColorSecondary, typedValue, true);

                if (typedValue.resourceId != 0) {
                    textColor = themedContext.getColor(typedValue.resourceId);
                } else {
                    textColor = typedValue.data;
                }
            }

            views.setTextColor(R.id.appwidget_reminder_name, textColor);

            Intent intent = new Intent(context, MainActivity.class);
            intent.putExtra("WIDGET_LAUNCH", true);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.setData(Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME)));

            PendingIntent pendingIntent = PendingIntent.getActivity(
                    context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            views.setOnClickPendingIntent(android.R.id.background, pendingIntent);
            views.setOnClickPendingIntent(R.id.appwidget_reminder_name, pendingIntent);
            views.setOnClickPendingIntent(R.id.appwidget_reminder_date, pendingIntent);
            views.setOnClickPendingIntent(R.id.appwidget_reminder_time, pendingIntent);
        } else {
            views.setTextViewText(R.id.appwidget_reminder_name, "None");
            views.setTextViewText(R.id.appwidget_reminder_date, "");
            views.setTextViewText(R.id.appwidget_reminder_time, "");
        }

        appWidgetManager.updateAppWidget(appWidgetId, views);
    }



    private static int getWidgetTextColor(Context themedContext) {
        int textColor;

        TypedValue typedValue = new TypedValue();
        themedContext.getTheme().resolveAttribute(android.R.attr.textColorSecondary, typedValue, true);

        if (typedValue.resourceId != 0) {
            textColor = themedContext.getColor(typedValue.resourceId);
        } else {
            textColor = typedValue.data;
        }

        return textColor;

    }





    //returns the closest reminder from JSON
    private static ReminderItem getClosestReminder(JSONArray reminders) {
        ReminderItem closestReminder = null;
        long closestTimeDifference = Long.MAX_VALUE;

        Calendar now = Calendar.getInstance();

        for (int i = 0; i < reminders.length(); i++) {
            try {
                JSONObject reminderJSON = reminders.getJSONObject(i);
                ReminderItem reminder = ReminderItem.fromJSON(reminderJSON);


                if (reminder.isDelivered()) {
                    continue;
                }

                Calendar reminderTime = Calendar.getInstance();
                reminderTime.set(reminder.getYear(), reminder.getMonth(), reminder.getDay(),
                        reminder.getHour(), reminder.getMinute(), 0);

                long timeDifference = reminderTime.getTimeInMillis() - now.getTimeInMillis();

                if (timeDifference > 0 && timeDifference < closestTimeDifference) {
                    closestTimeDifference = timeDifference;
                    closestReminder = reminder;
                }
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }

        return closestReminder;
    }


    //method to update the widget
    public static void updateWidgetDetails(Context context) {
        AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);

        ComponentName componentName = new ComponentName(context, ClosestReminderWidget.class);
        int[] appWidgetIds = appWidgetManager.getAppWidgetIds(componentName);

        for (int appWidgetId : appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId);
        }
    }


    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        // There may be multiple widgets active, so update all of them
        for (int appWidgetId : appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId);
        }
    }

    @Override
    public void onEnabled(Context context) {
        // Enter relevant functionality for when the first widget is created
    }

    @Override
    public void onDisabled(Context context) {
        // Enter relevant functionality for when the last widget is disabled
    }
}
