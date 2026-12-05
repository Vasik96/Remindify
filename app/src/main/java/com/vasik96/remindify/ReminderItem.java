package com.vasik96.remindify;

import android.content.Context;
import android.icu.util.Calendar;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

public class ReminderItem {
    private String name;
    private String id;
    private int hour;
    private int minute;
    private int year;
    private int month;
    private int day;
    private boolean delivered;
    private ReminderType type;
    private boolean important;
    // only used for ReminderType.CUSTOM: repeat every <intervalAmount> <intervalUnit>
    private int intervalAmount = 1;
    private IntervalUnit intervalUnit = IntervalUnit.DAYS;

    public ReminderItem(String name, String id, int hour, int minute, int year, int month, int day, boolean delivered, ReminderType type, boolean important) {
        this.name = name;
        this.id = (id == null || id.isEmpty()) ? FileHandling.generateUniqueId() : id;
        this.hour = hour;
        this.minute = minute;
        this.year = year;
        this.month = month;
        this.day = day;
        this.delivered = delivered;
        this.type = type;
        this.important = important;
    }

    public boolean isDelivered() {
        return delivered;
    }

    public boolean isImportant() {
        return important;
    }

    public enum ReminderType {
        ONE_TIME,
        DAILY,
        WEEKLY,
        MONTHLY,
        YEARLY,
        MONTHLY_3,
        CUSTOM
    }

    public enum IntervalUnit {
        HOURS(Calendar.HOUR_OF_DAY, R.plurals.repeat_every_hours),
        DAYS(Calendar.DAY_OF_MONTH, R.plurals.repeat_every_days),
        WEEKS(Calendar.WEEK_OF_YEAR, R.plurals.repeat_every_weeks),
        MONTHS(Calendar.MONTH, R.plurals.repeat_every_months),
        YEARS(Calendar.YEAR, R.plurals.repeat_every_years);

        final int calendarField;
        final int pluralRes;

        IntervalUnit(int calendarField, int pluralRes) {
            this.calendarField = calendarField;
            this.pluralRes = pluralRes;
        }
    }

