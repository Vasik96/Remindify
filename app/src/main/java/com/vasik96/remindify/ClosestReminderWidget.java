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
import android.content.res.Resources;
import android.os.Bundle;
import android.util.ArrayMap;
import android.util.SizeF;
import android.view.View;
import java.util.Map;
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



    /** Colors of the widget for one theme variant (light or dark). */
    private static final class WidgetColors {
        final int background, onSurface, onSurfaceVariant, accent, chip, onChip, important;

        WidgetColors(Context themed, boolean dark) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // same as Glance's widgetBackground, used by Google / Glance widgets
                background = themed.getColor(dark ? android.R.color.system_accent2_800 : android.R.color.system_accent2_50);
            } else {
                background = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSurfaceContainer, Color.WHITE);
            }
            onSurface = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurface, Color.BLACK);
            onSurfaceVariant = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY);
            accent = MaterialColors.getColor(themed, androidx.appcompat.R.attr.colorPrimary, Color.BLUE);
            chip = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorSecondaryContainer, Color.LTGRAY);
            onChip = MaterialColors.getColor(themed, com.google.android.material.R.attr.colorOnSecondaryContainer, Color.BLACK);
            important = MaterialColors.getColor(themed, androidx.appcompat.R.attr.colorError, Color.RED);
        }
    }

    /** Size variants of the widget; text sizes and layout adapt to the space available. */
    private enum WidgetSize {
        //       layout                                  name sp, lines, label sp, chip sp, padding dp
        COMPACT(R.layout.closest_reminder_widget_compact, 15, 2, 12, 12, 12),
        TALL_NARROW(R.layout.closest_reminder_widget_compact, 19, 4, 13, 13, 14),
        WIDE_SHORT(R.layout.closest_reminder_widget, 17, 1, 12, 12, 12),
        NORMAL(R.layout.closest_reminder_widget_compact, 20, 3, 13, 13, 16),
        TALL(R.layout.closest_reminder_widget_compact, 24, 4, 13, 14, 16),
        LARGE(R.layout.closest_reminder_widget, 28, 5, 15, 15, 20);

        final int layout, nameSp, nameLines, labelSp, chipSp, paddingDp;

        WidgetSize(int layout, int nameSp, int nameLines, int labelSp, int chipSp, int paddingDp) {
            this.layout = layout;
            this.nameSp = nameSp;
            this.nameLines = nameLines;
            this.labelSp = labelSp;
            this.chipSp = chipSp;
            this.paddingDp = paddingDp;
        }

        /** Used before Android 12, where the launcher cannot pick a variant itself. */
        static WidgetSize forDp(float w, float h) {
            if (w >= 260 && h >= 230) return LARGE;
            if (w >= 180 && h >= 200) return TALL;
            if (w >= 180 && h >= 150) return NORMAL;
            if (w >= 180) return WIDE_SHORT;
            if (h >= 200) return TALL_NARROW;
            return COMPACT;
        }
    }

    public static void updateAppWidget(Context context, AppWidgetManager appWidgetManager, int appWidgetId) {
        JSONArray reminders = FileHandling.loadRemindersFromFile(context);
        ReminderItem closestReminder = getClosestReminder(reminders);

        SharedPreferences sharedPreferences = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
        String currentTheme = sharedPreferences.getString(PREF_THEME_KEY, SYSTEM_DEFAULT);
        // 0 = fully opaque, 1 = fully transparent
        float transparency = sharedPreferences.getFloat(WIDGET_TRANSPARENCY, 0f);
        int bgAlpha = Math.round((1f - Math.max(0f, Math.min(1f, transparency))) * 255f);

        WidgetColors light = new WidgetColors(new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Light), false);
        WidgetColors dark = new WidgetColors(new ContextThemeWrapper(context, R.style.Theme_Reminder_Widget_Dark), true);

        // For "system" on Android 12+ both variants go to the launcher, so the widget
        // follows the system theme even while the app is not running.
        WidgetColors day, night;
        if (LIGHT_THEME.equals(currentTheme)) {
            day = night = light;
        } else if (DARK_THEME.equals(currentTheme)) {
            day = night = dark;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            day = light;
            night = dark;
        } else {
            boolean systemNight = (Resources.getSystem().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            day = night = systemNight ? dark : light;
        }

        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra("WIDGET_LAUNCH", true);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setData(Uri.parse(intent.toUri(Intent.URI_INTENT_SCHEME)));
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        RemoteViews views;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Map<SizeF, RemoteViews> variants = new ArrayMap<>();
            variants.put(new SizeF(100f, 100f), buildViews(context, WidgetSize.COMPACT, closestReminder, day, night, bgAlpha, pendingIntent));
            variants.put(new SizeF(100f, 200f), buildViews(context, WidgetSize.TALL_NARROW, closestReminder, day, night, bgAlpha, pendingIntent));
            variants.put(new SizeF(180f, 100f), buildViews(context, WidgetSize.WIDE_SHORT, closestReminder, day, night, bgAlpha, pendingIntent));
            variants.put(new SizeF(180f, 150f), buildViews(context, WidgetSize.NORMAL, closestReminder, day, night, bgAlpha, pendingIntent));
            variants.put(new SizeF(180f, 200f), buildViews(context, WidgetSize.TALL, closestReminder, day, night, bgAlpha, pendingIntent));
            variants.put(new SizeF(260f, 230f), buildViews(context, WidgetSize.LARGE, closestReminder, day, night, bgAlpha, pendingIntent));
            views = new RemoteViews(variants);
        } else {
            Bundle options = appWidgetManager.getAppWidgetOptions(appWidgetId);
            float w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180);
            float h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180);
            views = buildViews(context, WidgetSize.forDp(w, h), closestReminder, day, night, bgAlpha, pendingIntent);
        }

        appWidgetManager.updateAppWidget(appWidgetId, views);
    }

    private static RemoteViews buildViews(Context context, WidgetSize size, ReminderItem reminder,
                                          WidgetColors day, WidgetColors night, int bgAlpha,
                                          PendingIntent pendingIntent) {
        RemoteViews views = new RemoteViews(context.getPackageName(), size.layout);
        int pad = Math.round(size.paddingDp * context.getResources().getDisplayMetrics().density);
        views.setViewPadding(R.id.widget_content, pad, pad, pad, pad);

        // background
        setColor(views, R.id.widget_bg, "setColorFilter", day.background, night.background);
        views.setInt(R.id.widget_bg, "setImageAlpha", bgAlpha);

        // header
        views.setTextViewTextSize(R.id.appwidget_label, TypedValue.COMPLEX_UNIT_SP, size.labelSp);
        setColor(views, R.id.appwidget_label, "setTextColor", day.accent, night.accent);
        setColor(views, R.id.appwidget_label_icon, "setColorFilter", day.accent, night.accent);

        boolean hasReminder = reminder != null;
        views.setViewVisibility(R.id.appwidget_reminder_name, hasReminder ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.chips, hasReminder ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.empty_state, hasReminder ? View.GONE : View.VISIBLE);

        if (hasReminder) {
            boolean important = reminder.isImportant();
            views.setTextViewText(R.id.appwidget_reminder_name, reminder.getName());
            views.setTextViewTextSize(R.id.appwidget_reminder_name, TypedValue.COMPLEX_UNIT_SP, size.nameSp);
            views.setInt(R.id.appwidget_reminder_name, "setMaxLines", size.nameLines);
            setColor(views, R.id.appwidget_reminder_name, "setTextColor",
                    important ? day.important : day.onSurface, important ? night.important : night.onSurface);

            views.setTextViewText(R.id.appwidget_reminder_date, reminder.getFormattedDate());
            views.setTextViewText(R.id.appwidget_reminder_time, reminder.getFormattedTime());
            for (int id : new int[]{R.id.appwidget_reminder_date, R.id.appwidget_reminder_time}) {
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size.chipSp);
                setColor(views, id, "setTextColor", day.onChip, night.onChip);
            }
            for (int id : new int[]{R.id.appwidget_reminder_date_icon, R.id.appwidget_reminder_time_icon}) {
                setColor(views, id, "setColorFilter", day.onChip, night.onChip);
            }
            for (int id : new int[]{R.id.chip_date_bg, R.id.chip_time_bg}) {
                setColor(views, id, "setColorFilter", day.chip, night.chip);
            }
        } else {
            setColor(views, R.id.empty_icon, "setColorFilter", day.accent, night.accent);
            setColor(views, R.id.empty_text, "setTextColor", day.onSurfaceVariant, night.onSurfaceVariant);
        }

        views.setOnClickPendingIntent(android.R.id.background, pendingIntent);
        return views;
    }

    /** Applies an int color; on Android 12+ lets the launcher pick between day/night variants. */
    private static void setColor(RemoteViews views, int viewId, String method, int dayColor, int nightColor) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dayColor != nightColor) {
            views.setColorInt(viewId, method, dayColor, nightColor);
        } else {
            views.setInt(viewId, method, dayColor);
        }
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
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        // pre-Android 12 picks its size variant from the current options
        updateAppWidget(context, appWidgetManager, appWidgetId);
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
