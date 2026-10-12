package com.vasik96.remindify;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.vasik96.remindify.ui.home.HomeFragment;

import java.util.List;
import java.util.Objects;

public class ReminderBottomSheetDialog extends BottomSheetDialogFragment {

    public interface ReminderCreationListener {
        void onReminderCreated(String name, ReminderItem.ReminderType type, boolean isImportant);
    }

    public boolean isEditing = false;
    public String r_name; // for editing
    public ReminderItem.ReminderType r_type; // for editing
    public boolean r_isImportantState;

    private List<String> existingReminderNames;
    private ReminderCreationListener listener;

    public void setExistingReminderNames(List<String> names) {
        this.existingReminderNames = names;
    }

    public void setListener(ReminderCreationListener listener) {
        this.listener = listener;
    }

    public RadioButton getRadioButtonFromReminderType(ReminderItem.ReminderType type, View v) {
        if (type.equals(ReminderItem.ReminderType.ONE_TIME))
            return v.findViewById(R.id.onetime_radiobtn);
        else if (type.equals(ReminderItem.ReminderType.DAILY))
            return v.findViewById(R.id.daily_radiobtn);
        else if (type.equals(ReminderItem.ReminderType.WEEKLY))
            return v.findViewById(R.id.weekly_radiobtn);
        else if (type.equals(ReminderItem.ReminderType.MONTHLY))
            return v.findViewById(R.id.monthly_radiobtn);
        else if (type.equals(ReminderItem.ReminderType.MONTHLY_3))
            return v.findViewById(R.id.months3_radiobtn);
        else if (type.equals(ReminderItem.ReminderType.YEARLY))
            return v.findViewById(R.id.yearly_radiobtn);

        return v.findViewById(R.id.onetime_radiobtn);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.name_dialog, container, false);

        TextInputLayout reminderNameLayout = view.findViewById(R.id.reminder_name_field);
        TextInputEditText reminderNameInput = view.findViewById(R.id.reminder_name_input);
        RadioGroup radioGroup = view.findViewById(R.id.radio_group);
        MaterialSwitch switchImportant = view.findViewById(R.id.switch_important);

        syncThumbIconTint(switchImportant);
        switchImportant.setOnCheckedChangeListener((buttonView, isChecked) -> {
            switchImportant.setThumbIconDrawable(getThumbDrawable(isChecked, getContext()));
        });

        if (r_isImportantState) {
            switchImportant.setChecked(true);
            r_isImportantState = false;
        }



        RadioButton justOnceRadioButton = view.findViewById(R.id.onetime_radiobtn);
        if (isEditing) {
            TextView title = view.findViewById(R.id.bottom_sheet_title);
            title.setText(this.getString(R.string.edit_reminder_title));

            reminderNameInput.setText(r_name);
            RadioButton radioButton = getRadioButtonFromReminderType(r_type, view);
            radioButton.setChecked(true);

            r_name = null;
            r_type = null;
        }
        else {
            justOnceRadioButton.setChecked(true);
        }


        view.findViewById(R.id.btn_positive).setOnClickListener(v -> {
            String reminderName = Objects.requireNonNull(reminderNameInput.getText()).toString().trim();

            if (reminderName.isEmpty()) {
                reminderNameLayout.setError(getString(R.string.required_field_error));
                return;
            }

            if (!isEditing) {
                if (existingReminderNames != null && existingReminderNames.contains(reminderName.toLowerCase())) {
                    reminderNameLayout.setError(getString(R.string.already_exists));
                    return;
                }
            }
            else {
                isEditing = false;
            }

            ReminderItem.ReminderType type;
            int checkedId = radioGroup.getCheckedRadioButtonId();
            if (checkedId == R.id.onetime_radiobtn) {
                type = ReminderItem.ReminderType.ONE_TIME;
            } else if (checkedId == R.id.daily_radiobtn) {
                type = ReminderItem.ReminderType.DAILY;
            } else if (checkedId == R.id.weekly_radiobtn) {
                type = ReminderItem.ReminderType.WEEKLY;
            } else if (checkedId == R.id.monthly_radiobtn) {
                type = ReminderItem.ReminderType.MONTHLY;
            } else if (checkedId == R.id.yearly_radiobtn) {
                type = ReminderItem.ReminderType.YEARLY;
            } else if (checkedId == R.id.months3_radiobtn) {
                type = ReminderItem.ReminderType.MONTHLY_3; // every 3 months
            }
            else {
                type = ReminderItem.ReminderType.ONE_TIME;
            }

            if (listener != null) {
                listener.onReminderCreated(reminderName, type, switchImportant.isChecked());
            }

            dismiss();
        });

        view.findViewById(R.id.btn_negative).setOnClickListener(v -> {
            r_name = null;
            r_type = null;
            isEditing = false;
            dismiss();
        });

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) getDialog();
        if (dialog != null) {
            View bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);

                
                bottomSheet.setOnTouchListener(new View.OnTouchListener() {
                    private float startY;
                    private static final int SWIPE_THRESHOLD = 450;

                    @Override
                    public boolean onTouch(View v, MotionEvent event) {
                        switch (event.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                startY = event.getY();
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                float endY = event.getY();
                                float deltaY = endY - startY;
                                if (deltaY > SWIPE_THRESHOLD) {
                                    dismiss();
                                    return true;
                                }
                                return false;
                            default:
                                return false;
                        }
                    }
                });
            }


            View dragHandle = dialog.findViewById(R.id.drag_handle);
            if (dragHandle != null) {
                dragHandle.setOnTouchListener((v, event) -> true);
            }
        }
    }

    private Drawable getThumbDrawable(boolean isChecked, Context context) {
        if (isChecked) {
            return ContextCompat.getDrawable(context, R.drawable.ic_check);
        } else {
            return null;
        }
    }


    private void syncThumbIconTint(MaterialSwitch sw) {
        ColorStateList track = sw.getTrackTintList();
        if (track != null) {
            sw.setThumbIconTintList(track);
        } else {
            // Fallback if the track tint isn't set for some reason
            sw.setThumbIconTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(sw, androidx.appcompat.R.attr.colorPrimary)));

            Log.w("theming", "using fallback hardcoded colorPrimary instead of dynamically getting track color from switch");
        }
    }

}
