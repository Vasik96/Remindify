package com.vasik96.remindify;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;

/**
 * Bottom sheet for creating and editing a reminder.
 * Every field (name, date, time, repeat, important) can be changed on its own,
 * so a quick edit like "make it daily" or "move it to 18:00" is a single tap + save.
 */
public class ReminderBottomSheetDialog extends BottomSheetDialogFragment {

    public interface ReminderCreationListener {
        /**
         * @param reminder  the reminder to save (for edits it carries the original id)
         * @param isEditing true when an existing reminder was edited
         */
        void onReminderSaved(ReminderItem reminder, boolean isEditing);
    }

    private static final String ARG_REMINDER = "reminder_json";

    private static final ReminderItem.IntervalUnit[] UNITS = ReminderItem.IntervalUnit.values();
    private static final int[] UNIT_LABELS = {
            R.string.unit_hours, R.string.unit_days, R.string.unit_weeks, R.string.unit_months, R.string.unit_years
    };

    private ReminderCreationListener listener;
    private List<String> existingReminderNames;

    // editing state
    private ReminderItem original;          // null when creating
    private Integer year, month, day;       // null = not picked yet (new reminder)
    private Integer hour, minute;
    private ReminderItem.IntervalUnit customUnit = ReminderItem.IntervalUnit.DAYS;

    // views
    private TextInputLayout nameLayout;
    private TextInputEditText nameInput;
    private TextView dateValue, timeValue, intervalPreview;
    private ChipGroup repeatChips;
    private View customContainer;
    private TextInputLayout amountLayout;
    private TextInputEditText amountInput;
    private AutoCompleteTextView unitInput;
    private MaterialSwitch importantSwitch;

    public static ReminderBottomSheetDialog newReminder() {
        return new ReminderBottomSheetDialog();
    }

    public static ReminderBottomSheetDialog editReminder(ReminderItem item) {
        ReminderBottomSheetDialog dialog = new ReminderBottomSheetDialog();
        Bundle args = new Bundle();
        try {
            args.putString(ARG_REMINDER, item.toJSON().toString());
        } catch (org.json.JSONException ignored) {
        }
        dialog.setArguments(args);
        return dialog;
    }

    public void setExistingReminderNames(List<String> names) {
        this.existingReminderNames = names;
    }