    /** Scheduled time of this reminder in epoch millis. */
    public long getTimeMillis() {
        Calendar c = Calendar.getInstance();
        c.set(year, month, day, hour, minute, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public boolean isRepeating() {
        return type != null && type != ReminderType.ONE_TIME;
    }

    public int getIntervalAmount() {
        return intervalAmount;
    }

    public IntervalUnit getIntervalUnit() {
        return intervalUnit;
    }

    public void setCustomInterval(int amount, IntervalUnit unit) {
        this.intervalAmount = Math.max(1, amount);
        this.intervalUnit = unit != null ? unit : IntervalUnit.DAYS;
    }

    /** Moves {@code calendar} forward by one repeat interval of this reminder. No-op for one-time reminders. */
    public void addInterval(Calendar calendar) {
        if (type == null) return;
        switch (type) {
            case DAILY: calendar.add(Calendar.DAY_OF_MONTH, 1); break;
            case WEEKLY: calendar.add(Calendar.WEEK_OF_YEAR, 1); break;
            case MONTHLY: calendar.add(Calendar.MONTH, 1); break;
            case MONTHLY_3: calendar.add(Calendar.MONTH, 3); break;
            case YEARLY: calendar.add(Calendar.YEAR, 1); break;
            case CUSTOM: calendar.add(intervalUnit.calendarField, Math.max(1, intervalAmount)); break;
            default: break;
        }
    }

    /** Human readable repeat description, e.g. "Daily" or "Every 3 days". */
    public String getRepeatLabel(Context context) {
        if (type == null) return context.getString(R.string.txt_onetime);
        switch (type) {
            case DAILY: return context.getString(R.string.txt_daily);
            case WEEKLY: return context.getString(R.string.txt_weekly);
            case MONTHLY: return context.getString(R.string.txt_monthly);
            case MONTHLY_3: return context.getString(R.string.txt_3months);
            case YEARLY: return context.getString(R.string.txt_yearly);
            case CUSTOM:
                return context.getResources().getQuantityString(intervalUnit.pluralRes, intervalAmount, intervalAmount);
            default: return context.getString(R.string.txt_onetime);
        }
    }

    public String getName() {
        return name;
    }

    public String getId() {
        return id;
    }

    public int getHour() {
        return hour;
    }

    public int getMinute() {
        return minute;
    }

    public int getYear() {
        return year;
    }

    public int getMonth() {
        return month;
    }

    public int getDay() {
        return day;
    }

    public Categorization.Category getCategory() {
        switch (type) {
            case ONE_TIME:
                return Categorization.Category.CATEGORY_ONETIME;
            case DAILY:
                return Categorization.Category.CATEGORY_DAILY;
            case WEEKLY:
                return Categorization.Category.CATEGORY_WEEKLY;
            case MONTHLY:
                return Categorization.Category.CATEGORY_MONTHLY;
            case MONTHLY_3:
                return Categorization.Category.CATEGORY_QUARTERLY;
            case YEARLY:
                return Categorization.Category.CATEGORY_YEARLY;
            case CUSTOM:
                // put custom intervals into the closest existing filter
                switch (intervalUnit) {
                    case HOURS:
                    case DAYS: return Categorization.Category.CATEGORY_DAILY;
                    case WEEKS: return Categorization.Category.CATEGORY_WEEKLY;
                    case MONTHS: return intervalAmount == 3 ? Categorization.Category.CATEGORY_QUARTERLY : Categorization.Category.CATEGORY_MONTHLY;
                    default: return Categorization.Category.CATEGORY_YEARLY;
                }
            default:
                return Categorization.Category.CATEGORY_ALL;
        }
    }



    public ReminderType getReminderType() {
        return type;
    }

    public String getFormattedTime() {
        return String.format(Locale.getDefault(), "%02d:%02d", hour, minute);
    }



    //dd/mm/yy
    public String getFormattedDate() {
        return String.format(Locale.getDefault(), "%02d/%02d/%04d", day, month + 1, year);
    }

    public JSONObject toJSON() throws JSONException {
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("name", name);
        jsonObject.put("id", id);
        jsonObject.put("hour", hour);
        jsonObject.put("minute", minute);
        jsonObject.put("year", year);
        jsonObject.put("month", month);
        jsonObject.put("day", day);
        jsonObject.put("delivered", delivered);
        jsonObject.put("type", type != null ? type.name() : ReminderType.ONE_TIME.name());
        jsonObject.put("important", important);
        if (type == ReminderType.CUSTOM) {
            jsonObject.put("intervalAmount", intervalAmount);
            jsonObject.put("intervalUnit", intervalUnit.name());
        }
        return jsonObject;
    }

    public static ReminderItem fromJSON(JSONObject jsonObject) throws JSONException {
        String name = jsonObject.optString("name", "Untitled");

        String id = jsonObject.optString("id", "");
        if (id.isEmpty()) {
            id = FileHandling.generateUniqueId();
        }

        int hour = jsonObject.optInt("hour", -1);
        int minute = jsonObject.optInt("minute", -1);
        int year = jsonObject.optInt("year", -1);
        int month = jsonObject.optInt("month", -1);
        int day = jsonObject.optInt("day", -1);
        boolean delivered = jsonObject.optBoolean("delivered", false);

        ReminderType type;
        try {
            type = ReminderType.valueOf(jsonObject.optString("type", "ONE_TIME"));
        } catch (IllegalArgumentException e) {
            type = ReminderType.ONE_TIME;
        }

        boolean important = jsonObject.optBoolean("important", false);


        ReminderItem item = new ReminderItem(name, id, hour, minute, year, month, day, delivered, type, important);
        if (type == ReminderType.CUSTOM) {
            IntervalUnit unit;
            try {
                unit = IntervalUnit.valueOf(jsonObject.optString("intervalUnit", "DAYS"));
            } catch (IllegalArgumentException e) {
                unit = IntervalUnit.DAYS;
            }
            item.setCustomInterval(jsonObject.optInt("intervalAmount", 1), unit);
        }
        return item;
    }



    public void setName(String name) {
        this.name = name;
    }

    public void setHour(int hour) {
        this.hour = hour;
    }

    public void setMinute(int minute) {
        this.minute = minute;
    }

    public void setYear(int year) {
        this.year = year;
    }

    public void setMonth(int month) {
        this.month = month;
    }

    public void setDay(int day) {
        this.day = day;
    }

    public void setDelivered(boolean delivered) {
        this.delivered = delivered;
    }

    public void setReminderType(ReminderType type) {
        this.type = type;
    }
    public void setIsImportant(boolean isImportant) {
        this.important = isImportant;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;

        ReminderItem other = (ReminderItem) obj;

        return hour == other.hour &&
                minute == other.minute &&
                year == other.year &&
                month == other.month &&
                day == other.day &&
                delivered == other.delivered &&
                name.equals(other.name) &&
                id.equals(other.id) &&
                type == other.type &&
                important == other.important &&
                intervalAmount == other.intervalAmount &&
                intervalUnit == other.intervalUnit;
    }

    @Override
    public int hashCode() {
        int result = name.hashCode();
        result = 31 * result + id.hashCode();
        result = 31 * result + hour;
        result = 31 * result + minute;
        result = 31 * result + year;
        result = 31 * result + month;
        result = 31 * result + day;
        result = 31 * result + (delivered ? 1 : 0);
        result = 31 * result + (type != null ? type.hashCode() : 0);
        result = 31 * result + (important ? 1 : 0);
        result = 31 * result + intervalAmount;
        result = 31 * result + (intervalUnit != null ? intervalUnit.hashCode() : 0);
        return result;
    }

}
