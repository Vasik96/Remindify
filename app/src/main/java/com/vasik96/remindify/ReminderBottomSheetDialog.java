package com.vasik96.remindify;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButtonToggleGroup;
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
    private static final int[] UNIT_BUTTONS = {
            R.id.unit_hours, R.id.unit_days, R.id.unit_weeks, R.id.unit_months, R.id.unit_years
    };
    private static final int MAX_INTERVAL = 99;

    private ReminderCreationListener listener;
    private List<String> existingReminderNames;

    // editing state
    private ReminderItem original;          // null when creating
    private Integer year, month, day;       // null = not picked yet (new reminder)
    private Integer hour, minute;
    private ReminderItem.IntervalUnit customUnit = ReminderItem.IntervalUnit.DAYS;
    private int customAmount = 2;

    // views
    private TextInputLayout nameLayout;
    private TextInputEditText nameInput;
    private TextView dateValue, timeValue, intervalPreview;
    private ChipGroup repeatChips;
    private View customContainer, minusButton, plusButton;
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
                customAmount = original.getIntervalAmount();
            } else if (original.getReminderType() == ReminderItem.ReminderType.MONTHLY_3) {
                // "quarterly" is shown as a custom interval of 3 months
                customUnit = ReminderItem.IntervalUnit.MONTHS;
                customAmount = 3;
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
        minusButton = view.findViewById(R.id.interval_minus);
        plusButton = view.findViewById(R.id.interval_plus);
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
        setupCustomInterval(view);
        repeatChips.setOnCheckedStateChangeListener((group, ids) -> {
            boolean custom = group.getCheckedChipId() == R.id.chip_custom;
            animateCustomContainer(custom);
        });
        repeatChips.check(chipFor(original));
        // initial state: no animation
        customContainer.setVisibility(repeatChips.getCheckedChipId() == R.id.chip_custom ? View.VISIBLE : View.GONE);
        com.vasik96.remindify.ui.ChipAnimator.attach(repeatChips);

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

    private android.animation.ValueAnimator customAnimator;

    /** Expands / collapses the custom interval card (height + top margin + fade) instead of popping in. */
    private void animateCustomContainer(boolean show) {
        final View v = customContainer;
        if (customAnimator != null) customAnimator.cancel();

        boolean visible = v.getVisibility() == View.VISIBLE;
        if (show == visible && v.getLayoutParams().height == ViewGroup.LayoutParams.WRAP_CONTENT) return;
        if (!v.isAttachedToWindow() || !((View) v.getParent()).isLaidOut()) {
            v.setVisibility(show ? View.VISIBLE : View.GONE);
            return;
        }

        final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        final int fullMargin = (int) (12 * v.getResources().getDisplayMetrics().density);

        int parentWidth = ((View) v.getParent()).getWidth()
                - ((View) v.getParent()).getPaddingLeft() - ((View) v.getParent()).getPaddingRight()
                - lp.leftMargin - lp.rightMargin;
        v.measure(View.MeasureSpec.makeMeasureSpec(parentWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int fullHeight = v.getMeasuredHeight();

        float startFraction;
        if (visible) {
            startFraction = lp.height == ViewGroup.LayoutParams.WRAP_CONTENT || fullHeight == 0
                    ? 1f : Math.min(1f, v.getHeight() / (float) fullHeight);
        } else {
            startFraction = 0f;
        }
        float endFraction = show ? 1f : 0f;

        v.setVisibility(View.VISIBLE);
        lp.height = (int) (fullHeight * startFraction);
        lp.topMargin = (int) (fullMargin * startFraction);
        v.setAlpha(startFraction);
        v.setLayoutParams(lp);

        customAnimator = android.animation.ValueAnimator.ofFloat(startFraction, endFraction);
        customAnimator.setDuration((long) (250 * Math.abs(endFraction - startFraction)) + 1);
        customAnimator.setInterpolator(new androidx.interpolator.view.animation.FastOutSlowInInterpolator());
        customAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            lp.height = (int) (fullHeight * f);
            lp.topMargin = (int) (fullMargin * f);
            v.setAlpha(f);
            v.setLayoutParams(lp);
        });
        customAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (cancelled) return;
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                lp.topMargin = fullMargin;
                v.setAlpha(1f);
                v.setLayoutParams(lp);
                v.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
        customAnimator.start();
    }

    @Override
    public void onDestroyView() {
        if (customAnimator != null) customAnimator.cancel();
        super.onDestroyView();
    }

    private void setupCustomInterval(View view) {
        MaterialButtonToggleGroup units = view.findViewById(R.id.interval_units);
        units.check(UNIT_BUTTONS[customUnit.ordinal()]);
        units.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            for (int i = 0; i < UNIT_BUTTONS.length; i++) {
                if (UNIT_BUTTONS[i] == checkedId) customUnit = UNITS[i];
            }
            updateIntervalPreview();
        });
        minusButton.setOnClickListener(v -> changeAmount(-1));
        plusButton.setOnClickListener(v -> changeAmount(1));
        updateIntervalPreview();
    }

    private void changeAmount(int delta) {
        customAmount = Math.max(1, Math.min(MAX_INTERVAL, customAmount + delta));
        updateIntervalPreview();
    }

    private void updateIntervalPreview() {
        ReminderItem tmp = new ReminderItem("", "tmp", 0, 0, 0, 0, 0, false, ReminderItem.ReminderType.CUSTOM, false);
        tmp.setCustomInterval(customAmount, customUnit);
        intervalPreview.setText(tmp.getRepeatLabel(requireContext()));
        minusButton.setEnabled(customAmount > 1);
        plusButton.setEnabled(customAmount < MAX_INTERVAL);
    }

    private static int chipFor(@Nullable ReminderItem item) {
        if (item == null || item.getReminderType() == null) return R.id.chip_once;
        switch (item.getReminderType()) {
            case DAILY: return R.id.chip_daily;
            case WEEKLY: return R.id.chip_weekly;
            case MONTHLY: return R.id.chip_monthly;
            case YEARLY: return R.id.chip_yearly;
            case MONTHLY_3:
            case CUSTOM: return R.id.chip_custom;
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
        if (checked == R.id.chip_daily) {
            type = ReminderItem.ReminderType.DAILY;
        } else if (checked == R.id.chip_weekly) {
            type = ReminderItem.ReminderType.WEEKLY;
        } else if (checked == R.id.chip_monthly) {
            type = ReminderItem.ReminderType.MONTHLY;
        } else if (checked == R.id.chip_yearly) {
            type = ReminderItem.ReminderType.YEARLY;
        } else if (checked == R.id.chip_custom) {
            type = ReminderItem.ReminderType.CUSTOM;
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
            result.setCustomInterval(customAmount, customUnit);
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