    public void setListener(ReminderCreationListener listener) {
        this.listener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String json = getArguments() != null ? getArguments().getString(ARG_REMINDER) : null;
        if (json != null) {
            try {
                original = ReminderItem.fromJSON(new org.json.JSONObject(json));
            } catch (org.json.JSONException ignored) {
            }
        }
        if (original != null) {
            year = original.getYear();
            month = original.getMonth();
            day = original.getDay();
            hour = original.getHour();
            minute = original.getMinute();
            if (original.getReminderType() == ReminderItem.ReminderType.CUSTOM) {
                customUnit = original.getIntervalUnit();
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.name_dialog, container, false);

        // the listener does not survive process death / recreation; nothing sensible to do then
        if (listener == null && savedInstanceState != null) {
            dismissAllowingStateLoss();
            return view;
        }

        nameLayout = view.findViewById(R.id.reminder_name_field);
        nameInput = view.findViewById(R.id.reminder_name_input);
        dateValue = view.findViewById(R.id.date_value);
        timeValue = view.findViewById(R.id.time_value);
        repeatChips = view.findViewById(R.id.repeat_chips);
        customContainer = view.findViewById(R.id.custom_container);
        amountLayout = view.findViewById(R.id.interval_amount_layout);
        amountInput = view.findViewById(R.id.interval_amount_input);
        unitInput = view.findViewById(R.id.interval_unit_input);
        intervalPreview = view.findViewById(R.id.interval_preview);
        importantSwitch = view.findViewById(R.id.switch_important);

        // name
        if (original != null) {
            ((TextView) view.findViewById(R.id.bottom_sheet_title)).setText(R.string.edit_reminder_title);
            ((TextView) view.findViewById(R.id.btn_positive)).setText(R.string.save_txt);
            nameInput.setText(original.getName());
            importantSwitch.setChecked(original.isImportant());
        }
        nameInput.addTextChangedListener(new SimpleWatcher(() -> nameLayout.setError(null)));

        // date / time
        view.findViewById(R.id.date_row).setOnClickListener(v -> pickDate(null));
        view.findViewById(R.id.time_row).setOnClickListener(v -> pickTime(null));
        updateDateTimeLabels();

        // repeat
        setupUnitDropdown();
        amountInput.setText(String.valueOf(
                original != null && original.getReminderType() == ReminderItem.ReminderType.CUSTOM
                        ? original.getIntervalAmount() : 2));
        amountInput.addTextChangedListener(new SimpleWatcher(() -> {
            amountLayout.setError(null);
            updateIntervalPreview();
        }));
        repeatChips.setOnCheckedStateChangeListener((group, ids) -> {
            boolean custom = group.getCheckedChipId() == R.id.chip_custom;
            customContainer.setVisibility(custom ? View.VISIBLE : View.GONE);
            updateIntervalPreview();
        });
        repeatChips.check(chipFor(original));

        view.findViewById(R.id.important_card).setOnClickListener(v -> importantSwitch.toggle());

        view.findViewById(R.id.btn_positive).setOnClickListener(v -> attemptSave());
        view.findViewById(R.id.btn_negative).setOnClickListener(v -> dismiss());

        return view;
    }

    // ---------------------------------------------------------------- date & time

    private void pickDate(@Nullable Runnable then) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.clear();
        if (year != null) {
            utc.set(year, month, day);
        } else {
            Calendar now = Calendar.getInstance();
            utc.set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH));
        }

        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setSelection(utc.getTimeInMillis())
                .build();
        picker.addOnPositiveButtonClickListener(selection -> {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            c.setTimeInMillis(selection);
            year = c.get(Calendar.YEAR);
            month = c.get(Calendar.MONTH);
            day = c.get(Calendar.DAY_OF_MONTH);
            updateDateTimeLabels();
            if (then != null) then.run();
        });
        picker.show(getChildFragmentManager(), "datePicker");
    }

    private void pickTime(@Nullable Runnable then) {
        Calendar now = Calendar.getInstance();
        MaterialTimePicker picker = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setHour(hour != null ? hour : now.get(Calendar.HOUR_OF_DAY))
                .setMinute(minute != null ? minute : now.get(Calendar.MINUTE))
                .build();
        picker.addOnPositiveButtonClickListener(v -> {
            hour = picker.getHour();
            minute = picker.getMinute();
            updateDateTimeLabels();
            if (then != null) then.run();
        });
        picker.show(getChildFragmentManager(), "timePicker");
    }

    private void updateDateTimeLabels() {
        if (year != null) {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(year, month, day);
            boolean thisYear = year == Calendar.getInstance().get(Calendar.YEAR);
            String pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), thisYear ? "EEEdMMM" : "dMMMy");
            dateValue.setText(DateFormat.format(pattern, c));
        } else {
            dateValue.setText(R.string.pick_date);
        }
        if (hour != null) {
            timeValue.setText(String.format(Locale.getDefault(), "%02d:%02d", hour, minute));
        } else {
            timeValue.setText(R.string.pick_time);
        }
    }

    // ---------------------------------------------------------------- repeat

    private void setupUnitDropdown() {
        String[] labels = new String[UNIT_LABELS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(UNIT_LABELS[i]);
        unitInput.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1, labels));
        unitInput.setText(labels[customUnit.ordinal()], false);
        unitInput.setOnItemClickListener((parent, v, position, id) -> {
            customUnit = UNITS[position];
            updateIntervalPreview();
        });
    }

    private void updateIntervalPreview() {
        if (customContainer.getVisibility() != View.VISIBLE) return;
        int amount = parseAmount();
        if (amount <= 0) {
            intervalPreview.setText("");
            return;
        }
        ReminderItem tmp = new ReminderItem("", "tmp", 0, 0, 0, 0, 0, false, ReminderItem.ReminderType.CUSTOM, false);
        tmp.setCustomInterval(amount, customUnit);
        intervalPreview.setText(tmp.getRepeatLabel(requireContext()));
    }

    private int parseAmount() {
        try {
            return Integer.parseInt(Objects.requireNonNull(amountInput.getText()).toString().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int chipFor(@Nullable ReminderItem item) {
        if (item == null || item.getReminderType() == null) return R.id.chip_once;
        switch (item.getReminderType()) {
            case DAILY: return R.id.chip_daily;
            case WEEKLY: return R.id.chip_weekly;
            case MONTHLY: return R.id.chip_monthly;
            case MONTHLY_3: return R.id.chip_3months;
            case YEARLY: return R.id.chip_yearly;
            case CUSTOM:
                if (item.getIntervalAmount() == 2 && item.getIntervalUnit() == ReminderItem.IntervalUnit.WEEKS)
                    return R.id.chip_2weeks;
                if (item.getIntervalAmount() == 6 && item.getIntervalUnit() == ReminderItem.IntervalUnit.MONTHS)
                    return R.id.chip_6months;
                return R.id.chip_custom;
            default: return R.id.chip_once;
        }
    }

    // ---------------------------------------------------------------- save

    private void attemptSave() {
        String name = Objects.requireNonNull(nameInput.getText()).toString().trim();
        if (name.isEmpty()) {
            nameLayout.setError(getString(R.string.required_field_error));
            return;
        }
        boolean renamed = original == null || !original.getName().equalsIgnoreCase(name);
        if (renamed && existingReminderNames != null && existingReminderNames.contains(name.toLowerCase())) {
            nameLayout.setError(getString(R.string.already_exists));
            return;
        }

        int checked = repeatChips.getCheckedChipId();
        if (checked == R.id.chip_custom) {
            int amount = parseAmount();
            if (amount < 1 || amount > 999) {
                amountLayout.setError(getString(R.string.required_field_error));
                return;
            }
        }

        // new reminders: ask for whatever is still missing, then continue
        if (year == null) {
            pickDate(this::attemptSave);
            return;
        }
        if (hour == null) {
            pickTime(this::attemptSave);
            return;
        }

        ReminderItem.ReminderType type;
        int amount = 1;
        ReminderItem.IntervalUnit unit = ReminderItem.IntervalUnit.DAYS;
        if (checked == R.id.chip_daily) {
            type = ReminderItem.ReminderType.DAILY;
        } else if (checked == R.id.chip_weekly) {
            type = ReminderItem.ReminderType.WEEKLY;
        } else if (checked == R.id.chip_2weeks) {
            type = ReminderItem.ReminderType.CUSTOM;
            amount = 2;
            unit = ReminderItem.IntervalUnit.WEEKS;
        } else if (checked == R.id.chip_monthly) {
            type = ReminderItem.ReminderType.MONTHLY;
        } else if (checked == R.id.chip_3months) {
            type = ReminderItem.ReminderType.MONTHLY_3;
        } else if (checked == R.id.chip_6months) {
            type = ReminderItem.ReminderType.CUSTOM;
            amount = 6;
            unit = ReminderItem.IntervalUnit.MONTHS;
        } else if (checked == R.id.chip_yearly) {
            type = ReminderItem.ReminderType.YEARLY;
        } else if (checked == R.id.chip_custom) {
            type = ReminderItem.ReminderType.CUSTOM;
            amount = parseAmount();
            unit = customUnit;
        } else {
            type = ReminderItem.ReminderType.ONE_TIME;
        }

        ReminderItem result = new ReminderItem(
                name,
                original != null ? original.getId() : null,
                hour, minute, year, month, day,
                false,
                type,
                importantSwitch.isChecked()
        );
        if (type == ReminderItem.ReminderType.CUSTOM) {
            result.setCustomInterval(amount, unit);
        }

        if (listener != null) {
            listener.onReminderSaved(result, original != null);
        }
        dismiss();
    }

    // ---------------------------------------------------------------- sheet behaviour

    @Override
    public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) getDialog();
        if (dialog == null) return;
        View bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (bottomSheet != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottomSheet);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
        View dragHandle = dialog.findViewById(R.id.drag_handle);
        if (dragHandle != null) {
            // tapping the handle would hide the sheet (skipCollapsed); keep it decorative like before
            dragHandle.setOnTouchListener((v, event) -> true);
        }
    }

    private static final class SimpleWatcher implements TextWatcher {
        private final Runnable onChange;

        SimpleWatcher(Runnable onChange) {
            this.onChange = onChange;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            onChange.run();
        }
    }
}
