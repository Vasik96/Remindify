package com.vasik96.remindify.ui.home;

import static android.widget.Toast.LENGTH_SHORT;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import com.google.android.material.card.MaterialCardView;
import androidx.recyclerview.widget.LinearSmoothScroller;
import android.content.res.ColorStateList;
import com.google.android.material.button.MaterialButton;
import com.vasik96.remindify.ui.ChipAnimator;
import com.google.android.material.color.MaterialColors;
import androidx.appcompat.widget.ListPopupWindow;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.search.SearchView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.vasik96.remindify.Categorization;
import com.vasik96.remindify.DriveAuthManager;
import com.vasik96.remindify.FileHandling;
import com.vasik96.remindify.ClosestReminderWidget;
import com.vasik96.remindify.FirestoreSyncManager;
import com.vasik96.remindify.NotificationScheduler;
import com.vasik96.remindify.R;
import com.vasik96.remindify.ReminderBottomSheetDialog;
import com.vasik96.remindify.ReminderItem;
import com.vasik96.remindify.databinding.FragmentHomeBinding;
import com.vasik96.remindify.lists.ReminderAdapter;
import static com.google.android.material.search.SearchView.TransitionState;
import static com.vasik96.remindify.Categorization.Category.CATEGORY_ALL;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.everything.android.ui.overscroll.OverScrollDecoratorHelper;

public class HomeFragment extends Fragment implements ReminderBottomSheetDialog.ReminderCreationListener {

    private FragmentHomeBinding binding;
    private View root;
    private FloatingActionButton addReminderButton;
    private ReminderAdapter reminderAdapter;
    private Context context;
    private boolean missedNotificationsDelivered = false;
    private List<ReminderItem> reminderList;
    private RecyclerView searchResultsRecyclerView;
    private ReminderAdapter searchResultsAdapter;
    private RecyclerView recyclerViewMain;
    private CircularProgressIndicator loadingIndicator;
    private Chip activeFilterChip;
    private Categorization.Category currentCategory = CATEGORY_ALL;


    private static final String PREFS = "drive_prefs";
    private static final String KEY_LINKED = "drive_linked";

