package com.vasik96.remindify;

import static com.vasik96.remindify.Constants.REMINDER_TYPE;

import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.fragment.app.FragmentManager;

import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;
import com.vasik96.remindify.ui.home.HomeFragment;

import java.util.Objects;

public class TimePickerDialog {

    private HomeFragment homeFragment;
    public static boolean isEditing = false;
    public static String editingReminderId = null;

    public TimePickerDialog(HomeFragment homeFragment) {
        this.homeFragment = homeFragment;
    }

    public void openTimePicker(FragmentManager fragmentManager, String reminderName, int year, int month, int day, ReminderItem.ReminderType type, boolean isImportant) {
        MaterialTimePicker timePicker = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .build();


        timePicker.show(fragmentManager, "timePicker");

        timePicker.addOnPositiveButtonClickListener(v -> {
            int hour = timePicker.getHour();
            int minute = timePicker.getMinute();


            if (isEditing)
                homeFragment.saveReminderDetails(reminderName, hour, minute, year, month, day, type, editingReminderId, isImportant);
            else
                homeFragment.saveReminderDetails(reminderName, hour, minute, year, month, day, type, null, isImportant); // id is generated later

            editingReminderId = null;

            LinearLayout snackbarLayout = (LinearLayout) LayoutInflater.from(homeFragment.getContext())
                    .inflate(R.layout.snackbar_layout, null);

            TextView snackbarMessage = snackbarLayout.findViewById(R.id.snackbar_message);
            ImageView snackbarClose = snackbarLayout.findViewById(R.id.snackbar_close);


            if (isEditing) {
                snackbarMessage.setText(R.string.snackbar_reminder_edited);
            } else {
                snackbarMessage.setText(R.string.snackbar_reminder_scheduled);
            }


            Snackbar snackbar = Snackbar.make(homeFragment.requireView(), null, Snackbar.LENGTH_SHORT);


            View snackbarView = snackbar.getView();


            TextView defaultTextView = snackbarView.findViewById(com.google.android.material.R.id.snackbar_text);
            if (defaultTextView != null) {
                defaultTextView.setVisibility(View.INVISIBLE);
            }


            if (snackbarView instanceof ViewGroup) {
                ViewGroup snackbarRoot = (ViewGroup) snackbarView;
                snackbarRoot.removeAllViews();
                snackbarRoot.addView(snackbarLayout);
            }


            snackbar.show();

            isEditing = false;


            snackbarClose.setOnClickListener(v1 -> snackbar.dismiss());
        });
        


        timePicker.addOnNegativeButtonClickListener(v -> timePicker.dismiss());

        REMINDER_TYPE = null; //reset the "REMINDER_TYPE"
    }
}
