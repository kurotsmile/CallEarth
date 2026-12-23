package com.carrot28.callearth;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final int REQUEST_DEFAULT_DIALER = 1001;
    private static final int REQUEST_CALL_PERMISSION = 1002;
    private static final int REQUEST_CONTACTS_PERMISSION = 1003;
    private static final int REQUEST_WRITE_CONTACTS_PERMISSION = 1004;
    private static final int REQUEST_EXPORT_VCARD = 1005;
    private static final int REQUEST_IMPORT_VCARD = 1006;
    private static final int REQUEST_EXPORT_ALL_CONTACTS_PERMISSION = 1007;
    private static final int REQUEST_EXPORT_CONTACTS_FOLDER = 1008;
    private static final int REQUEST_ADD_CONTACT_PERMISSION = 1009;
    private static final int REQUEST_EDIT_CONTACT = 1010;
    private static final int REQUEST_EDIT_CONTACT_PERMISSION = 1011;
    private static final int REQUEST_CALL_LOG_PERMISSION = 1012;
    private static final int REQUEST_WRITE_CALL_LOG_PERMISSION = 1013;
    private static final int DIRECTORY_PAGE_SIZE = 30;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private FrameLayout content;
    private View navDirectory, navMyContacts, navCall, navHistory, navMenu;
    private TextView navDirectoryLabel, navMyContactsLabel, navCallLabel, navHistoryLabel, navMenuLabel;
    private View topHeader;
    private EditText directorySearch;
    private UserAdapter userAdapter;
    private UserAdapter myContactsAdapter;
    private android.content.SharedPreferences categories;
    private final java.util.List<User> localContacts = new java.util.ArrayList<>();
    private Spinner categoryFilter;
    private ArrayAdapter<String> categoryOptions;
    private View directoryView;
    private View directoryLoadingFooter;
    private View myContactsView;
    private boolean directoryLoaded;
    private boolean directoryLoading;
    private boolean directoryHasMore = true;
    private int directoryPage;
    private int directorySortMode = UserAdapter.SORT_DEFAULT;
    private long directoryCountryId;
    private int directoryRequest;
    private Spinner directoryCountrySpinner;
    private ArrayAdapter<DirectoryClient.Country> directoryCountryOptions;

    private boolean myContactsLoaded;
    private boolean myContactsLoading;
    private boolean showingMyContacts;
    private boolean detailFromMyContacts;
    private UserDetailCache detailCache;
    private ContactAds ads;
    private AvatarLoader avatarLoader;
    private AppIconLoader appIconLoader;
    private long activeDetailUserId = -1;
    private android.window.OnBackInvokedCallback detailOrSearchBack;
    private String pendingDialNumber;

    private static final class DialState {
        final String number;
        final User contact;
        final boolean directory;

        DialState(String number, User contact, boolean directory) {
            this.number = number;
            this.contact = contact;
            this.directory = directory;
        }
    }

    // Keep the dialed number in memory only while Android recreates this activity.
    @Override public Object onRetainNonConfigurationInstance() {
        EditText phone = content.findViewById(R.id.phone_input);
        if (phone == null) return null;
        View panel = content.findViewById(R.id.call_contact_panel);
        User contact = panel.getVisibility() == View.VISIBLE ? (User) panel.getTag() : null;
        return new DialState(phone.getText().toString(), contact,
                Boolean.TRUE.equals(panel.getTag(R.id.call_contact_source_label)));
    }

    private String pendingCallNumber;
    private long pendingDeleteContactId = -1;
    private String pendingVCard;
    private Handler contactsObserverHandler;
    private ContentObserver contactsObserver;
    private Handler callLookupHandler;
    private Runnable pendingCallLookup;
    private java.util.concurrent.Future<?> callLookupTask;
    private int callLookupGeneration;
    private boolean suppressCallNumberLookup;
    private AlertDialog addContactDialog;
    private AlertDialog editContactDialog;
    private String pendingAddContactName;
    private String pendingAddContactPhone;
    private long pendingEditContactId = -1;
    private SystemContactsClient.EditableContact pendingInternalEditContact;
    private View historyView;
    private boolean showingHistory;
    private boolean historyLoading;
    private CallHistoryEntry pendingHistoryDelete;
    private AlertDialog otherAppsDialog;
    private View searchResultsView;
    private boolean showingSearchResults;
    private boolean searchReturnToMyContacts;
    private boolean detailFromSearchResults;
    private int searchGeneration;
    private final Runnable refreshChangedContacts = this::refreshMyContactsIfNeeded;

    private void refreshMyContactsIfNeeded() {
        if (isFinishing() || isDestroyed() || !showingMyContacts || myContactsView == null
                || myContactsView.getParent() != content
                || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
        if (myContactsLoading) {
            contactsObserverHandler.postDelayed(refreshChangedContacts, 200);
            return;
        }
        loadMyContacts();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        content = findViewById(R.id.content);
        topHeader = findViewById(R.id.top_header);
        directorySearch = findViewById(R.id.search);
        navDirectory = findViewById(R.id.nav_directory);
        categories = getSharedPreferences("contact_categories", MODE_PRIVATE);
        navMyContacts = findViewById(R.id.nav_my_contacts);
        navCall = findViewById(R.id.nav_call);
        navHistory = findViewById(R.id.nav_history);
        navMenu = findViewById(R.id.nav_menu);
        navDirectoryLabel = findViewById(R.id.nav_directory_label);
        navMyContactsLabel = findViewById(R.id.nav_my_contacts_label);
        navCallLabel = findViewById(R.id.nav_call_label);
        navHistoryLabel = findViewById(R.id.nav_history_label);
        navMenuLabel = findViewById(R.id.nav_menu_label);
        findViewById(R.id.add_contact).setOnClickListener(v -> addContact(""));
        findViewById(R.id.submit_search).setOnClickListener(v -> submitContactSearch());
        callLookupHandler = new Handler(Looper.getMainLooper());
        ads = new ContactAds(this);
        detailCache = new UserDetailCache(this);
        avatarLoader = new AvatarLoader();
        appIconLoader = new AppIconLoader();
        observeSystemContacts();
        directorySearch.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            submitContactSearch();
            return true;
        });
        navDirectory.setOnClickListener(v -> showDirectory());
        navMyContacts.setOnClickListener(v -> showMyContacts());
        navCall.setOnClickListener(v -> showCall(null));
        navHistory.setOnClickListener(v -> showHistory());
        navMenu.setOnClickListener(v -> showMenu());

        DialState state = (DialState) getLastNonConfigurationInstance();
        if (state != null) {
            showCall(state.number, state.contact, state.directory);
            if (state.contact == null && !state.number.isEmpty()) {
                View call = content.getChildAt(0);
                scheduleCallContactLookup(call, call.findViewById(R.id.phone_input), state.number);
            }
            return;
        }
        pendingDialNumber = numberFromIntent(getIntent());
        if (Intent.ACTION_DIAL.equals(getIntent().getAction())) showCall(pendingDialNumber);
        else showDirectory();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_DIAL.equals(intent.getAction())) showCall(numberFromIntent(intent));
    }

    private void showDirectory() {
        showingSearchResults = false;
        detailFromSearchResults = false;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(true);
        select(navDirectory);
        if (directoryView == null) setupDirectory();
        swap(directoryView);
        if (!directoryLoaded && !directoryLoading) loadDirectory(true);
        if (directoryCountryOptions.getCount() == 1 && directoryCountrySpinner.isEnabled()) loadCountries();
    }

    private void showMyContacts() {
        showingSearchResults = false;
        detailFromSearchResults = false;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = true;
        setTopHeaderVisible(true);
        select(navMyContacts);
        if (myContactsView == null) setupMyContacts();
        swap(myContactsView);
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            showStatus(myContactsView, getString(R.string.contacts_permission_title),
                    getString(R.string.contacts_permission_message), false, true);
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS_PERMISSION);
        } else if (!myContactsLoaded) {
            loadMyContacts();
        }
    }

    private void submitContactSearch() {
        String query = directorySearch.getText().toString().trim();
        if (query.isEmpty()) {
            Toast.makeText(this, R.string.enter_search_query, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!showingSearchResults) searchReturnToMyContacts = showingMyContacts;
        int generation = ++searchGeneration;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        detailFromSearchResults = false;
        showingMyContacts = false;
        showingSearchResults = true;
        setTopHeaderVisible(true);
        directorySearch.clearFocus();
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(directorySearch.getWindowToken(), 0);

        View view = LayoutInflater.from(this).inflate(R.layout.view_search_results, content, false);
        searchResultsView = view;
        ((TextView) view.findViewById(R.id.search_results_title)).setText(
                getString(R.string.search_results_for, query));
        view.findViewById(R.id.search_results_back).setOnClickListener(v -> leaveSearchResults());
        swap(view);

        executor.execute(() -> {
            java.util.ArrayList<SearchContact> results = new java.util.ArrayList<>();
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                    == PackageManager.PERMISSION_GRANTED) {
                for (User user : new SystemContactsClient().search(getContentResolver(), query, 50)) {
                    results.add(new SearchContact(user, false));
                }
            }
            boolean directoryFailed = false;
            try {
                for (User user : new DirectoryClient().search(query, 50)) {
                    results.add(new SearchContact(user, true));
                }
            } catch (Exception ignored) {
                directoryFailed = true;
            }
            boolean apiFailed = directoryFailed;
            runOnUiThread(() -> {
                if (isFinishing() || generation != searchGeneration || view.getParent() != content) return;
                ProgressBar progress = view.findViewById(R.id.search_results_progress);
                TextView status = view.findViewById(R.id.search_results_status);
                ListView list = view.findViewById(R.id.search_results_list);
                progress.setVisibility(View.GONE);
                if (results.isEmpty()) {
                    status.setText(apiFailed
                            ? R.string.search_results_error : R.string.search_results_empty);
                    return;
                }
                view.findViewById(R.id.search_results_status_panel).setVisibility(View.GONE);
                SearchContactAdapter adapter = new SearchContactAdapter(this, results, avatarLoader,
                        result -> {
                            if (result.directoryContact) showUserDetail(result.user, true);
                            else showLocalContactDetail(result.user, true);
                        }, result -> showCall(result.user, result.directoryContact));
                list.setAdapter(adapter);
                list.setVisibility(View.VISIBLE);
                if (apiFailed) {
                    Toast.makeText(this, R.string.search_results_error, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void showSearchResultsAgain() {
        if (searchResultsView == null) {
            leaveSearchResults();
            return;
        }
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        detailFromSearchResults = false;
        showingMyContacts = false;
        showingSearchResults = true;
        setTopHeaderVisible(true);
        swap(searchResultsView);
    }

    private void leaveSearchResults() {
        searchGeneration++;
        showingSearchResults = false;
        detailFromSearchResults = false;
        if (searchReturnToMyContacts) showMyContacts();
        else showDirectory();
    }

    private void setupMyContacts() {
        myContactsView = LayoutInflater.from(this).inflate(R.layout.view_directory, content, false);
        myContactsAdapter = new UserAdapter(this, this::showLocalContactDetail, user -> showCall(user, false));
        myContactsAdapter.setMenuListener(user -> new AlertDialog.Builder(this)
                .setTitle(user.name)
                .setItems(new String[]{getString(R.string.move_category), getString(R.string.copy_category),
                        getString(R.string.call),
                        getString(R.string.sms), getString(R.string.user_details)}, (dialog, index) -> {
                    switch (index) {
                        case 0: moveCategory(user); break;
                        case 1: chooseCategory(user, true, null); break;
                        case 2: showCall(user, false); break;
                        case 3: openSmsComposer(user.phone); break;
                        case 4: showLocalContactDetail(user); break;
                    }
                }).show());
        myContactsView.findViewById(R.id.category_bar).setVisibility(View.VISIBLE);
        categoryFilter = myContactsView.findViewById(R.id.category_filter);
        categoryOptions = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item);
        categoryOptions.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        categoryOptions.add(getString(R.string.category_all));
        categoryOptions.addAll(categoryNames());
        categoryFilter.setAdapter(categoryOptions);
        View actions = myContactsView.findViewById(R.id.category_actions);
        actions.setOnClickListener(v -> {
            if (categoryFilter.getSelectedItemPosition() <= 0) return;
            String selected = (String) categoryFilter.getSelectedItem();
            new AlertDialog.Builder(this).setTitle(selected)
                    .setItems(new String[]{getString(R.string.rename_category), getString(R.string.delete_category)},
                            (dialog, index) -> {
                                if (index == 0) {
                                    editCategory(selected, null);
                                } else {
                                    new AlertDialog.Builder(this).setTitle(R.string.delete_category)
                                            .setMessage(getString(R.string.delete_category_message, selected))
                                            .setNegativeButton(R.string.cancel, null)
                                            .setPositiveButton(R.string.delete_category,
                                                    (confirm, which) -> updateCategory(selected, null))
                                            .show();
                                }
                            }).show();
        });
        categoryFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                actions.setVisibility(position > 0 ? View.VISIBLE : View.GONE);
                filterMyContacts();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        myContactsView.findViewById(R.id.add_category).setOnClickListener(v -> editCategory(null, null));
        ListView list = myContactsView.findViewById(R.id.user_list);
        list.setAdapter(myContactsAdapter);
        myContactsView.findViewById(R.id.retry).setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                loadMyContacts();
            } else {
                requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS_PERMISSION);
            }
        });
    }

    private java.util.List<String> categoryNames() {
        java.util.List<String> names = new java.util.ArrayList<>(
                categories.getStringSet("names", java.util.Collections.emptySet()));
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private void filterMyContacts() {
        if (!myContactsLoaded || myContactsLoading || categoryFilter == null) return;
        boolean all = categoryFilter.getSelectedItemPosition() <= 0;
        String selected = (String) categoryFilter.getSelectedItem();
        java.util.List<User> visible = new java.util.ArrayList<>();
        for (User user : localContacts) {
            if (all || contactCategories(user.id).contains(selected)) visible.add(user);
        }
        myContactsAdapter.setUsers(visible);
        if (visible.isEmpty()) {
            showStatus(myContactsView, getString(all ? R.string.empty_my_contacts : R.string.category_empty),
                    all ? "" : getString(R.string.category_empty_hint), false, false);
        } else {
            myContactsView.findViewById(R.id.status_panel).setVisibility(View.GONE);
        }
    }

    private void updateCategory(String previous, String replacement) {
        Set<String> names = new HashSet<>(categoryNames());
        android.content.SharedPreferences.Editor editor = categories.edit();
        if (previous != null) {
            if (!names.remove(previous)) return;
            // Update every saved membership, including contacts outside the current filter.
            for (Map.Entry<String, ?> entry : categories.getAll().entrySet()) {
                String key = entry.getKey();
                if (key.startsWith("contact_") && previous.equals(entry.getValue())) {
                    if (replacement == null) editor.remove(key);
                    else editor.putString(key, replacement);
                } else if (key.startsWith("memberships_")) {
                    Set<String> saved = categories.getStringSet(key, java.util.Collections.emptySet());
                    if (!saved.contains(previous)) continue;
                    Set<String> updated = new HashSet<>(saved);
                    updated.remove(previous);
                    if (replacement != null) updated.add(replacement);
                    if (updated.isEmpty()) editor.remove(key);
                    else editor.putStringSet(key, updated);
                }
            }
        }
        if (replacement != null) names.add(replacement);
        editor.putStringSet("names", names).apply();
        if (categoryOptions == null) return;

        String selected = previous == null ? (String) categoryFilter.getSelectedItem() : replacement;
        categoryOptions.setNotifyOnChange(false);
        categoryOptions.clear();
        categoryOptions.add(getString(R.string.category_all));
        categoryOptions.addAll(categoryNames());
        categoryOptions.notifyDataSetChanged();
        categoryFilter.setSelection(selected == null ? 0 : Math.max(0, categoryOptions.getPosition(selected)));
        filterMyContacts();
    }

    private void editCategory(String previous, CategoryCreated callback) {
        EditText input = new EditText(this);
        input.setHint(R.string.category_name);
        input.setSingleLine();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        android.widget.FrameLayout field = new android.widget.FrameLayout(this);
        field.setPadding(dp(24), dp(12), dp(24), 0);
        field.addView(input);
        if (previous != null) {
            input.setText(previous);
            input.selectAll();
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(previous == null ? R.string.add_category : R.string.rename_category)
                .setView(field)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.done, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            java.util.List<String> names = categoryNames();
            if (previous != null) names.remove(previous);
            if (name.isEmpty() || name.equalsIgnoreCase(getString(R.string.category_all))
                    || name.equalsIgnoreCase(getString(R.string.category_none))
                    || name.equalsIgnoreCase(getString(R.string.add_category))
                    || java.util.Collections.binarySearch(names, name, String.CASE_INSENSITIVE_ORDER) >= 0) {
                input.setError(getString(R.string.category_duplicate));
                return;
            }
            if (!name.equals(previous)) updateCategory(previous, name);
            dialog.dismiss();
            if (callback != null) callback.onCreated(name);
        }));
        dialog.show();
    }

    private interface CategoryCreated { void onCreated(String name); }

    private Set<String> contactCategories(long id) {
        Set<String> saved = categories.getStringSet("memberships_" + id, null);
        if (saved != null) return saved;
        // Read the previous single-category format until this contact is updated.
        String previous = categories.getString("contact_" + id, null);
        return previous == null ? java.util.Collections.emptySet() : java.util.Collections.singleton(previous);
    }

    private void moveCategory(User user) {
        Set<String> current = contactCategories(user.id);
        if (current.size() <= 1) {
            chooseCategory(user, false, current.isEmpty() ? null : current.iterator().next());
            return;
        }
        java.util.List<String> sources = categoryNames();
        sources.retainAll(current);
        new AlertDialog.Builder(this).setTitle(R.string.category_source)
                .setItems(sources.toArray(new String[0]), (dialog, index) ->
                        chooseCategory(user, false, sources.get(index)))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void chooseCategory(User user, boolean copy, String source) {
        java.util.List<String> names = categoryNames();
        Set<String> current = contactCategories(user.id);
        if (copy) names.removeAll(current);
        int destinationCount = names.size();
        if (source != null) names.add(getString(R.string.category_remove, source));
        names.add(getString(R.string.add_category));

        AlertDialog.Builder picker = new AlertDialog.Builder(this)
                .setNegativeButton(R.string.cancel, null);
        if (copy) {
            picker.setTitle(getString(destinationCount == 0 ? R.string.copy_category_new
                    : R.string.copy_category_hint, user.name));
        } else {
            picker.setTitle(R.string.move_category);
        }
        android.content.DialogInterface.OnClickListener select = (dialog, index) -> {
            dialog.dismiss();
            if (index == names.size() - 1) {
                editCategory(null, name -> assignCategory(user, source, name, copy));
            } else {
                assignCategory(user, source, index < destinationCount ? names.get(index) : null, copy);
            }
        };
        String[] items = names.toArray(new String[0]);
        if (copy) picker.setItems(items, select);
        else picker.setSingleChoiceItems(items, names.indexOf(source), select);
        picker.show();
    }

    private void assignCategory(User user, String source, String destination, boolean copy) {
        Set<String> updated = new HashSet<>(contactCategories(user.id));
        if (source != null) updated.remove(source);
        if (destination != null) updated.add(destination);
        categories.edit().remove("contact_" + user.id)
                .putStringSet("memberships_" + user.id, updated).apply();
        filterMyContacts();
        String message = copy ? getString(R.string.category_copied, user.name, destination)
                : getString(R.string.category_moved, user.name);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void loadMyContacts() {
        if (myContactsLoading) return;
        myContactsLoading = true;
        showStatus(myContactsView, getString(R.string.loading_my_contacts), "", true, false);
        executor.execute(() -> {
            try {
                java.util.List<User> contacts = new SystemContactsClient().load(getContentResolver());
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    myContactsLoading = false;
                    myContactsLoaded = true;
                    localContacts.clear();
                    localContacts.addAll(contacts);
                    filterMyContacts();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    myContactsLoading = false;
                    if (!isFinishing()) showStatus(myContactsView, getString(R.string.contacts_load_error), "", false, true);
                });
            }
        });
    }

    private void observeSystemContacts() {
        if (contactsObserver != null
                || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
        contactsObserverHandler = new Handler(Looper.getMainLooper());
        contactsObserver = new ContentObserver(contactsObserverHandler) {
            @Override public void onChange(boolean selfChange) {
                onSystemContactsChanged();
            }

            @Override public void onChange(boolean selfChange, Uri uri) {
                onSystemContactsChanged();
            }
        };
        getContentResolver().registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI, true, contactsObserver);
        getContentResolver().registerContentObserver(
                ContactsContract.Data.CONTENT_URI, true, contactsObserver);
    }

    private void onSystemContactsChanged() {
        myContactsLoaded = false;
        contactsObserverHandler.removeCallbacks(refreshChangedContacts);
        contactsObserverHandler.postDelayed(refreshChangedContacts, 350);
    }

    @Override protected void onResume() {
        super.onResume();
        if (content.findViewById(R.id.phone_input) == null) ads.start();
        if (content.findViewById(R.id.default_phone_status) != null) updateDefaultPhoneUi(content);
        observeSystemContacts();
        if (!myContactsLoaded && showingMyContacts && myContactsView != null
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contactsObserverHandler.removeCallbacks(refreshChangedContacts);
            contactsObserverHandler.post(refreshChangedContacts);
        }
        if (showingHistory && historyView != null && !historyLoading
                && historyView.getParent() == content
                && checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            loadCallHistory(historyView);
        }
    }

    private void showLocalContactDetail(User user) {
        showLocalContactDetail(user, false);
    }

    private void showLocalContactDetail(User user, boolean fromSearchResults) {
        if (user.id <= 0) {
            Toast.makeText(this, R.string.missing_user_id, Toast.LENGTH_LONG).show();
            return;
        }
        activeDetailUserId = user.id;
        detailFromMyContacts = true;
        detailFromSearchResults = fromSearchResults;
        showingSearchResults = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navMyContacts);
        View view = LayoutInflater.from(this).inflate(R.layout.view_user_detail, content, false);
        view.setTag(user.id);
        ((TextView) view.findViewById(R.id.detail_name)).setText(user.name);
        ((TextView) view.findViewById(R.id.detail_phone)).setText(user.phone);
        ((ImageView) view.findViewById(R.id.detail_source_icon)).setImageResource(R.drawable.ic_source_my_contacts);
        ((TextView) view.findViewById(R.id.detail_source_label)).setText(R.string.my_contacts);
        view.findViewById(R.id.detail_back).setOnClickListener(v -> leaveDetail());
        view.findViewById(R.id.detail_share).setOnClickListener(v -> shareContact(view));
        view.findViewById(R.id.detail_export_vcard).setOnClickListener(v -> exportVCard(view));
        bindEmailAction(view);
        bindSmsAction(view, user.phone);
        view.findViewById(R.id.detail_category_row).setVisibility(View.VISIBLE);
        view.findViewById(R.id.detail_move_category).setOnClickListener(v -> moveCategory(user));
        view.findViewById(R.id.detail_copy_category).setOnClickListener(v -> chooseCategory(user, true, null));
        View delete = view.findViewById(R.id.detail_delete_contact);
        delete.setVisibility(View.VISIBLE);
        delete.setOnClickListener(v -> confirmDeleteLocalContact(user));
        view.findViewById(R.id.detail_edit_contact_row).setVisibility(View.VISIBLE);
        view.findViewById(R.id.detail_edit_contact).setOnClickListener(v -> showEditContactDialog(user));
        view.findViewById(R.id.detail_edit_contact_system).setOnClickListener(v -> editLocalContact(user.id));
        View call = view.findViewById(R.id.detail_call);
        call.setVisibility(user.phone.isEmpty() ? View.GONE : View.VISIBLE);
        call.setOnClickListener(v -> showCall(user, false));
        view.findViewById(R.id.detail_retry).setOnClickListener(v -> loadLocalContactDetails(view, user));
        swap(view);
        loadLocalDetailAvatar(view, user.id);
        loadLocalContactDetails(view, user);
    }

    private void loadLocalDetailAvatar(View view, long contactId) {
        ImageView avatar = view.findViewById(R.id.detail_avatar);
        avatar.setTag(contactId);
        executor.execute(() -> {
            Bitmap bitmap = new SystemContactsClient().loadPhoto(getContentResolver(), contactId);
            runOnUiThread(() -> showDetailAvatar(view, contactId, bitmap, true));
        });
    }

    private void loadLocalContactDetails(View view, User user) {
        showDetailStatus(view, getString(R.string.loading_user_detail), true, false, false);
        executor.execute(() -> {
            java.util.LinkedHashMap<String, String> fields =
                    new SystemContactsClient().loadDetails(getContentResolver(), user.id);
            runOnUiThread(() -> {
                if (isFinishing() || !detailFromMyContacts || activeDetailUserId != user.id
                        || view.getParent() != content) return;
                LinearLayout detailFields = view.findViewById(R.id.detail_fields);
                detailFields.removeAllViews();
                for (Map.Entry<String, String> entry : fields.entrySet()) {
                    addDetailField(detailFields, entry.getKey(), entry.getValue());
                }
                updateEmailAction(view);
                view.findViewById(R.id.detail_share).setEnabled(true);
                view.findViewById(R.id.detail_export_vcard).setEnabled(true);
                showDetailStatus(view, "", false, false, false);
            });
        });
    }

    private void confirmDeleteLocalContact(User user) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_contact_title)
                .setMessage(getString(R.string.delete_contact_message, user.name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_contact, (dialog, which) -> requestDeleteLocalContact(user.id))
                .show();
    }

    private void requestDeleteLocalContact(long contactId) {
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingDeleteContactId = contactId;
            requestPermissions(new String[]{Manifest.permission.WRITE_CONTACTS}, REQUEST_WRITE_CONTACTS_PERMISSION);
            return;
        }
        deleteLocalContact(contactId);
    }

    private void deleteLocalContact(long contactId) {
        executor.execute(() -> {
            int deleted = 0;
            try {
                deleted = getContentResolver().delete(
                        ContactsContract.RawContacts.CONTENT_URI,
                        ContactsContract.RawContacts.CONTACT_ID + "=?",
                        new String[]{String.valueOf(contactId)});
            } catch (Exception ignored) {
                // The provider may reject deletion for a read-only or managed account.
            }
            int deletedRows = deleted;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (deletedRows > 0) {
                    categories.edit().remove("contact_" + contactId).remove("memberships_" + contactId).apply();
                    myContactsLoaded = false;
                    Toast.makeText(this, R.string.contact_deleted, Toast.LENGTH_SHORT).show();
                    showMyContacts();
                } else {
                    Toast.makeText(this, R.string.contact_delete_failed, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void setupDirectory() {
        directoryView = LayoutInflater.from(this).inflate(R.layout.view_directory, content, false);
        userAdapter = new UserAdapter(this, avatarLoader, this::showUserDetail, user -> showCall(user, true));
        View sortBar = directoryView.findViewById(R.id.directory_sort_bar);
        sortBar.setVisibility(View.VISIBLE);
        Spinner sort = directoryView.findViewById(R.id.directory_sort);
        ArrayAdapter<CharSequence> sortOptions = ArrayAdapter.createFromResource(this,
                R.array.directory_sort_options, android.R.layout.simple_spinner_item);
        sortOptions.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sort.setAdapter(sortOptions);
        sort.setSelection(directorySortMode, false);
        sort.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                  int position, long id) {
                directorySortMode = position;
                userAdapter.setSortMode(position);
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        directoryCountrySpinner = directoryView.findViewById(R.id.directory_country);
        directoryCountryOptions = new CountryAdapter(this, appIconLoader);
        directoryCountryOptions.add(new DirectoryClient.Country(0, getString(R.string.all_countries), ""));
        directoryCountrySpinner.setAdapter(directoryCountryOptions);
        directoryCountrySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view,
                                                  int position, long id) {
                DirectoryClient.Country country = directoryCountryOptions.getItem(position);
                if (country == null || country.id == directoryCountryId) return;
                if (country.id < 0) {
                    directoryCountrySpinner.setSelection(0);
                    directoryCountryOptions.remove(country);
                    loadCountries();
                    return;
                }
                directoryCountryId = country.id;
                loadDirectory(true);
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        ListView list = directoryView.findViewById(R.id.user_list);
        ProgressBar footerProgress = new ProgressBar(this);
        footerProgress.setPadding(0, dp(12), 0, dp(12));
        directoryLoadingFooter = footerProgress;
        list.addFooterView(directoryLoadingFooter, null, false);
        directoryLoadingFooter.setVisibility(View.GONE);
        list.setAdapter(userAdapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (directoryLoaded && directoryHasMore && !directoryLoading && totalItemCount > 0
                        && firstVisibleItem + visibleItemCount >= totalItemCount - 5) {
                    loadDirectory(false);
                }
            }
        });
        directoryView.findViewById(R.id.retry).setOnClickListener(v -> loadDirectory(true));
    }

    private void loadDirectory(boolean reset) {
        if (directoryLoading && !reset) return;
        if (!reset && !directoryHasMore) return;
        int request = ++directoryRequest;
        long countryId = directoryCountryId;
        if (reset) {
            directoryPage = 0;
            directoryHasMore = true;
            directoryLoaded = false;
            userAdapter.setUsers(java.util.Collections.emptyList());
            directoryLoadingFooter.setVisibility(View.GONE);
            showStatus(directoryView, getString(R.string.loading_directory), "", true, false);
        } else {
            directoryLoadingFooter.setVisibility(View.VISIBLE);
        }
        directoryLoading = true;
        int nextPage = directoryPage + 1;
        executor.execute(() -> {
            try {
                DirectoryClient.Result result = new DirectoryClient().load(nextPage, DIRECTORY_PAGE_SIZE, countryId);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != directoryRequest) return;
                    directoryLoading = false;
                    directoryLoadingFooter.setVisibility(View.GONE);
                    if (result.authenticationRequired) {
                        showStatus(directoryView, getString(R.string.auth_required_title), getString(R.string.auth_required_message), false, true);
                    } else if (result.users.isEmpty() && nextPage == 1) {
                        showStatus(directoryView, getString(R.string.empty_directory), "", false, true);
                    } else {
                        directoryLoaded = true;
                        directoryPage = result.page;
                        directoryHasMore = result.hasMore;
                        if (nextPage == 1) userAdapter.setUsers(result.users);
                        else userAdapter.appendUsers(result.users);
                        directoryView.findViewById(R.id.status_panel).setVisibility(View.GONE);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != directoryRequest) return;
                    directoryLoading = false;
                    directoryLoadingFooter.setVisibility(View.GONE);
                    if (nextPage == 1) {
                        showStatus(directoryView, getString(R.string.network_error), "", false, true);
                    } else {
                        Toast.makeText(this, R.string.network_error, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void loadCountries() {
        directoryCountrySpinner.setEnabled(false);
        executor.execute(() -> {
            try {
                java.util.List<DirectoryClient.Country> countries = new DirectoryClient().loadCountries();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    directoryCountryOptions.addAll(countries);
                    directoryCountrySpinner.setEnabled(true);
                });
            } catch (java.io.IOException error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    directoryCountryOptions.add(new DirectoryClient.Country(-1, getString(R.string.retry_countries), ""));
                    directoryCountrySpinner.setEnabled(true);
                });
            }
        });
    }

    private void showStatus(View root, String title, String message, boolean loading, boolean retry) {
        View panel = root.findViewById(R.id.status_panel);
        panel.setVisibility(View.VISIBLE);
        ((TextView) root.findViewById(R.id.status_title)).setText(title);
        TextView detail = root.findViewById(R.id.status_message);
        detail.setText(message);
        detail.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        ((ProgressBar) root.findViewById(R.id.progress)).setVisibility(loading ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.retry).setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void showCall(String initialNumber) {
        showCall(initialNumber, null, false);
    }

    private void showCall(User contact, boolean directoryContact) {
        showCall(contact.phone, contact, directoryContact);
    }

    private void showCall(String initialNumber, User contact, boolean directoryContact) {
        showingSearchResults = false;
        detailFromSearchResults = false;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navCall);
        View view = LayoutInflater.from(this).inflate(R.layout.view_call, content, false);
        EditText phone = view.findViewById(R.id.phone_input);
        bindCallContactPanel(view, contact, directoryContact, phone);
        phone.setShowSoftInputOnFocus(false);
        float defaultSize = phone.getTextSize();
        phone.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) fitDialNumber(phone, defaultSize);
        });
        String number = initialNumber != null ? initialNumber : pendingDialNumber;
        pendingDialNumber = null;
        if (number != null) {
            phone.setText(number);
            phone.setSelection(phone.length());
        }
        phone.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                fitDialNumber(phone, defaultSize);
                if (suppressCallNumberLookup) {
                    suppressCallNumberLookup = false;
                    return;
                }
                scheduleCallContactLookup(view, phone, s.toString());
            }
        });

        bindDigit(view, R.id.key_1, phone, "1");
        bindDigit(view, R.id.key_2, phone, "2");
        bindDigit(view, R.id.key_3, phone, "3");
        bindDigit(view, R.id.key_4, phone, "4");
        bindDigit(view, R.id.key_5, phone, "5");
        bindDigit(view, R.id.key_6, phone, "6");
        bindDigit(view, R.id.key_7, phone, "7");
        bindDigit(view, R.id.key_8, phone, "8");
        bindDigit(view, R.id.key_9, phone, "9");
        styleDialKeyLabel(view, R.id.key_2, "2", "ABC");
        styleDialKeyLabel(view, R.id.key_3, "3", "DEF");
        styleDialKeyLabel(view, R.id.key_4, "4", "GHI");
        styleDialKeyLabel(view, R.id.key_5, "5", "JKL");
        styleDialKeyLabel(view, R.id.key_6, "6", "MNO");
        styleDialKeyLabel(view, R.id.key_7, "7", "PQRS");
        styleDialKeyLabel(view, R.id.key_8, "8", "TUV");
        styleDialKeyLabel(view, R.id.key_9, "9", "WXYZ");
        bindDigit(view, R.id.key_star, phone, "*");
        bindDigit(view, R.id.key_0, phone, "0");
        bindDigit(view, R.id.key_hash, phone, "#");
        view.findViewById(R.id.key_0).setOnLongClickListener(v -> {
            insertAtCursor(phone, "+");
            return true;
        });
        view.findViewById(R.id.delete_digit).setOnClickListener(v -> deleteAtCursor(phone));
        view.findViewById(R.id.delete_digit).setOnLongClickListener(v -> {
            phone.setText("");
            return true;
        });
        view.findViewById(R.id.call_add_contact).setOnClickListener(v -> addContact(phone.getText().toString()));
        view.findViewById(R.id.place_call).setOnClickListener(v -> placeCall(phone.getText().toString()));
        view.findViewById(R.id.send_sms).setOnClickListener(v -> openSmsComposer(phone.getText().toString()));
        view.findViewById(R.id.make_default_phone).setOnClickListener(v -> requestDefaultDialerRole());
        updateDefaultPhoneUi(view);
        swap(view);
    }

    private void bindCallContactPanel(View view, User contact, boolean directoryContact, EditText phone) {
        bindCallContactPanel(view, contact, directoryContact, phone, null);
    }

    private void bindCallContactPanel(View view, User contact, boolean directoryContact, EditText phone,
                                      String matchedDigits) {
        View panel = view.findViewById(R.id.call_contact_panel);
        panel.setTag(contact);
        panel.setTag(R.id.call_contact_source_label, directoryContact);
        if (contact == null) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.setVisibility(View.VISIBLE);
        ((TextView) view.findViewById(R.id.call_contact_name)).setText(contact.name);
        ((TextView) view.findViewById(R.id.call_contact_phone)).setText(
                !directoryContact && matchedDigits != null
                        ? highlightedPhone(contact.phone, matchedDigits) : contact.phone);
        ((ImageView) view.findViewById(R.id.call_contact_source_icon)).setImageResource(directoryContact
                ? R.drawable.ic_source_phone_directory : R.drawable.ic_source_my_contacts);
        ((TextView) view.findViewById(R.id.call_contact_source_label)).setText(directoryContact
                ? R.string.phone_directory : R.string.my_contacts);
        TextView initials = view.findViewById(R.id.call_contact_initials);
        ImageView avatar = view.findViewById(R.id.call_contact_avatar);
        initials.setText(contactInitials(contact.name));
        initials.setVisibility(View.VISIBLE);
        avatar.setImageDrawable(null);
        avatar.setVisibility(View.GONE);
        avatar.setTag(contact.id);
        panel.setOnClickListener(v -> {
            if (contact.phone.equals(phone.getText().toString())) {
                phone.setSelection(phone.length());
                return;
            }
            callLookupGeneration++;
            if (pendingCallLookup != null) callLookupHandler.removeCallbacks(pendingCallLookup);
            if (callLookupTask != null) callLookupTask.cancel(true);
            setCallLookupLoading(view, false);
            suppressCallNumberLookup = true;
            phone.setText(contact.phone);
            phone.setSelection(phone.length());
        });
        view.findViewById(R.id.clear_call_contact).setOnClickListener(v -> {
            avatar.setTag(null);
            avatar.setImageDrawable(null);
            panel.setVisibility(View.GONE);
            phone.setText("");
            phone.clearFocus();
        });

        if (directoryContact) {
            avatarLoader.load(contact.id,
                    bitmap -> showCallContactAvatar(avatar, initials, contact.id, bitmap));
            return;
        }
        executor.execute(() -> {
            Bitmap bitmap = new SystemContactsClient().loadPhoto(getContentResolver(), contact.id);
            runOnUiThread(() -> showCallContactAvatar(avatar, initials, contact.id, bitmap));
        });
    }

    private void scheduleCallContactLookup(View view, EditText phone, String rawNumber) {
        int generation = ++callLookupGeneration;
        if (pendingCallLookup != null) callLookupHandler.removeCallbacks(pendingCallLookup);
        if (callLookupTask != null) callLookupTask.cancel(true);
        setCallLookupLoading(view, false);
        ImageView avatar = view.findViewById(R.id.call_contact_avatar);
        avatar.setTag(null);
        avatar.setImageDrawable(null);
        view.findViewById(R.id.call_contact_panel).setVisibility(View.GONE);

        String digits = SystemContactsClient.phoneDigits(rawNumber);
        if (digits.isEmpty()) return;
        pendingCallLookup = () -> {
            if (generation != callLookupGeneration || view.getParent() != content) return;
            callLookupTask = executor.submit(() -> {
                User match = null;
                boolean fromDirectory = false;
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                        == PackageManager.PERMISSION_GRANTED) {
                    match = new SystemContactsClient().findSimilarByPhone(getContentResolver(), digits);
                }
                if (match == null && digits.length() > 3 && !Thread.currentThread().isInterrupted()) {
                    runOnUiThread(() -> {
                        if (generation == callLookupGeneration && view.getParent() == content) {
                            setCallLookupLoading(view, true);
                        }
                    });
                    try {
                        match = new DirectoryClient().findSimilarByPhone(digits);
                        fromDirectory = match != null;
                    } catch (Exception ignored) {
                        // A failed directory lookup leaves the contact panel hidden.
                    }
                }
                if (Thread.currentThread().isInterrupted()) return;
                User result = match;
                boolean directoryResult = fromDirectory;
                runOnUiThread(() -> {
                    if (generation != callLookupGeneration || view.getParent() != content
                            || !digits.equals(SystemContactsClient.phoneDigits(phone.getText().toString()))) return;
                    setCallLookupLoading(view, false);
                    if (result != null) {
                        bindCallContactPanel(view, result, directoryResult, phone,
                                directoryResult ? null : digits);
                    }
                });
            });
        };
        callLookupHandler.postDelayed(pendingCallLookup, 3000);
    }

    private void fitDialNumber(EditText phone, float defaultSize) {
        int width = phone.getWidth() - phone.getCompoundPaddingLeft() - phone.getCompoundPaddingRight() - dp(4);
        if (width <= 0) return;
        CharSequence text = phone.length() == 0 ? phone.getHint() : phone.getText();
        float measured = phone.getPaint().measureText(text, 0, text.length());
        if (measured <= 0) return;
        float size = Math.min(defaultSize, phone.getTextSize() * width / measured);
        phone.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Math.max(defaultSize * 0.58f, size));
    }

    private void setCallLookupLoading(View view, boolean loading) {
        ImageView indicator = view.findViewById(R.id.phone_lookup_loading);
        if (loading) {
            indicator.setVisibility(View.VISIBLE);
            indicator.startAnimation(android.view.animation.AnimationUtils.loadAnimation(
                    this, R.anim.spin_phone_lookup));
        } else {
            indicator.clearAnimation();
            indicator.setVisibility(View.GONE);
        }
    }

    private CharSequence highlightedPhone(String phone, String matchedDigits) {
        StringBuilder digits = new StringBuilder();
        java.util.ArrayList<Integer> positions = new java.util.ArrayList<>();
        for (int i = 0; i < phone.length(); i++) {
            if (Character.isDigit(phone.charAt(i))) {
                digits.append(phone.charAt(i));
                positions.add(i);
            }
        }
        int normalizedStart = digits.indexOf("00") == 0 ? 2 : 0;
        int matchAt = digits.substring(normalizedStart).indexOf(matchedDigits);
        if (matchAt < 0) return phone;
        int first = normalizedStart + matchAt;
        int last = first + matchedDigits.length() - 1;
        if (first >= positions.size() || last >= positions.size()) return phone;
        SpannableString highlighted = new SpannableString(phone);
        highlighted.setSpan(new ForegroundColorSpan(getColor(R.color.contact_match)),
                positions.get(first), positions.get(last) + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return highlighted;
    }

    private void showCallContactAvatar(ImageView avatar, TextView initials, long contactId, Bitmap bitmap) {
        Object tag = avatar.getTag();
        if (bitmap == null || !(tag instanceof Long) || ((Long) tag) != contactId || isFinishing()) return;
        avatar.setImageBitmap(bitmap);
        avatar.setVisibility(View.VISIBLE);
        initials.setVisibility(View.GONE);
    }

    private static String contactInitials(String name) {
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return "?";
        String value = firstCodePoint(parts[0]);
        if (parts.length > 1) value += firstCodePoint(parts[parts.length - 1]);
        return value.toUpperCase(Locale.ROOT);
    }

    private static String firstCodePoint(String value) {
        return value.substring(0, value.offsetByCodePoints(0, 1));
    }

    private void bindDigit(View view, int id, EditText phone, String digit) {
        view.findViewById(id).setOnClickListener(v -> insertAtCursor(phone, digit));
    }

    private void styleDialKeyLabel(View view, int id, String digit, String letters) {
        Button button = view.findViewById(id);
        SpannableString label = new SpannableString(digit + "\n" + letters);
        int lettersStart = digit.length() + 1;
        label.setSpan(new RelativeSizeSpan(0.4f), lettersStart, label.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new StyleSpan(Typeface.NORMAL), lettersStart, label.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(getColor(R.color.text_secondary)),
                lettersStart, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(label);
    }

    private void insertAtCursor(EditText phone, String value) {
        int start = Math.max(0, phone.getSelectionStart());
        int end = Math.max(0, phone.getSelectionEnd());
        phone.getText().replace(Math.min(start, end), Math.max(start, end), value);
    }

    private void deleteAtCursor(EditText phone) {
        int start = Math.max(0, phone.getSelectionStart());
        int end = Math.max(0, phone.getSelectionEnd());
        if (start != end) phone.getText().delete(Math.min(start, end), Math.max(start, end));
        else if (start > 0) phone.getText().delete(start - 1, start);
    }

    private void placeCall(String rawNumber) {
        String number = rawNumber.trim();
        if (number.isEmpty()) {
            Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!isDefaultDialer()) {
            openSystemDialer(number);
            return;
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            pendingCallNumber = number;
            requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQUEST_CALL_PERMISSION);
            return;
        }
        TelecomManager telecomManager = getSystemService(TelecomManager.class);
        if (telecomManager == null) {
            Toast.makeText(this, R.string.no_phone_app, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Toast.makeText(this, R.string.starting_call, Toast.LENGTH_SHORT).show();
            telecomManager.placeCall(phoneUri(number), Bundle.EMPTY);
        } catch (SecurityException error) {
            Toast.makeText(this, R.string.call_permission_denied, Toast.LENGTH_LONG).show();
        }
    }

    private void openSystemDialer(String rawNumber) {
        if (rawNumber == null || rawNumber.trim().isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_DIAL, phoneUri(rawNumber.trim()));
        TelecomManager telecomManager = getSystemService(TelecomManager.class);
        if (telecomManager != null) {
            String defaultPackage = telecomManager.getDefaultDialerPackage();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && (defaultPackage == null || defaultPackage.equals(getPackageName()))) {
                defaultPackage = telecomManager.getSystemDialerPackage();
            }
            if (defaultPackage != null && !defaultPackage.equals(getPackageName())) {
                intent.setPackage(defaultPackage);
            }
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            intent.setPackage(null);
            if (intent.resolveActivity(getPackageManager()) == null
                    || getPackageName().equals(intent.resolveActivity(getPackageManager()).getPackageName())) {
                Toast.makeText(this, R.string.no_external_phone_app, Toast.LENGTH_LONG).show();
                return;
            }
            startActivity(intent);
        }
    }

    private Uri phoneUri(String number) {
        return Uri.fromParts("tel", number, null);
    }

    private String numberFromIntent(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        return data != null && "tel".equals(data.getScheme()) ? data.getSchemeSpecificPart() : null;
    }

    private boolean isDefaultDialer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            return roleManager != null && roleManager.isRoleHeld(RoleManager.ROLE_DIALER);
        }
        TelecomManager telecomManager = getSystemService(TelecomManager.class);
        return telecomManager != null && getPackageName().equals(telecomManager.getDefaultDialerPackage());
    }

    private void requestDefaultDialerRole() {
        Intent request;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                Toast.makeText(this, R.string.default_phone_unavailable, Toast.LENGTH_SHORT).show();
                return;
            }
            request = roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER);
        } else {
            request = new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, getPackageName());
        }
        startActivityForResult(request, REQUEST_DEFAULT_DIALER);
    }

    private void updateDefaultPhoneUi(View view) {
        boolean active = isDefaultDialer();
        ((TextView) view.findViewById(R.id.default_phone_status)).setText(
                active ? R.string.default_phone_active : R.string.default_phone_inactive);
        View menuItem = view.findViewById(R.id.menu_default_phone);
        if (menuItem != null) {
            menuItem.setEnabled(!active);
            menuItem.setContentDescription(getString(active ? R.string.default_phone_active : R.string.make_default_phone));
            view.findViewById(R.id.menu_default_phone_arrow).setVisibility(active ? View.GONE : View.VISIBLE);
            return;
        }
        View button = view.findViewById(R.id.make_default_phone);
        button.setEnabled(!active);
        button.setVisibility(active ? View.GONE : View.VISIBLE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EDIT_CONTACT) {
            long contactId = pendingEditContactId;
            pendingEditContactId = -1;
            myContactsLoaded = false;
            if (contactId > 0 && checkSelfPermission(Manifest.permission.READ_CONTACTS)
                    == PackageManager.PERMISSION_GRANTED) {
                executor.execute(() -> {
                    User updated = new SystemContactsClient().loadSummary(getContentResolver(), contactId);
                    runOnUiThread(() -> {
                        if (updated == null) showMyContacts();
                        else showLocalContactDetail(updated);
                    });
                });
            } else {
                showMyContacts();
            }
            return;
        }
        if (requestCode == REQUEST_IMPORT_VCARD) {
            Uri source = resultCode == RESULT_OK && data != null ? data.getData() : null;
            if (source != null) openVCardViewer(source);
            return;
        }
        if (requestCode == REQUEST_EXPORT_CONTACTS_FOLDER) {
            Uri folder = resultCode == RESULT_OK && data != null ? data.getData() : null;
            if (folder != null) exportAllContacts(folder);
            return;
        }
        if (requestCode == REQUEST_EXPORT_VCARD) {
            String card = pendingVCard;
            pendingVCard = null;
            Uri destination = resultCode == RESULT_OK && data != null ? data.getData() : null;
            if (destination != null && card != null) writeVCard(destination, card);
            return;
        }
        if (requestCode == REQUEST_DEFAULT_DIALER) {
            if (isDefaultDialer()
                    && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS_PERMISSION);
            }
        }
    }

    private void loadContactCountries(View form) {
        Spinner spinner = form.findViewById(R.id.add_contact_country);
        Button retry = form.findViewById(R.id.add_country_retry);
        retry.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        spinner.setEnabled(false);
        CountryAdapter options = new CountryAdapter(this, appIconLoader);
        options.add(new DirectoryClient.Country(0, getString(R.string.loading_countries), ""));
        spinner.setAdapter(options);
        if (directoryCountryOptions != null && directoryCountryOptions.getCount() > 1
                && directoryCountryOptions.getItem(1).id > 0) {
            for (int i = 1; i < directoryCountryOptions.getCount(); i++) {
                options.add(directoryCountryOptions.getItem(i));
            }
            selectSystemCountry(spinner, options);
            return;
        }
        executor.execute(() -> {
            try {
                java.util.List<DirectoryClient.Country> countries = new DirectoryClient().loadCountries();
                runOnUiThread(() -> {
                    if (!form.isAttachedToWindow()) return;
                    options.addAll(countries);
                    selectSystemCountry(spinner, options);
                });
            } catch (java.io.IOException e) {
                runOnUiThread(() -> {
                    if (!form.isAttachedToWindow()) return;
                    spinner.setVisibility(View.GONE);
                    retry.setVisibility(View.VISIBLE);
                    retry.setOnClickListener(v -> loadContactCountries(form));
                });
            }
        });
    }

    private void selectSystemCountry(Spinner spinner, CountryAdapter options) {
        android.content.res.Configuration config = android.content.res.Resources.getSystem().getConfiguration();
        Locale locale = android.os.Build.VERSION.SDK_INT >= 24 ? config.getLocales().get(0) : config.locale;
        options.remove(options.getItem(0));
        options.insert(new DirectoryClient.Country(0, getString(R.string.select_country), ""), 0);
        int selected = 0;
        for (int i = 1; i < options.getCount(); i++) {
            DirectoryClient.Country country = options.getItem(i);
            if (locale.getCountry().isEmpty() || !locale.getCountry().equalsIgnoreCase(country.region)) continue;
            if (selected == 0) selected = i;
            if (locale.getLanguage().equalsIgnoreCase(country.language)) {
                selected = i;
                break;
            }
        }
        spinner.setSelection(selected);
        spinner.setEnabled(true);
    }

    private void addContact(String phoneNumber) {
        View form = LayoutInflater.from(this).inflate(R.layout.dialog_add_contact, null, false);
        EditText phone = form.findViewById(R.id.add_contact_phone);
        phone.setText(phoneNumber);
        Button myContactsTab = form.findViewById(R.id.add_tab_my_contacts);
        Button directoryTab = form.findViewById(R.id.add_tab_phone_directory);
        TextView destinationHint = form.findViewById(R.id.add_contact_destination_hint);
        boolean[] saveToDirectory = {false};
        View.OnClickListener selectTab = selected -> {
            saveToDirectory[0] = selected == directoryTab;
            styleAddContactTab(myContactsTab, !saveToDirectory[0]);
            styleAddContactTab(directoryTab, saveToDirectory[0]);
            form.findViewById(R.id.add_contact_email).setVisibility(saveToDirectory[0] ? View.VISIBLE : View.GONE);
            form.findViewById(R.id.add_country_field).setVisibility(saveToDirectory[0] ? View.VISIBLE : View.GONE);
            Spinner country = form.findViewById(R.id.add_contact_country);
            if (saveToDirectory[0] && country.getAdapter() == null) loadContactCountries(form);
            destinationHint.setText(saveToDirectory[0]
                    ? R.string.add_to_phone_directory_hint : R.string.add_to_my_contacts_hint);
            form.findViewById(R.id.add_contact_error).setVisibility(View.GONE);
        };
        myContactsTab.setOnClickListener(selectTab);
        directoryTab.setOnClickListener(selectTab);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.done, null)
                .create();
        addContactDialog = dialog;
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> submitAddContact(form, dialog, saveToDirectory[0])));
        dialog.setOnDismissListener(ignored -> {
            if (addContactDialog == dialog) addContactDialog = null;
        });
        dialog.show();
        form.findViewById(R.id.add_contact_name).requestFocus();
    }

    private void editLocalContact(long contactId) {
        Uri contactUri = android.content.ContentUris.withAppendedId(
                ContactsContract.Contacts.CONTENT_URI, contactId);
        Intent editor = new Intent(Intent.ACTION_EDIT);
        editor.setDataAndType(contactUri, ContactsContract.Contacts.CONTENT_ITEM_TYPE);
        editor.putExtra("finishActivityOnSaveCompleted", true);
        pendingEditContactId = contactId;
        try {
            startActivityForResult(editor, REQUEST_EDIT_CONTACT);
        } catch (ActivityNotFoundException error) {
            pendingEditContactId = -1;
            Toast.makeText(this, R.string.contact_editor_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void showEditContactDialog(User user) {
        executor.execute(() -> {
            SystemContactsClient.EditableContact contact = new SystemContactsClient()
                    .loadEditableContact(getContentResolver(), user.id, user.name, user.phone);
            runOnUiThread(() -> {
                if (isFinishing() || activeDetailUserId != user.id || !detailFromMyContacts) return;
                View form = LayoutInflater.from(this).inflate(R.layout.dialog_edit_contact, null, false);
                ((EditText) form.findViewById(R.id.edit_contact_name)).setText(contact.name);
                ((EditText) form.findViewById(R.id.edit_contact_phone)).setText(contact.phone);
                ((EditText) form.findViewById(R.id.edit_contact_email)).setText(contact.email);
                ((EditText) form.findViewById(R.id.edit_contact_address)).setText(contact.address);
                ((EditText) form.findViewById(R.id.edit_contact_organization)).setText(contact.organization);
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setView(form)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.done, null)
                        .create();
                editContactDialog = dialog;
                dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(v -> submitInternalContactEdit(form, dialog, contact.id)));
                dialog.setOnDismissListener(ignored -> {
                    if (editContactDialog == dialog) editContactDialog = null;
                });
                dialog.show();
            });
        });
    }

    private void submitInternalContactEdit(View form, AlertDialog dialog, long contactId) {
        String name = ((EditText) form.findViewById(R.id.edit_contact_name)).getText().toString().trim();
        String phone = ((EditText) form.findViewById(R.id.edit_contact_phone)).getText().toString().trim();
        String email = ((EditText) form.findViewById(R.id.edit_contact_email)).getText().toString().trim();
        String address = ((EditText) form.findViewById(R.id.edit_contact_address)).getText().toString().trim();
        String organization = ((EditText) form.findViewById(R.id.edit_contact_organization)).getText().toString().trim();
        TextView error = form.findViewById(R.id.edit_contact_error);
        if (name.isEmpty()) {
            error.setText(R.string.contact_name_required);
            error.setVisibility(View.VISIBLE);
            return;
        }
        int phoneLength = SystemContactsClient.phoneDigits(phone).length();
        if (phoneLength < 4 || phoneLength > 15) {
            error.setText(R.string.contact_phone_invalid);
            error.setVisibility(View.VISIBLE);
            return;
        }
        SystemContactsClient.EditableContact edited = new SystemContactsClient.EditableContact(
                contactId, name, phone, email, address, organization);
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingInternalEditContact = edited;
            requestPermissions(new String[]{Manifest.permission.WRITE_CONTACTS},
                    REQUEST_EDIT_CONTACT_PERMISSION);
            return;
        }
        saveInternalContactEdit(form, dialog, edited);
    }

    private void saveInternalContactEdit(View form, AlertDialog dialog,
                                         SystemContactsClient.EditableContact contact) {
        setInternalContactEditSaving(form, dialog, true);
        executor.execute(() -> {
            try {
                new SystemContactsClient().updateContact(getContentResolver(), contact);
                runOnUiThread(() -> {
                    if (isFinishing() || editContactDialog != dialog || !dialog.isShowing()) return;
                    dialog.dismiss();
                    myContactsLoaded = false;
                    Toast.makeText(this, R.string.contact_updated, Toast.LENGTH_SHORT).show();
                    showLocalContactDetail(new User(contact.id, contact.name, contact.phone, ""));
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (isFinishing() || editContactDialog != dialog || !dialog.isShowing()) return;
                    setInternalContactEditSaving(form, dialog, false);
                    TextView error = form.findViewById(R.id.edit_contact_error);
                    error.setText(R.string.contact_update_failed);
                    error.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void setInternalContactEditSaving(View form, AlertDialog dialog, boolean saving) {
        dialog.setCancelable(!saving);
        dialog.setCanceledOnTouchOutside(!saving);
        form.findViewById(R.id.edit_contact_progress).setVisibility(saving ? View.VISIBLE : View.GONE);
        form.findViewById(R.id.edit_contact_name).setEnabled(!saving);
        form.findViewById(R.id.edit_contact_phone).setEnabled(!saving);
        form.findViewById(R.id.edit_contact_email).setEnabled(!saving);
        form.findViewById(R.id.edit_contact_address).setEnabled(!saving);
        form.findViewById(R.id.edit_contact_organization).setEnabled(!saving);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!saving);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!saving);
    }

    private void styleAddContactTab(Button tab, boolean active) {
        tab.setBackgroundResource(active
                ? R.drawable.bg_add_contact_tab_active : R.drawable.bg_add_contact_tab_inactive);
        tab.setTextColor(getColor(active ? android.R.color.white : R.color.navy));
    }

    private void submitAddContact(View form, AlertDialog dialog, boolean saveToDirectory) {
        String name = ((EditText) form.findViewById(R.id.add_contact_name)).getText().toString().trim();
        String phone = ((EditText) form.findViewById(R.id.add_contact_phone)).getText().toString().trim();
        TextView error = form.findViewById(R.id.add_contact_error);
        if (name.isEmpty()) {
            error.setText(R.string.contact_name_required);
            error.setVisibility(View.VISIBLE);
            return;
        }
        int phoneLength = SystemContactsClient.phoneDigits(phone).length();
        if (phoneLength < 4 || phoneLength > 15) {
            error.setText(R.string.contact_phone_invalid);
            error.setVisibility(View.VISIBLE);
            return;
        }
        error.setVisibility(View.GONE);

        if (saveToDirectory) {
            String email = ((EditText) form.findViewById(R.id.add_contact_email)).getText().toString().trim();
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                error.setText(R.string.contact_email_invalid);
                error.setVisibility(View.VISIBLE);
                return;
            }
            Spinner spinner = form.findViewById(R.id.add_contact_country);
            DirectoryClient.Country country = (DirectoryClient.Country) spinner.getSelectedItem();
            if (!spinner.isEnabled() || country == null || country.id <= 0) {
                error.setText(spinner.isEnabled() ? R.string.select_country
                        : spinner.getVisibility() == View.GONE ? R.string.retry_countries : R.string.loading_countries);
                error.setVisibility(View.VISIBLE);
                return;
            }
            setAddContactSaving(form, dialog, true);
            executor.execute(() -> {
                try {
                    DirectoryClient.Submission result = new DirectoryClient().addDraftContact(name, phone, email, country.id);
                    runOnUiThread(() -> {
                        switch (result) {
                            case PENDING: finishAddContact(dialog, true); break;
                            case DUPLICATE_EMAIL: showAddContactError(form, dialog, R.string.contact_email_duplicate); break;
                            case DUPLICATE_PHONE: showAddContactError(form, dialog, R.string.contact_phone_duplicate); break;
                            case DUPLICATE_BOTH: showAddContactError(form, dialog, R.string.contact_both_duplicate); break;
                            case INVALID_COUNTRY:
                                showAddContactError(form, dialog, R.string.select_country);
                                break;
                            case INVALID_EMAIL: showAddContactError(form, dialog, R.string.contact_email_invalid); break;
                            case INVALID_PHONE: showAddContactError(form, dialog, R.string.contact_phone_invalid); break;
                        }
                    });
                } catch (Exception ignored) {
                    runOnUiThread(() -> showAddContactError(form, dialog, R.string.contact_save_failed));
                }
            });
            return;
        }

        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingAddContactName = name;
            pendingAddContactPhone = phone;
            requestPermissions(new String[]{Manifest.permission.WRITE_CONTACTS},
                    REQUEST_ADD_CONTACT_PERMISSION);
            return;
        }
        saveDeviceContact(form, dialog, name, phone);
    }

    private void saveDeviceContact(View form, AlertDialog dialog, String name, String phone) {
        setAddContactSaving(form, dialog, true);
        executor.execute(() -> {
            try {
                java.util.ArrayList<android.content.ContentProviderOperation> operations =
                        new java.util.ArrayList<>();
                operations.add(android.content.ContentProviderOperation.newInsert(
                                ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build());
                operations.add(android.content.ContentProviderOperation.newInsert(
                                ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                        .build());
                operations.add(android.content.ContentProviderOperation.newInsert(
                                ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE,
                                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                        .build());
                getContentResolver().applyBatch(ContactsContract.AUTHORITY, operations);
                runOnUiThread(() -> finishAddContact(dialog, false));
            } catch (Exception ignored) {
                runOnUiThread(() -> showAddContactError(form, dialog, R.string.contact_save_failed));
            }
        });
    }

    private void setAddContactSaving(View form, AlertDialog dialog, boolean saving) {
        dialog.setCancelable(!saving);
        dialog.setCanceledOnTouchOutside(!saving);
        form.findViewById(R.id.add_contact_progress).setVisibility(saving ? View.VISIBLE : View.GONE);
        form.findViewById(R.id.add_tab_my_contacts).setEnabled(!saving);
        form.findViewById(R.id.add_tab_phone_directory).setEnabled(!saving);
        form.findViewById(R.id.add_contact_name).setEnabled(!saving);
        form.findViewById(R.id.add_contact_phone).setEnabled(!saving);
        form.findViewById(R.id.add_contact_email).setEnabled(!saving);
        if (form.findViewById(R.id.add_country_field).getVisibility() == View.VISIBLE) {
            form.findViewById(R.id.add_contact_country).setEnabled(!saving);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!saving);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!saving);
    }

    private void showAddContactError(View form, AlertDialog dialog, int message) {
        if (isFinishing() || addContactDialog != dialog || !dialog.isShowing()) return;
        setAddContactSaving(form, dialog, false);
        TextView error = form.findViewById(R.id.add_contact_error);
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    private void finishAddContact(AlertDialog dialog, boolean directoryContact) {
        if (isFinishing() || addContactDialog != dialog || !dialog.isShowing()) return;
        dialog.dismiss();
        Toast.makeText(this, directoryContact
                ? R.string.contact_saved_to_directory : R.string.contact_saved_to_device,
                Toast.LENGTH_SHORT).show();
        if (directoryContact) {
            directoryLoaded = false;
            showDirectory();
        } else {
            myContactsLoaded = false;
            showMyContacts();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_EDIT_CONTACT_PERMISSION) {
            SystemContactsClient.EditableContact contact = pendingInternalEditContact;
            pendingInternalEditContact = null;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && contact != null && editContactDialog != null && editContactDialog.isShowing()) {
                View form = editContactDialog.findViewById(R.id.edit_contact_name).getRootView();
                saveInternalContactEdit(form, editContactDialog, contact);
            } else if (editContactDialog != null && editContactDialog.isShowing()) {
                TextView error = editContactDialog.findViewById(R.id.edit_contact_error);
                error.setText(R.string.contacts_write_permission_denied);
                error.setVisibility(View.VISIBLE);
            }
            return;
        }
        if (requestCode == REQUEST_ADD_CONTACT_PERMISSION) {
            String name = pendingAddContactName;
            String phone = pendingAddContactPhone;
            pendingAddContactName = null;
            pendingAddContactPhone = null;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && name != null && phone != null && addContactDialog != null
                    && addContactDialog.isShowing()) {
                View form = addContactDialog.findViewById(R.id.add_contact_name).getRootView();
                saveDeviceContact(form, addContactDialog, name, phone);
            } else if (addContactDialog != null && addContactDialog.isShowing()) {
                TextView error = addContactDialog.findViewById(R.id.add_contact_error);
                error.setText(R.string.contacts_write_permission_denied);
                error.setVisibility(View.VISIBLE);
            }
            return;
        }
        if (requestCode == REQUEST_WRITE_CONTACTS_PERMISSION) {
            long contactId = pendingDeleteContactId;
            pendingDeleteContactId = -1;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && contactId > 0) {
                deleteLocalContact(contactId);
            } else {
                Toast.makeText(this, R.string.contacts_write_permission_denied, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQUEST_EXPORT_ALL_CONTACTS_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                chooseContactsExportFolder();
            } else {
                Toast.makeText(this, R.string.contacts_export_permission_denied, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQUEST_WRITE_CALL_LOG_PERMISSION) {
            CallHistoryEntry entry = pendingHistoryDelete;
            pendingHistoryDelete = null;
            if (entry == null || !showingHistory) return;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                deleteHistoryEntry(entry);
            } else {
                Toast.makeText(this, R.string.delete_history_denied, Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (requestCode == REQUEST_CALL_LOG_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (showingHistory && historyView != null) loadCallHistory(historyView);
            } else if (showingHistory && historyView != null) {
                showHistoryStatus(historyView,
                        getString(R.string.call_history_permission_title),
                        getString(R.string.call_history_permission_denied), false, true);
            }
            return;
        }
        if (requestCode == REQUEST_CONTACTS_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                observeSystemContacts();
                myContactsLoaded = false;
                if (myContactsView != null && showingMyContacts) loadMyContacts();
            } else if (myContactsView != null) {
                showStatus(myContactsView, getString(R.string.contacts_permission_title),
                        getString(R.string.contacts_permission_denied), false, true);
            }
            return;
        }
        if (requestCode != REQUEST_CALL_PERMISSION) return;
        String number = pendingCallNumber;
        pendingCallNumber = null;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED && number != null) {
            placeCall(number);
        } else {
            Toast.makeText(this, R.string.call_permission_denied, Toast.LENGTH_SHORT).show();
        }
    }

    private void showMenu() {
        showingHistory = false;
        showingSearchResults = false;
        detailFromSearchResults = false;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navMenu);
        View view = LayoutInflater.from(this).inflate(R.layout.view_menu, content, false);
        ads.bindPrivacy(view.findViewById(R.id.menu_ad_privacy));
        view.findViewById(R.id.menu_import_contact).setOnClickListener(v -> chooseVCardToImport());
        view.findViewById(R.id.menu_export_all_contacts).setOnClickListener(v -> requestExportAllContacts());
        view.findViewById(R.id.menu_default_phone).setOnClickListener(v -> requestDefaultDialerRole());
        updateDefaultPhoneUi(view);
        view.findViewById(R.id.menu_other_apps).setOnClickListener(v -> showOtherApps());
        view.findViewById(R.id.menu_rate).setOnClickListener(v -> openStoreRating());
        view.findViewById(R.id.menu_share_app).setOnClickListener(v -> shareApp());
        swap(view);
    }

    private void showHistory() {
        showingSearchResults = false;
        detailFromSearchResults = false;
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        showingHistory = true;
        historyLoading = false;
        setTopHeaderVisible(false);
        select(navHistory);
        View view = LayoutInflater.from(this).inflate(R.layout.view_call_history, content, false);
        historyView = view;
        view.findViewById(R.id.history_retry).setOnClickListener(v -> requestCallHistoryAccess(view));
        swap(view);
        requestCallHistoryAccess(view);
    }

    private void requestCallHistoryAccess(View view) {
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            loadCallHistory(view);
            return;
        }
        showHistoryStatus(view,
                getString(R.string.call_history_permission_title),
                getString(R.string.call_history_permission_message), false, false);
        requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG}, REQUEST_CALL_LOG_PERMISSION);
    }

    private void confirmHistoryDelete(CallHistoryEntry entry, String caller, String detail) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_history_title)
                .setMessage(getString(R.string.delete_history_message, caller, detail))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_history_confirm, (dialog, which) -> {
                    if (checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
                        deleteHistoryEntry(entry);
                    } else {
                        pendingHistoryDelete = entry;
                        requestPermissions(new String[]{Manifest.permission.WRITE_CALL_LOG},
                                REQUEST_WRITE_CALL_LOG_PERMISSION);
                    }
                }).show();
    }

    private void deleteHistoryEntry(CallHistoryEntry entry) {
        executor.execute(() -> {
            boolean deleted;
            try {
                deleted = new CallHistoryClient().delete(getContentResolver(), entry);
            } catch (RuntimeException error) {
                deleted = false;
            }
            int message = deleted ? R.string.history_deleted : R.string.delete_history_failed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                if (showingHistory && historyView != null) loadCallHistory(historyView);
            });
        });
    }

    private void loadCallHistory(View view) {
        if (historyLoading && historyView == view) return;
        historyLoading = true;
        showHistoryStatus(view, getString(R.string.loading_call_history), "", true, false);
        executor.execute(() -> {
            try {
                java.util.List<CallHistoryEntry> entries =
                        new CallHistoryClient().load(getContentResolver());
                runOnUiThread(() -> {
                    if (isFinishing() || !showingHistory || historyView != view
                            || view.getParent() != content) return;
                    historyLoading = false;
                    ListView list = view.findViewById(R.id.history_list);
                    int first = list.getFirstVisiblePosition();
                    int top = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
                    list.setAdapter(new CallHistoryAdapter(this, entries,
                            entry -> showCall(entry.number), this::confirmHistoryDelete));
                    if (entries.isEmpty()) {
                        showHistoryStatus(view, getString(R.string.empty_call_history),
                                "", false, false);
                    } else {
                        list.setSelectionFromTop(Math.min(first, entries.size() - 1), top);
                        view.findViewById(R.id.history_status_panel).setVisibility(View.GONE);
                    }
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (isFinishing() || !showingHistory || historyView != view
                            || view.getParent() != content) return;
                    historyLoading = false;
                    showHistoryStatus(view, getString(R.string.call_history_load_error),
                            "", false, true);
                });
            }
        });
    }

    private void showHistoryStatus(View view, String title, String message,
                                   boolean loading, boolean retry) {
        ((ProgressBar) view.findViewById(R.id.history_progress))
                .setVisibility(loading ? View.VISIBLE : View.GONE);
        ((TextView) view.findViewById(R.id.history_status_title)).setText(title);
        TextView messageView = view.findViewById(R.id.history_status_message);
        messageView.setText(message);
        messageView.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.history_retry).setVisibility(retry ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.history_status_panel).setVisibility(View.VISIBLE);
    }

    private void showOtherApps() {
        View contentView = LayoutInflater.from(this).inflate(R.layout.dialog_other_apps, null, false);
        ProgressBar progress = contentView.findViewById(R.id.other_apps_progress);
        TextView status = contentView.findViewById(R.id.other_apps_status);
        ListView list = contentView.findViewById(R.id.other_apps_list);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.other_apps_from_developer)
                .setView(contentView)
                .setNegativeButton(R.string.close, null)
                .create();
        otherAppsDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (otherAppsDialog == dialog) otherAppsDialog = null;
        });
        dialog.show();

        executor.execute(() -> {
            try {
                java.util.List<AppItem> apps = new DirectoryClient().loadApps(15);
                runOnUiThread(() -> {
                    if (isFinishing() || otherAppsDialog != dialog || !dialog.isShowing()) return;
                    progress.setVisibility(View.GONE);
                    if (apps.isEmpty()) {
                        status.setText(R.string.other_apps_empty);
                        return;
                    }
                    status.setVisibility(View.GONE);
                    list.setAdapter(new OtherAppAdapter(this, apps, appIconLoader));
                    list.setOnItemClickListener((parent, itemView, position, id) -> {
                        AppItem app = apps.get(position);
                        if (app.url.isEmpty()) return;
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(app.url)));
                        } catch (ActivityNotFoundException error) {
                            Toast.makeText(this, R.string.no_browser_app, Toast.LENGTH_SHORT).show();
                        }
                    });
                    list.setVisibility(View.VISIBLE);
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (isFinishing() || otherAppsDialog != dialog || !dialog.isShowing()) return;
                    progress.setVisibility(View.GONE);
                    status.setText(R.string.other_apps_error);
                });
            }
        });
    }

    private String googlePlayUrl() {
        return "https://play.google.com/store/apps/details?id=" + getPackageName();
    }

    private void shareApp() {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, googlePlayUrl());
        try {
            startActivity(Intent.createChooser(share, getString(R.string.share_app)));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.share_app_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void openStoreRating() {
        String packageId = getPackageName();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + packageId)));
        } catch (ActivityNotFoundException storeUnavailable) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(googlePlayUrl())));
            } catch (ActivityNotFoundException browserUnavailable) {
                Toast.makeText(this, R.string.store_unavailable, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void requestExportAllContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},
                    REQUEST_EXPORT_ALL_CONTACTS_PERMISSION);
            return;
        }
        chooseContactsExportFolder();
    }

    private void chooseContactsExportFolder() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            startActivityForResult(picker, REQUEST_EXPORT_CONTACTS_FOLDER);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_SHORT).show();
        }
    }

    private void exportAllContacts(Uri folder) {
        Toast.makeText(this, R.string.exporting_all_contacts, Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            try {
                AllContactsVCardExporter.Result result =
                        AllContactsVCardExporter.export(getContentResolver(), folder);
                runOnUiThread(() -> showAllContactsExportResult(result));
            } catch (Exception ignored) {
                runOnUiThread(() -> Toast.makeText(this,
                        R.string.contacts_export_failed, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showAllContactsExportResult(AllContactsVCardExporter.Result result) {
        if (isFinishing() || isDestroyed()) return;
        if (result.total == 0) {
            Toast.makeText(this, R.string.no_contacts_to_export, Toast.LENGTH_LONG).show();
        } else if (result.exported == result.total) {
            Toast.makeText(this, getString(R.string.all_contacts_exported,
                    result.exported, result.fileName), Toast.LENGTH_LONG).show();
        } else if (result.exported > 0) {
            Toast.makeText(this, getString(R.string.contacts_exported_partial,
                    result.exported, result.total, result.fileName), Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, R.string.contacts_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void chooseVCardToImport() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*");
        picker.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/vcard",
                "text/x-vcard",
                "text/directory",
                "application/vcard",
                "application/x-vcard"
        });
        try {
            startActivityForResult(picker, REQUEST_IMPORT_VCARD);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_SHORT).show();
        }
    }

    private void openVCardViewer(Uri source) {
        String mimeType = getContentResolver().getType(source);
        Intent viewer = new Intent(this, VCardViewerActivity.class);
        viewer.setAction(Intent.ACTION_VIEW);
        viewer.setDataAndType(source, mimeType == null ? "text/vcard" : mimeType);
        viewer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(viewer);
    }

    private void swap(View view) {
        content.removeAllViews();
        content.addView(view);
        if (Build.VERSION.SDK_INT >= 33) updateBackCallback();
    }

    @android.annotation.TargetApi(33)
    private void updateBackCallback() {
        boolean intercept = activeDetailUserId > 0 || showingSearchResults;
        if (intercept && detailOrSearchBack == null) {
            detailOrSearchBack = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, detailOrSearchBack);
        } else if (!intercept && detailOrSearchBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(detailOrSearchBack);
            detailOrSearchBack = null;
        }
    }

    private void showUserDetail(User user) {
        showUserDetail(user, false);
    }

    private void showUserDetail(User user, boolean fromSearchResults) {
        if (user.id <= 0) {
            Toast.makeText(this, R.string.missing_user_id, Toast.LENGTH_LONG).show();
            return;
        }
        activeDetailUserId = user.id;
        detailFromMyContacts = false;
        detailFromSearchResults = fromSearchResults;
        showingSearchResults = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navDirectory);
        View view = LayoutInflater.from(this).inflate(R.layout.view_user_detail, content, false);
        view.setTag(user.id);
        ((TextView) view.findViewById(R.id.detail_name)).setText(user.name);
        ((TextView) view.findViewById(R.id.detail_phone)).setText(user.phone);
        ((ImageView) view.findViewById(R.id.detail_source_icon)).setImageResource(R.drawable.ic_source_phone_directory);
        ((TextView) view.findViewById(R.id.detail_source_label)).setText(R.string.phone_directory);
        view.findViewById(R.id.detail_back).setOnClickListener(v -> leaveDetail());
        view.findViewById(R.id.detail_share).setOnClickListener(v -> shareContact(view));
        view.findViewById(R.id.detail_export_vcard).setOnClickListener(v -> exportVCard(view));
        bindEmailAction(view);
        bindSmsAction(view, user.phone);
        View call = view.findViewById(R.id.detail_call);
        call.setVisibility(user.phone.isEmpty() ? View.GONE : View.VISIBLE);
        call.setOnClickListener(v -> showCall(user, true));
        view.findViewById(R.id.detail_retry).setOnClickListener(v -> loadUserDetail(view, user, null));
        swap(view);
        ImageView avatar = view.findViewById(R.id.detail_avatar);
        avatar.setTag(user.id);
        avatarLoader.load(user.id, bitmap -> showDetailAvatar(view, user.id, bitmap, false));

        UserDetailCache.Entry cached = detailCache.get(user.id);
        if (cached != null) {
            renderUserDetail(view, cached.detail);
            if (cached.isFresh(System.currentTimeMillis())) {
                showDetailStatus(view, getString(R.string.cached_user_detail), false, false, false);
                return;
            }
            showDetailStatus(view, getString(R.string.refreshing_user_detail), true, false, false);
        }
        loadUserDetail(view, user, cached);
    }

    private void loadUserDetail(View view, User user, UserDetailCache.Entry fallback) {
        if (fallback == null) showDetailStatus(view, getString(R.string.loading_user_detail), true, false, false);
        executor.execute(() -> {
            try {
                UserDetail detail = new DirectoryClient().loadDetail(user.id);
                detailCache.put(detail);
                runOnUiThread(() -> {
                    if (!isCurrentDetail(view, user.id)) return;
                    renderUserDetail(view, detail);
                    showDetailStatus(view, "", false, false, false);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!isCurrentDetail(view, user.id)) return;
                    if (fallback != null) {
                        showDetailStatus(view, getString(R.string.stale_user_detail), false, false, false);
                    } else {
                        view.findViewById(R.id.detail_share).setEnabled(true);
                        view.findViewById(R.id.detail_export_vcard).setEnabled(true);
                        showDetailStatus(view, "", false, true, true);
                    }
                });
            }
        });
    }

    private boolean isCurrentDetail(View view, long userId) {
        return !isFinishing() && activeDetailUserId == userId && view.getParent() == content;
    }

    private void showDetailAvatar(View view, long contactId, Bitmap bitmap, boolean localContact) {
        if (bitmap == null || isFinishing() || activeDetailUserId != contactId
                || detailFromMyContacts != localContact || view.getParent() != content) return;
        ImageView avatar = view.findViewById(R.id.detail_avatar);
        Object tag = avatar.getTag();
        if (!(tag instanceof Long) || ((Long) tag) != contactId) return;
        avatar.setImageBitmap(bitmap);
        avatar.setVisibility(View.VISIBLE);
    }

    private void renderUserDetail(View view, UserDetail detail) {
        String name = detail.value("name");
        String phone = detail.value("phone");
        if (!name.isEmpty()) ((TextView) view.findViewById(R.id.detail_name)).setText(name);
        if (!phone.isEmpty()) {
            ((TextView) view.findViewById(R.id.detail_phone)).setText(phone);
            View call = view.findViewById(R.id.detail_call);
            call.setVisibility(View.VISIBLE);
            String contactName = name.isEmpty()
                    ? ((TextView) view.findViewById(R.id.detail_name)).getText().toString()
                    : name;
            call.setOnClickListener(v -> showCall(new User(detail.id, contactName, phone, ""), true));
            bindSmsAction(view, phone);
        }

        LinearLayout fields = view.findViewById(R.id.detail_fields);
        fields.removeAllViews();
        String[] preferred = {"id", "name", "phone", "email", "address", "birthday", "sex", "lang", "type", "role", "status_share", "avatar", "created_at"};
        Set<String> rendered = new HashSet<>();
        for (String key : preferred) {
            if (detail.fields.containsKey(key)) {
                addDetailField(fields, key, detail.fields.get(key));
                rendered.add(key);
            }
        }
        for (Map.Entry<String, String> entry : detail.fields.entrySet()) {
            String key = entry.getKey();
            if (!rendered.contains(key) && !key.toLowerCase(Locale.ROOT).contains("password")) {
                addDetailField(fields, key, entry.getValue());
            }
        }
        updateEmailAction(view);
        view.findViewById(R.id.detail_share).setEnabled(true);
        view.findViewById(R.id.detail_export_vcard).setEnabled(true);
    }

    private void addDetailField(LinearLayout parent, String key, String rawValue) {
        LinearLayout row = new LinearLayout(this);
        row.setTag(key);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        TextView label = new TextView(this);
        label.setText(fieldLabel(key));
        label.setTextColor(getColor(R.color.text_secondary));
        label.setTextSize(12);
        TextView value = new TextView(this);
        value.setText(rawValue == null || rawValue.trim().isEmpty() ? getString(R.string.not_available) : rawValue);
        value.setTextColor(getColor(R.color.text_primary));
        value.setTextSize(16);
        value.setTextIsSelectable(true);
        value.setPadding(0, dp(3), 0, 0);
        row.addView(label);
        row.addView(value);
        parent.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void shareContact(View detailView) {
        String name = ((TextView) detailView.findViewById(R.id.detail_name)).getText().toString().trim();
        String phone = ((TextView) detailView.findViewById(R.id.detail_phone)).getText().toString().trim();
        String email = detailFieldValue(detailView, "email");
        String address = detailFieldValue(detailView, "address");
        StringBuilder text = new StringBuilder();
        if (!name.isEmpty()) text.append(name);
        if (!phone.isEmpty()) appendShareLine(text, phone);
        if (!email.isEmpty()) appendShareLine(text, email);
        if (!address.isEmpty()) appendShareLine(text, address);

        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, text.toString());
        try {
            startActivity(Intent.createChooser(share, getString(R.string.share_contact_via)));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_share_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void exportVCard(View detailView) {
        String name = ((TextView) detailView.findViewById(R.id.detail_name)).getText().toString().trim();
        String phone = detailFieldValue(detailView, "phone");
        if (phone.isEmpty()) {
            phone = ((TextView) detailView.findViewById(R.id.detail_phone)).getText().toString().trim();
        }
        pendingVCard = VCardExporter.create(
                name,
                phone,
                detailFieldValue(detailView, "email"),
                detailFieldValue(detailView, "address"),
                detailFieldValue(detailView, "organization"),
                detailFieldValue(detailView, "birthday"));

        Intent createDocument = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        createDocument.addCategory(Intent.CATEGORY_OPENABLE);
        createDocument.setType("text/vcard");
        createDocument.putExtra(Intent.EXTRA_TITLE, VCardExporter.fileName(name));
        try {
            startActivityForResult(createDocument, REQUEST_EXPORT_VCARD);
        } catch (ActivityNotFoundException error) {
            pendingVCard = null;
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_SHORT).show();
        }
    }

    private void writeVCard(Uri destination, String card) {
        executor.execute(() -> {
            boolean saved = false;
            try (OutputStream output = getContentResolver().openOutputStream(destination, "wt");
                 OutputStreamWriter writer = output == null ? null
                         : new OutputStreamWriter(output, StandardCharsets.UTF_8)) {
                if (writer != null) {
                    writer.write(card);
                    saved = true;
                }
            } catch (Exception ignored) {
                // The selected document provider may reject or fail the write.
            }
            boolean exportSucceeded = saved;
            runOnUiThread(() -> Toast.makeText(this,
                    exportSucceeded ? R.string.vcard_exported : R.string.vcard_export_failed,
                    exportSucceeded ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show());
        });
    }

    private void bindEmailAction(View detailView) {
        detailView.findViewById(R.id.detail_send_email).setOnClickListener(v -> {
            String email = firstEmail(detailFieldValue(detailView, "email"));
            if (email.isEmpty()) return;
            ads.email(() -> {
                if (detailView.getParent() != content || isFinishing() || isDestroyed()) return;
                Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email, null));
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException error) {
                    Toast.makeText(this, R.string.no_email_app, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void bindSmsAction(View detailView, String phone) {
        View sms = detailView.findViewById(R.id.detail_sms);
        String number = phone == null ? "" : phone.trim();
        sms.setVisibility(number.isEmpty() ? View.GONE : View.VISIBLE);
        sms.setOnClickListener(v -> openSmsComposer(number));
    }

    private void openSmsComposer(String phone) {
        String number = phone == null ? "" : phone.trim();
        if (number.isEmpty()) {
            Toast.makeText(this, R.string.enter_number, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_sms_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateEmailAction(View detailView) {
        String email = firstEmail(detailFieldValue(detailView, "email"));
        boolean hasEmail = !email.isEmpty();
        detailView.findViewById(R.id.detail_send_email).setVisibility(hasEmail ? View.VISIBLE : View.GONE);
        setActionWeight(detailView.findViewById(R.id.detail_call), hasEmail ? 6f : 7f);
        setActionWeight(detailView.findViewById(R.id.detail_send_email), 2f);
        setActionWeight(detailView.findViewById(R.id.detail_share), hasEmail ? 2f : 3f);
    }

    private static void setActionWeight(View button, float weight) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
        params.width = 0;
        params.weight = weight;
        button.setLayoutParams(params);
    }

    private static String firstEmail(String value) {
        if (value == null) return "";
        for (String candidate : value.split("\\R")) {
            String email = candidate.trim();
            if (!email.isEmpty()) return email;
        }
        return "";
    }

    private String detailFieldValue(View detailView, String key) {
        LinearLayout fields = detailView.findViewById(R.id.detail_fields);
        for (int i = 0; i < fields.getChildCount(); i++) {
            View child = fields.getChildAt(i);
            if (!(child instanceof LinearLayout) || !key.equals(child.getTag())) continue;
            LinearLayout row = (LinearLayout) child;
            if (row.getChildCount() < 2 || !(row.getChildAt(1) instanceof TextView)) return "";
            String value = ((TextView) row.getChildAt(1)).getText().toString().trim();
            return getString(R.string.not_available).equals(value) ? "" : value;
        }
        return "";
    }

    private static void appendShareLine(StringBuilder text, String value) {
        if (text.length() > 0) text.append('\n');
        text.append(value);
    }

    private String fieldLabel(String key) {
        switch (key) {
            case "id": return "ID";
            case "name": return "Name";
            case "phone": return "Phone";
            case "email": return "Email";
            case "address": return "Address";
            case "birthday": return "Birthday";
            case "sex": return "Gender";
            case "lang": return "Language / country";
            case "type": return "Type";
            case "role": return "Role";
            case "status_share": return "Sharing status";
            case "avatar": return "Avatar";
            case "created_at": return "Created at";
            default:
                String spaced = key.replace('_', ' ').trim();
                return spaced.isEmpty() ? key : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
        }
    }

    private void showDetailStatus(View view, String status, boolean loading, boolean error, boolean retry) {
        ((ProgressBar) view.findViewById(R.id.detail_progress)).setVisibility(loading ? View.VISIBLE : View.GONE);
        TextView statusView = view.findViewById(R.id.detail_status);
        statusView.setText(status);
        statusView.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.detail_error_message).setVisibility(error ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.detail_retry).setVisibility(retry ? View.VISIBLE : View.GONE);
        boolean hasMessage = loading || error || retry || !status.isEmpty();
        view.findViewById(R.id.detail_loading_panel).setVisibility(hasMessage ? View.VISIBLE : View.GONE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setTopHeaderVisible(boolean visible) {
        topHeader.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            directorySearch.clearFocus();
            InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(directorySearch.getWindowToken(), 0);
        }
    }

    private void leaveDetail() {
        if (detailFromSearchResults) showSearchResultsAgain();
        else if (detailFromMyContacts) showMyContacts();
        else showDirectory();
        ads.returnedFromDetail();
    }

    private void navigateBack() {
        if (activeDetailUserId > 0) leaveDetail();
        else if (showingSearchResults) leaveSearchResults();
    }

    @Override public void onBackPressed() {
        if (activeDetailUserId > 0 || showingSearchResults) navigateBack();
        else super.onBackPressed();
    }

    private void select(View selected) {
        if (selected != navHistory) showingHistory = false;
        int active = getColor(R.color.navy);
        int inactive = getColor(R.color.text_secondary);
        navDirectoryLabel.setTextColor(navDirectory == selected ? active : inactive);
        navMyContactsLabel.setTextColor(navMyContacts == selected ? active : inactive);
        navCallLabel.setTextColor(navCall == selected ? active : inactive);
        navHistoryLabel.setTextColor(navHistory == selected ? active : inactive);
        navMenuLabel.setTextColor(navMenu == selected ? active : inactive);
        navDirectory.setAlpha(navDirectory == selected ? 1f : .68f);
        navMyContacts.setAlpha(navMyContacts == selected ? 1f : .68f);
        navCall.setAlpha(navCall == selected ? 1f : .68f);
        navHistory.setAlpha(navHistory == selected ? 1f : .68f);
        navMenu.setAlpha(navMenu == selected ? 1f : .68f);
    }

    @Override protected void onDestroy() {
        if (addContactDialog != null && addContactDialog.isShowing()) addContactDialog.dismiss();
        if (editContactDialog != null && editContactDialog.isShowing()) editContactDialog.dismiss();
        if (otherAppsDialog != null && otherAppsDialog.isShowing()) otherAppsDialog.dismiss();
        callLookupGeneration++;
        if (pendingCallLookup != null) callLookupHandler.removeCallbacks(pendingCallLookup);
        if (callLookupTask != null) callLookupTask.cancel(true);
        if (contactsObserverHandler != null) {
            contactsObserverHandler.removeCallbacks(refreshChangedContacts);
        }
        if (contactsObserver != null) {
            getContentResolver().unregisterContentObserver(contactsObserver);
        }
        executor.shutdownNow();
        avatarLoader.shutdown();
        appIconLoader.shutdown();
        super.onDestroy();
    }
}