    private DriveAuthManager driveAuthManager;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        driveAuthManager = new DriveAuthManager((AppCompatActivity) requireActivity());
    }


    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        root = binding.getRoot();
        context = requireContext();

        addReminderButton = binding.addReminderButton;

        recyclerViewMain = binding.recyclerView;

        loadingIndicator = binding.loadingIndicator;
        activeFilterChip = binding.activeFilterChip;
        activeFilterChip.setOnCloseIconClickListener(v -> applyCategory(CATEGORY_ALL));
        activeFilterChip.setOnClickListener(v -> showFilterMenu());
        binding.filterButton.setOnClickListener(v -> showFilterMenu());

        setupRecyclerView();
        setupSearchView();
        checkAndAssignIdsToReminders(getContext());

        select_ALLcategory();

        addReminderButton.setOnClickListener(v -> openReminderDialog());

        loadingIndicator.setVisibility(View.VISIBLE);

        MaterialToolbar toolbar = binding.toolbar;
        toolbar.setOnMenuItemClickListener(new Toolbar.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                if (item.getItemId() == R.id.action_profile) {
                    onProfileClicked();
                    return true;
                }
                if (item.getItemId() == R.id.action_clean) {
                    new MaterialAlertDialogBuilder(context, R.style.Theme_Reminder_DeleteDialog)
                            .setIcon(R.drawable.ic_delete_sweep)
                            .setTitle(context.getString(R.string.clean_reminders))
                            .setMessage(context.getString(R.string.description_cleanup))
                            .setPositiveButton(context.getString(R.string.delete_button), (dialog, which) -> cleanReminders(reminderAdapter))
                            .setNegativeButton(context.getString(R.string.cancel_txt), (dialog, which) -> dialog.dismiss())
                            .show();

                    return true;
                }

                updateProfileIcon();


                return false;
            }
        });

        updateProfileIcon();

        return root;
    }


    private void onProfileClicked() {
        if (isLinked()) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.drive_signout_title)
                    .setMessage(R.string.drive_signout_message)
                    .setPositiveButton(R.string.drive_disconnect, (d, w) -> {
                        DriveAuthManager.signOut(requireContext(), () -> {
                            // Ensure UI updates happen on the main thread
                            if (getActivity() != null) {
                                getActivity().runOnUiThread(this::updateProfileIcon);
                            }
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            driveAuthManager.startSignIn(new DriveAuthManager.AuthCallback() {
                @Override
                public void onSuccess(String email) {
                    Log.d("HomeFragment", "Successfully linked Drive: " + email);
                    updateProfileIcon();
                }

                @Override
                public void onFailure() {
                    Log.d("HomeFragment", "Drive sign-in failed or cancelled");
                    updateProfileIcon();
                }
            });
        }
    }

    private void updateProfileIcon() {
        if (binding == null || binding.toolbar == null) return;

        MenuItem item = binding.toolbar.getMenu().findItem(R.id.action_profile);
        if (item == null) return;

        boolean linked = isLinked();

        // Set the new icon & title
        item.setIcon(linked ? R.drawable.ic_person_signedin : R.drawable.ic_person);
        item.setTitle(linked ? R.string.profile_connected : R.string.profile_sign_in);

        // Force toolbar to invalidate and redraw its menu items
        binding.toolbar.invalidate();
    }

    private boolean isLinked() {
        return requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_LINKED, false);
    }


    @Override
    public void onResume() {
        super.onResume();
        updateProfileIcon();
    }



    private void cleanReminders(ReminderAdapter adapter) {
        boolean was_something_deleted = false;

        Categorization.Category current_category = adapter.getCurrentCategory();
        JSONArray reminders = FileHandling.loadRemindersFromFile(context);

        for (int i = 0; i < reminders.length(); i++) {
            try {
                JSONObject reminderJSON = reminders.getJSONObject(i);
                ReminderItem reminder_item = ReminderItem.fromJSON(reminderJSON);

                if (reminder_item.isDelivered() && reminder_item.getReminderType() == ReminderItem.ReminderType.ONE_TIME) {
                    Log.d("cleanReminders", "reminder is delivered/done: " + reminder_item.getName());
                    FileHandling.deleteEntryById(context, reminder_item.getId());
                    was_something_deleted = true;
                }

            } catch (JSONException e) {
                e.printStackTrace();
            }
        }

        if (was_something_deleted) {
            reloadRecyclerViewNow(current_category);
            Toast.makeText(context, context.getString(R.string.cleanup_success), LENGTH_SHORT).show();
        }
        else {
            Toast.makeText(context, context.getString(R.string.nothing_to_delete), LENGTH_SHORT).show();
        }
    }

    private static final Categorization.Category[] FILTER_CATEGORIES = {
            CATEGORY_ALL, Categorization.Category.CATEGORY_ONETIME, Categorization.Category.CATEGORY_DAILY,
            Categorization.Category.CATEGORY_WEEKLY, Categorization.Category.CATEGORY_MONTHLY,
            Categorization.Category.CATEGORY_QUARTERLY, Categorization.Category.CATEGORY_YEARLY
    };
    private static final int[] FILTER_LABELS = {
            R.string.categorization_all, R.string.categorization_onetime, R.string.categorization_daily,
            R.string.categorization_weekly, R.string.categorization_monthly, R.string.categorization_3months,
            R.string.categorization_yearly
    };

    private void showFilterMenu() {
        Context ctx = requireContext();
        String[] labels = new String[FILTER_LABELS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(FILTER_LABELS[i]);

        ArrayAdapter<String> adapter = new ArrayAdapter<String>(ctx, R.layout.item_filter_option, R.id.filter_option_text, labels) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                ((android.widget.RadioButton) row.findViewById(R.id.filter_option_radio))
                        .setChecked(FILTER_CATEGORIES[position] == currentCategory);
                return row;
            }
        };

        ListPopupWindow popup = new ListPopupWindow(ctx);
        popup.setAnchorView(binding.filterButton);
        popup.setAdapter(adapter);
        popup.setModal(true);
        popup.setBackgroundDrawable(ContextCompat.getDrawable(ctx, R.drawable.popup_menu_bg));
        popup.setDropDownGravity(android.view.Gravity.END);

        // size the popup to its content so the radios sit right at the end
        int width = 0;
        View measureRow = null;
        android.widget.FrameLayout parent = new android.widget.FrameLayout(ctx);
        for (int i = 0; i < adapter.getCount(); i++) {
            measureRow = adapter.getView(i, measureRow, parent);
            measureRow.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            width = Math.max(width, measureRow.getMeasuredWidth());
        }
        popup.setContentWidth(width);

        popup.setOnItemClickListener((p, v, position, id) -> {
            popup.dismiss();
            applyCategory(FILTER_CATEGORIES[position]);
        });
        popup.show();
    }

    private void applyCategory(Categorization.Category category) {
        currentCategory = category;
        reminderAdapter.setSelectedCategory(category);
        reloadRecyclerViewNow(category);

        boolean active = category != CATEGORY_ALL;
        if (active) {
            for (int i = 0; i < FILTER_CATEGORIES.length; i++) {
                if (FILTER_CATEGORIES[i] == category) activeFilterChip.setText(FILTER_LABELS[i]);
            }
        }
        ChipAnimator.animateVisibility(activeFilterChip, active);

        // neutral like Google Settings' icon buttons; a subtle tint while a filter is on
        MaterialButton filterButton = (MaterialButton) binding.filterButton;
        int bg = MaterialColors.getColor(filterButton, active
                ? com.google.android.material.R.attr.colorSecondaryContainer : com.google.android.material.R.attr.colorSurfaceContainerHigh);
        int fg = MaterialColors.getColor(filterButton, active
                ? com.google.android.material.R.attr.colorOnSecondaryContainer : com.google.android.material.R.attr.colorOnSurfaceVariant);
        filterButton.setBackgroundTintList(ColorStateList.valueOf(bg));
        filterButton.setIconTint(ColorStateList.valueOf(fg));
    }


    @Override
    public void onReminderSaved(ReminderItem reminder, boolean isEditing) {
        if (isEditing) {
            // some alarms are registered under the reminder's name; drop the old one so a rename can't fire twice
            for (ReminderItem old : reminderList) {
                if (old.getId().equals(reminder.getId())) {
                    NotificationScheduler.cancelNotification(requireContext(), old.getName());
                    break;
                }
            }
        }
        saveReminderDetails(reminder, isEditing);
        showSavedToast(isEditing);
    }

    private void setupRecyclerView() {
        recyclerViewMain.setLayoutManager(new LinearLayoutManager(context));
        reminderAdapter = new ReminderAdapter(context);
        reminderAdapter.setHomeFragment(this);
        recyclerViewMain.setAdapter(reminderAdapter);
        OverScrollDecoratorHelper.setUpOverScroll(recyclerViewMain, OverScrollDecoratorHelper.ORIENTATION_VERTICAL);
        loadReminders(CATEGORY_ALL);
    }

    private void reloadRecyclerView(Categorization.Category category) {
        recyclerViewMain.setLayoutManager(new LinearLayoutManager(context));
        reminderAdapter = new ReminderAdapter(context);
        reminderAdapter.setHomeFragment(this);
        recyclerViewMain.setAdapter(reminderAdapter);
        OverScrollDecoratorHelper.setUpOverScroll(recyclerViewMain, OverScrollDecoratorHelper.ORIENTATION_VERTICAL);

        loadReminders(category);
    }

    private void reloadRecyclerViewNow(Categorization.Category category) {
        recyclerViewMain.setLayoutManager(new LinearLayoutManager(context));
        reminderAdapter = new ReminderAdapter(context);
        reminderAdapter.setHomeFragment(this);
        recyclerViewMain.setAdapter(reminderAdapter);
        OverScrollDecoratorHelper.setUpOverScroll(recyclerViewMain, OverScrollDecoratorHelper.ORIENTATION_VERTICAL);

        loadRemindersNoDelay(category);
    }





    public void editReminder(String reminderId) {
        ReminderItem reminderToEdit = null;
        for (ReminderItem reminder : reminderList) {
            if (reminder.getId().equals(reminderId)) {
                reminderToEdit = reminder;
                break;
            }
        }

        if (reminderToEdit == null) {
            Toast.makeText(context, R.string.edit_error, LENGTH_SHORT).show();
            return;
        }
        showReminderSheet(ReminderBottomSheetDialog.editReminder(reminderToEdit));
    }




    public void checkAndAssignIdsToReminders(Context context) {
        JSONArray jsonArray = FileHandling.loadRemindersFromFile(context);

        boolean isUpdated = false;

        for (int i = 0; i < jsonArray.length(); i++) {
            try {
                JSONObject jsonObject = jsonArray.getJSONObject(i);

                String id = jsonObject.optString("id", "");
                if (id.isEmpty()) {
                    id = FileHandling.generateUniqueId();
                    jsonObject.put("id", id);
                    isUpdated = true;
                }
            } catch (JSONException e) {
                Log.e("HomeFragment", "Error checking and assigning IDs to reminders", e);
            }
        }


        if (isUpdated) {
            FileHandling.overwriteRemindersToFile(context, jsonArray);
        }
    }




    private void openReminderDialog() {
        showReminderSheet(ReminderBottomSheetDialog.newReminder());
    }

    private void showReminderSheet(ReminderBottomSheetDialog sheet) {
        List<String> reminderNames = new ArrayList<>();
        for (ReminderItem item : reminderList) {
            reminderNames.add(item.getName().toLowerCase());
        }
        sheet.setExistingReminderNames(reminderNames);
        sheet.setListener(this);
        sheet.show(getParentFragmentManager(), "ReminderBottomSheetDialog");
    }

    private void showSavedToast(boolean edited) {
        Toast.makeText(requireContext(),
                edited ? R.string.snackbar_reminder_edited : R.string.snackbar_reminder_scheduled,
                LENGTH_SHORT).show();
    }








    public boolean isNameDuplicate(String name) {
        for (ReminderItem item : reminderList) {
            if (item.getName().equalsIgnoreCase(name)) {
                return true;
            }
        }

        JSONArray jsonArray = FileHandling.loadRemindersFromFile(context);
        for (int i = 0; i < jsonArray.length(); i++) {
            try {
                JSONObject jsonObject = jsonArray.getJSONObject(i);
                ReminderItem existingItem = ReminderItem.fromJSON(jsonObject);
                if (existingItem.getName().equalsIgnoreCase(name)) {
                    return true;
                }
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }

        return false;
    }


    public void saveReminderDetails(ReminderItem reminder, boolean isEditing) {
        String reminderId = reminder.getId();
        int year = reminder.getYear(), month = reminder.getMonth(), day = reminder.getDay();
        int hour = reminder.getHour(), minute = reminder.getMinute();

        Context context = requireContext();

        JSONArray jsonArray = FileHandling.loadRemindersFromFile(context);
        JSONArray updatedJsonArray = new JSONArray();

        try {
            for (int i = 0; i < jsonArray.length(); i++) {
                JSONObject jsonObject = jsonArray.getJSONObject(i);
                ReminderItem existingItem = ReminderItem.fromJSON(jsonObject);

                if (isEditing && existingItem.getId().equals(reminderId)) {
                    continue;
                }

                updatedJsonArray.put(jsonObject);
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }

        ReminderItem updatedReminder = reminder;

        try {
            updatedJsonArray.put(updatedReminder.toJSON());
        } catch (JSONException e) {
            e.printStackTrace();
        }

        FileHandling.overwriteRemindersToFile(context, updatedJsonArray);


        int position = -1;
        for (int i = 0; i < reminderList.size(); i++) {
            if (reminderList.get(i).getId().equals(reminderId)) {
                position = i;
                break;
            }
        }

        if (position != -1) {
            reminderAdapter.editItem(position, updatedReminder);
        } else {
            reminderAdapter.addItem(updatedReminder);
        }


        // scheduling
        if (isEditing) {
            NotificationScheduler.rescheduleNotification(
                    year, month, day, hour, minute, context, reminderId
            );
        } else {
            NotificationScheduler.scheduleNotification(
                    year, month, day, hour, minute, context, reminderId
            );
        }


        reloadRecyclerViewNow(currentCategory);

        // update widget
        ClosestReminderWidget.updateWidgetDetails(context);
    }



    private void setupSearchView() {
        SearchView searchView = binding.searchView;

        searchResultsRecyclerView = searchView.findViewById(R.id.search_results_recycler_view);
        searchResultsRecyclerView.setLayoutManager(new LinearLayoutManager(context));

        searchResultsAdapter = new ReminderAdapter(context);
        searchResultsAdapter.setSearchMode(this::jumpToReminder);
        searchResultsRecyclerView.setAdapter(searchResultsAdapter);

        EditText searchEditText = searchView.getEditText();


        OverScrollDecoratorHelper.setUpOverScroll(searchResultsRecyclerView, OverScrollDecoratorHelper.ORIENTATION_VERTICAL);

        searchEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterSearchResults(s.toString());
                Log.d("Search", "Text changed: " + s);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        searchView.addTransitionListener((searchView1, previousState, newState) -> {
            if (newState == TransitionState.HIDDEN || newState == TransitionState.HIDING) {
                searchResultsAdapter.setReminders(new ArrayList<>());
                addReminderButton.show();
            }
            if (newState == TransitionState.SHOWING || newState == TransitionState.SHOWN) {
                addReminderButton.hide();
            }
        });
    }


    /** Closes search and scrolls the main list to the reminder, then briefly highlights it. */
    private void jumpToReminder(ReminderItem item) {
        binding.searchView.hide();
        // let the search view collapse first, then scroll
        recyclerViewMain.postDelayed(() -> scrollToReminder(item.getId(), true), 250);
    }

    private void scrollToReminder(String reminderId, boolean retryWithAllFilter) {
        if (binding == null) return;
        int position = -1;
        List<ReminderItem> current = reminderAdapter.getCurrentList();
        for (int i = 0; i < current.size(); i++) {
            if (current.get(i).getId().equals(reminderId)) {
                position = i;
                break;
            }
        }
        if (position == -1) {
            // hidden by the active filter (e.g. after a sync) -> show all and try once more
            if (retryWithAllFilter && currentCategory != CATEGORY_ALL) {
                applyCategory(CATEGORY_ALL);
                recyclerViewMain.postDelayed(() -> scrollToReminder(reminderId, false), 350);
            }
            return;
        }

        binding.appBar.setExpanded(true, true);
        LinearSmoothScroller scroller = new LinearSmoothScroller(requireContext()) {
            @Override
            protected int getVerticalSnapPreference() {
                return SNAP_TO_START;
            }
        };
        scroller.setTargetPosition(position);
        RecyclerView.LayoutManager lm = recyclerViewMain.getLayoutManager();
        if (lm == null) return;
        lm.startSmoothScroll(scroller);

        final int target = position;
        recyclerViewMain.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;
                rv.removeOnScrollListener(this);
                highlight(target);
            }
        });
        // already visible -> no scroll happens, highlight right away
        recyclerViewMain.postDelayed(() -> {
            if (recyclerViewMain.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) highlight(target);
        }, 120);
    }

    private void highlight(int position) {
        RecyclerView.ViewHolder vh = recyclerViewMain.findViewHolderForAdapterPosition(position);
        if (vh == null) return;
        MaterialCardView card = vh.itemView.findViewById(R.id.reminder_card);
        if (card == null || card.getTag(R.id.tag_highlighting) != null) return;
        card.setTag(R.id.tag_highlighting, Boolean.TRUE);

        ColorStateList oldStroke = card.getStrokeColorStateList();
        int oldWidth = card.getStrokeWidth();
        card.setStrokeColor(ColorStateList.valueOf(MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary)));
        card.setStrokeWidth(Math.round(2 * getResources().getDisplayMetrics().density));
        card.animate().scaleX(1.03f).scaleY(1.03f).setDuration(140).withEndAction(() ->
                card.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start()).start();
        card.postDelayed(() -> {
            card.setStrokeColor(oldStroke);
            card.setStrokeWidth(oldWidth);
            card.setTag(R.id.tag_highlighting, null);
        }, 1200);
    }

    @Override
    public void onStart() {
        super.onStart();
        FirestoreSyncManager.setChangeListener(() -> {
            if (isAdded() && binding != null) {
                reloadRecyclerView(currentCategory);
            }
        });
    }

    @Override
    public void onStop() {
        super.onStop();
        FirestoreSyncManager.setChangeListener(null);
    }

    private void filterSearchResults(String query) {
        if (query.isEmpty()) {
            searchResultsAdapter.setReminders(new ArrayList<>());
            Log.d("Search", "query empty");
            return;
        }

        List<ReminderItem> filteredList = new ArrayList<>();
        for (ReminderItem item : reminderList) {
            if (item.getName().toLowerCase().contains(query.toLowerCase())) {
                filteredList.add(item);
            }
        }

        Log.d("Search", "Filtered reminders: " + filteredList.size());
        searchResultsAdapter.setReminders(filteredList);
    }


    private void loadReminders(Categorization.Category category) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler mainHandler = new Handler(Looper.getMainLooper());

        mainHandler.postDelayed(() -> {
            executor.execute(() -> {
                JSONArray jsonArray = FileHandling.loadRemindersFromFile(context);
                List<ReminderItem> tempReminderList = new ArrayList<>();

                if (jsonArray.length() == 0) {
                    Log.d("LoadReminders", "No reminders found in file.");
                }

                try {
                    for (int i = 0; i < jsonArray.length(); i++) {
                        JSONObject jsonObject = jsonArray.getJSONObject(i);
                        ReminderItem reminder = ReminderItem.fromJSON(jsonObject);

                        if (category == CATEGORY_ALL || reminder.getCategory() == category) {
                            tempReminderList.add(reminder);
                        }
                    }
                } catch (Exception e) {
                    mainHandler.post(() -> {
                        Toast.makeText(context, "Error loading reminders", LENGTH_SHORT).show();
                    });
                    Log.e("LoadReminders", "JSON Parsing Error: ", e);
                }

                mainHandler.post(() -> {
                    reminderList = tempReminderList;
                    reminderAdapter.setReminders(reminderList);

                    if (!missedNotificationsDelivered) {
                        missedNotificationsDelivered = true;
                    }

                    loadingIndicator.setVisibility(View.GONE);
                });

                executor.shutdown();
            });
        }, 300);
    }

    private void loadRemindersNoDelay(Categorization.Category category) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler mainHandler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            JSONArray jsonArray = FileHandling.loadRemindersFromFile(context);
            List<ReminderItem> tempReminderList = new ArrayList<>();

            if (jsonArray.length() == 0) {
                Log.d("LoadReminders", "No reminders found in file.");
            }

            try {
                for (int i = 0; i < jsonArray.length(); i++) {
                    JSONObject jsonObject = jsonArray.getJSONObject(i);
                    ReminderItem reminder = ReminderItem.fromJSON(jsonObject);

                    if (category == CATEGORY_ALL || reminder.getCategory() == category) {
                        tempReminderList.add(reminder);
                    }
                }
            } catch (Exception e) {
                mainHandler.post(() -> {
                    Toast.makeText(context, "Error loading reminders", LENGTH_SHORT).show();
                });
                Log.e("LoadReminders", "JSON Parsing Error: ", e);
            }

            mainHandler.post(() -> {
                reminderList = tempReminderList;
                reminderAdapter.setReminders(reminderList);

                if (!missedNotificationsDelivered) {
                    missedNotificationsDelivered = true;
                }

                loadingIndicator.setVisibility(View.GONE);
            });

            executor.shutdown();
        });
    }


    public void showDeleteConfirmationDialog(String reminderId, String reminderName) {
        Log.d("HomeFragment", "Showing delete confirmation dialog for reminder ID: " + reminderId + ", Name: " + reminderName);

        new MaterialAlertDialogBuilder(context, R.style.Theme_Reminder_DeleteDialog)
                .setTitle(R.string.delete_reminder_dialog_title)
                .setIcon(R.drawable.ic_delete)
                .setMessage(R.string.question_txt_delete)
                .setPositiveButton(R.string.delete_button, (dialog, which) -> {
                    Log.d("HomeFragment", "Confirmed deletion for reminder id: " + reminderId);

                    reminderAdapter.removeItem(reminderId);
                    NotificationScheduler.cancelNotification(context, reminderName);

                    FileHandling.deleteEntryById(context, reminderId);
                    Toast.makeText(context, "Reminder deleted", LENGTH_SHORT).show();
                    reloadRecyclerViewNow(currentCategory);
                })
                .setNegativeButton(R.string.cancel_txt, null)
                .show();
    }



    private void select_ALLcategory() {
        applyCategory(CATEGORY_ALL);
    }




    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
