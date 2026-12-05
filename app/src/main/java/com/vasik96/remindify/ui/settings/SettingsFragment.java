package com.vasik96.remindify.ui.settings;

import static com.vasik96.remindify.AppThemeDialog.PREF_THEME_KEY;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.OvershootInterpolator;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.slider.Slider;
import com.vasik96.remindify.AppThemeDialog;
import com.vasik96.remindify.BiometryPrompt;
import com.vasik96.remindify.ClosestReminderWidget;
import com.vasik96.remindify.DriveSyncManager;
import com.vasik96.remindify.FileHandling;
import com.vasik96.remindify.NotificationScheduler;
import com.vasik96.remindify.R;
import com.vasik96.remindify.databinding.FragmentSettingsBinding;
import com.vasik96.remindify.ui.notes.NotesConfig;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class SettingsFragment extends Fragment {

    private FragmentSettingsBinding binding;
    private Context context;
    View languageButton;
    View appThemeButton;
    View printJsonButton;
    View restoreFromDriveButton;

    View backupButton;
    View restoreButton;

    Slider w_transparency_slider;

    MaterialSwitch notes_auth_switch;

    private ActivityResultLauncher<Intent> exportJsonLauncher;
    private ActivityResultLauncher<Intent> importJsonLauncher;

    public static final String WIDGET_TRANSPARENCY = "w_transparency";

    private CompoundButton.OnCheckedChangeListener authSwitchListener;


    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {

        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        View root = binding.getRoot();

        context = getContext();

        languageButton = binding.languageSetting;
        appThemeButton = binding.appTheme;
        printJsonButton = binding.printJson;
        backupButton = binding.exportFile;
        restoreButton = binding.importFile;
        w_transparency_slider = binding.wtSlider;
        notes_auth_switch = binding.notesAuthSwitch;
        restoreFromDriveButton = binding.loadFromDrive;

        MaterialToolbar toolbar = binding.toolbar;
        toolbar.setNavigationOnClickListener(v -> requireActivity().onBackPressed());

        notes_auth_switch.setChecked(NotesConfig.is_auth_needed(context));
        binding.notesAuthCard.setOnClickListener(v -> notes_auth_switch.toggle());


        setupButtonListeners();

        return root;
    }

    private void setupButtonListeners() {
        languageButton.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                startLanguageIntent();
            } else {
                Toast.makeText(context, "Unsupported Android version", Toast.LENGTH_SHORT).show();
            }
        });

        appThemeButton.setOnClickListener(v -> {
            AppThemeDialog appThemeDialog = new AppThemeDialog(requireContext(), () -> {
                requireActivity().runOnUiThread(() -> {
                    requireActivity().recreate();
                });
            });
            appThemeDialog.showThemeDialog();
        });

        printJsonButton.setOnClickListener(v -> {
            JSONArray reminders = FileHandling.loadRemindersFromFile(context);
            FileHandling.printPrettyJSON(reminders);
        });

        exportJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        exportJsonToUri(uri);
                    }
                });

        importJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        importJsonFromUri(uri);
                    }
                });



        backupButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "reminders.json");
            exportJsonLauncher.launch(intent);
        });

        restoreButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            importJsonLauncher.launch(intent);
        });

        restoreFromDriveButton.setOnClickListener(v -> {
            if (!DriveSyncManager.isLinked(requireContext())) {
                Toast.makeText(requireContext(), "Please sign in to Google Drive first", Toast.LENGTH_SHORT).show();
                return;
            }

            // Inflate custom dialog layout
            View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_drive_sync_status, null);

            CircularProgressIndicator progressIndicator = dialogView.findViewById(R.id.sync_progress_indicator);
            ImageView statusIcon = dialogView.findViewById(R.id.sync_status_icon);
            TextView statusText = dialogView.findViewById(R.id.sync_status_text);
            TextView errorText = dialogView.findViewById(R.id.sync_error_text);
            MaterialButton closeButton = dialogView.findViewById(R.id.btn_close_sync_dialog);

            // Build and display non-cancelable loading dialog
            AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                    .setView(dialogView)
                    .setCancelable(false)
                    .create();


            closeButton.setOnClickListener(b -> dialog.dismiss());
            dialog.show();

            Window window = dialog.getWindow();
            if (window != null) {
                DisplayMetrics metrics = requireContext().getResources().getDisplayMetrics();
                int dialogWidth = (int) (metrics.widthPixels * 0.60f);

                window.setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
            }

            // Trigger Drive Sync
            DriveSyncManager.syncReminders(requireContext(), new DriveSyncManager.SyncCallback() {
                @Override
                public void onSuccess(int addedCount) {
                    if (!isAdded()) return;

                    String successMsg = addedCount > 0
                            ? "Added " + addedCount + " new reminder(s)"
                            : "Everything up to date";

                    statusText.setText(successMsg);
                    statusIcon.setImageResource(R.drawable.ic_check_circle); // Ensure you have a checkmark drawable
                    TypedValue typedValue = new TypedValue();
                    requireContext().getTheme().resolveAttribute(
                            com.google.android.material.R.attr.colorSecondary,
                            typedValue,
                            true
                    );
                    int activePrimaryColor = typedValue.data;

                    statusIcon.setColorFilter(activePrimaryColor);

                    // Smooth transition from Progress Indicator -> Animated Icon
                    progressIndicator.animate()
                            .alpha(0f)
                            .setDuration(200)
                            .withEndAction(() -> {
                                progressIndicator.setVisibility(View.GONE);
                                statusIcon.setVisibility(View.VISIBLE);
                                statusIcon.animate()
                                        .alpha(1f)
                                        .scaleX(1.1f)
                                        .scaleY(1.1f)
                                        .setDuration(250)
                                        .setInterpolator(new OvershootInterpolator())
                                        .withEndAction(() -> {
                                            // Settle scale
                                            statusIcon.animate().scaleX(1.0f).scaleY(1.0f).setDuration(100).start();

                                            // Dismiss dialog after checkmark animation completes
                                            statusIcon.postDelayed(() -> {
                                                if (dialog.isShowing()) {
                                                    dialog.dismiss();
                                                }
                                            }, 800);
                                        }).start();
                            }).start();
                }

                @Override
                public void onFailure(Exception e) {
                    if (!isAdded()) return;

                    statusText.setText("Sync failed");
                    errorText.setText(e.getMessage());
                    errorText.setVisibility(View.VISIBLE);
                    closeButton.setVisibility(View.VISIBLE);

                    statusIcon.setImageResource(R.drawable.ic_error_circle); // Ensure you have an error drawable
                    statusIcon.setColorFilter(requireContext().getColor(com.google.android.material.R.color.design_default_color_error));

                    // Smooth transition from Progress Indicator -> Error X
                    progressIndicator.animate()
                            .alpha(0f)
                            .setDuration(200)
                            .withEndAction(() -> {
                                progressIndicator.setVisibility(View.GONE);
                                statusIcon.setVisibility(View.VISIBLE);
                                statusIcon.animate()
                                        .alpha(1f)
                                        .scaleX(1.0f)
                                        .scaleY(1.0f)
                                        .setDuration(250)
                                        .setInterpolator(new OvershootInterpolator())
                                        .start();
                            }).start();
                }
            });
        });


        w_transparency_slider.setValue(context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).getFloat(WIDGET_TRANSPARENCY, 0f));
        w_transparency_slider.addOnSliderTouchListener(sliderTouchListener);
        updateTransparencyLabel(w_transparency_slider.getValue());
        w_transparency_slider.addOnChangeListener((slider, value, fromUser) -> updateTransparencyLabel(value));


        syncThumbIconTint(notes_auth_switch); // theming, thumb icon color
        notes_auth_switch.setThumbIconDrawable(getThumbDrawable(notes_auth_switch.isChecked(), getContext()));

        authSwitchListener = (buttonView, isChecked) -> {
            notes_auth_switch.setOnCheckedChangeListener(null);
            notes_auth_switch.setChecked(!isChecked);

            BiometryPrompt biometryPrompt = new BiometryPrompt(requireContext(), new BiometryPrompt.AuthenticationCallback() {
                @Override
                public boolean onAuthenticationSucceeded() {
                    notes_auth_switch.setChecked(isChecked);
                    NotesConfig.save_auth_value(requireContext(), isChecked);
                    notes_auth_switch.setThumbIconDrawable(getThumbDrawable(isChecked, getContext()));

                    notes_auth_switch.setOnCheckedChangeListener(authSwitchListener);
                    return true;
                }

                @Override
                public void onAuthenticationFailed() {
                    Toast.makeText(requireContext(), "auth failed", Toast.LENGTH_SHORT).show();
                    notes_auth_switch.setOnCheckedChangeListener(authSwitchListener);
                }
            });

            biometryPrompt.promptAuthentication();
        };
        notes_auth_switch.setOnCheckedChangeListener(authSwitchListener);



    }

    private void updateTransparencyLabel(float value) {
        binding.wtValue.setText(Math.round(value * 100) + " %");
    }

    private final Slider.OnSliderTouchListener sliderTouchListener =
            new Slider.OnSliderTouchListener() {
                @Override
                public void onStartTrackingTouch(@NonNull Slider slider) {

                }

                @Override
                public void onStopTrackingTouch(@NonNull Slider slider) {
                    SharedPreferences sharedPreferences = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE);
                    sharedPreferences.edit().putFloat(WIDGET_TRANSPARENCY, slider.getValue()).apply();

                    ClosestReminderWidget.updateWidgetDetails(context);

                }
            };

    private void exportJsonToUri(Uri uri) {
        try (OutputStream os = requireContext().getContentResolver().openOutputStream(uri)) {
            if (os != null) {
                JSONArray jsonArray = FileHandling.loadRemindersFromFile(requireContext());
                String json = jsonArray.toString();
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.flush();
                Toast.makeText(requireContext(), context.getString(R.string.export_success), Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            Toast.makeText(requireContext(), "Backup failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }


    private void importJsonFromUri(Uri uri) {
        try (InputStream is = requireContext().getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {

            StringBuilder jsonBuilder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                jsonBuilder.append(line);
            }

            String importedJson = jsonBuilder.toString();

            try {
                JSONArray jsonArray = new JSONArray(importedJson);

                FileHandling.overwriteRemindersToFile(requireContext(), jsonArray);
                NotificationScheduler.scheduleNotificationsAfterBoot(context);
                ClosestReminderWidget.updateWidgetDetails(context);
                FileHandling.checkFileAndUpdate(context);

                Toast.makeText(requireContext(), context.getString(R.string.import_success), Toast.LENGTH_SHORT).show();
            } catch (JSONException e) {
                Toast.makeText(requireContext(), "Invalid JSON format", Toast.LENGTH_LONG).show();
                Log.e("ImportJSON", "JSON Parsing error", e);
            }

        } catch (IOException e) {
            Toast.makeText(requireContext(), "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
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



    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void startLanguageIntent() {
        Intent intent = new Intent(Settings.ACTION_APP_LOCALE_SETTINGS);
        intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
        startActivity(intent);
    }


    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
