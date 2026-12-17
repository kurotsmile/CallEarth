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
import android.text.TextWatcher;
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
    private static final int DIRECTORY_PAGE_SIZE = 30;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private FrameLayout content;
    private View navDirectory, navMyContacts, navCall, navMenu;
    private TextView navDirectoryLabel, navMyContactsLabel, navCallLabel, navMenuLabel;
    private View topHeader;
    private EditText directorySearch;
    private UserAdapter userAdapter;
    private UserAdapter myContactsAdapter;
    private View directoryView;
    private View directoryLoadingFooter;
    private View myContactsView;
    private boolean directoryLoaded;
    private boolean directoryLoading;
    private boolean directoryHasMore = true;
    private int directoryPage;
    private boolean myContactsLoaded;
    private boolean myContactsLoading;
    private boolean showingMyContacts;
    private boolean detailFromMyContacts;
    private UserDetailCache detailCache;
    private AvatarLoader avatarLoader;
    private long activeDetailUserId = -1;
    private String pendingDialNumber;
    private String pendingCallNumber;
    private long pendingDeleteContactId = -1;
    private String pendingVCard;
    private Handler contactsObserverHandler;
    private ContentObserver contactsObserver;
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
        navMyContacts = findViewById(R.id.nav_my_contacts);
        navCall = findViewById(R.id.nav_call);
        navMenu = findViewById(R.id.nav_menu);
        navDirectoryLabel = findViewById(R.id.nav_directory_label);
        navMyContactsLabel = findViewById(R.id.nav_my_contacts_label);
        navCallLabel = findViewById(R.id.nav_call_label);
        navMenuLabel = findViewById(R.id.nav_menu_label);
        detailCache = new UserDetailCache(this);
        avatarLoader = new AvatarLoader();
        observeSystemContacts();
        directorySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                UserAdapter activeAdapter = showingMyContacts ? myContactsAdapter : userAdapter;
                if (activeAdapter != null) activeAdapter.filter(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        navDirectory.setOnClickListener(v -> showDirectory());
        navMyContacts.setOnClickListener(v -> showMyContacts());
        navCall.setOnClickListener(v -> showCall(null));
        navMenu.setOnClickListener(v -> showMenu());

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
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(true);
        select(navDirectory);
        if (directoryView == null) setupDirectory();
        swap(directoryView);
        if (!directoryLoaded) loadDirectory(true);
    }

    private void showMyContacts() {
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

    private void setupMyContacts() {
        myContactsView = LayoutInflater.from(this).inflate(R.layout.view_directory, content, false);
        myContactsAdapter = new UserAdapter(this, this::showLocalContactDetail, user -> showCall(user, false));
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
                    myContactsAdapter.setUsers(contacts);
                    myContactsAdapter.filter(directorySearch.getText().toString());
                    if (contacts.isEmpty()) {
                        showStatus(myContactsView, getString(R.string.empty_my_contacts), "", false, false);
                    } else {
                        myContactsView.findViewById(R.id.status_panel).setVisibility(View.GONE);
                    }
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
        observeSystemContacts();
        if (!myContactsLoaded && showingMyContacts && myContactsView != null
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contactsObserverHandler.removeCallbacks(refreshChangedContacts);
            contactsObserverHandler.post(refreshChangedContacts);
        }
    }

    private void showLocalContactDetail(User user) {
        if (user.id <= 0) {
            Toast.makeText(this, R.string.missing_user_id, Toast.LENGTH_LONG).show();
            return;
        }
        activeDetailUserId = user.id;
        detailFromMyContacts = true;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navMyContacts);
        View view = LayoutInflater.from(this).inflate(R.layout.view_user_detail, content, false);
        view.setTag(user.id);
        ((TextView) view.findViewById(R.id.detail_name)).setText(user.name);
        ((TextView) view.findViewById(R.id.detail_phone)).setText(user.phone);
        view.findViewById(R.id.detail_back).setOnClickListener(v -> showMyContacts());
        view.findViewById(R.id.detail_share).setOnClickListener(v -> shareContact(view));
        view.findViewById(R.id.detail_export_vcard).setOnClickListener(v -> exportVCard(view));
        bindEmailAction(view);
        View delete = view.findViewById(R.id.detail_delete_contact);
        delete.setVisibility(View.VISIBLE);
        delete.setOnClickListener(v -> confirmDeleteLocalContact(user));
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
        if (directoryLoading) return;
        if (!reset && !directoryHasMore) return;
        if (reset) {
            directoryPage = 0;
            directoryHasMore = true;
            directoryLoaded = false;
            showStatus(directoryView, getString(R.string.loading_directory), "", true, false);
        } else {
            directoryLoadingFooter.setVisibility(View.VISIBLE);
        }
        directoryLoading = true;
        int nextPage = directoryPage + 1;
        executor.execute(() -> {
            try {
                DirectoryClient.Result result = new DirectoryClient().load(nextPage, DIRECTORY_PAGE_SIZE);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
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
                    if (isFinishing()) return;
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
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navCall);
        View view = LayoutInflater.from(this).inflate(R.layout.view_call, content, false);
        EditText phone = view.findViewById(R.id.phone_input);
        bindCallContactPanel(view, contact, directoryContact, phone);
        phone.setShowSoftInputOnFocus(false);
        String number = initialNumber != null ? initialNumber : pendingDialNumber;
        pendingDialNumber = null;
        if (number != null) {
            phone.setText(number);
            phone.setSelection(phone.length());
        }

        bindDigit(view, R.id.key_1, phone, "1");
        bindDigit(view, R.id.key_2, phone, "2");
        bindDigit(view, R.id.key_3, phone, "3");
        bindDigit(view, R.id.key_4, phone, "4");
        bindDigit(view, R.id.key_5, phone, "5");
        bindDigit(view, R.id.key_6, phone, "6");
        bindDigit(view, R.id.key_7, phone, "7");
        bindDigit(view, R.id.key_8, phone, "8");
        bindDigit(view, R.id.key_9, phone, "9");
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
        view.findViewById(R.id.place_call).setOnClickListener(v -> placeCall(phone.getText().toString()));
        view.findViewById(R.id.make_default_phone).setOnClickListener(v -> requestDefaultDialerRole());
        updateDefaultPhoneUi(view);
        swap(view);
    }

    private void bindCallContactPanel(View view, User contact, boolean directoryContact, EditText phone) {
        View panel = view.findViewById(R.id.call_contact_panel);
        if (contact == null) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.setVisibility(View.VISIBLE);
        ((TextView) view.findViewById(R.id.call_contact_name)).setText(contact.name);
        ((TextView) view.findViewById(R.id.call_contact_phone)).setText(contact.phone);
        TextView initials = view.findViewById(R.id.call_contact_initials);
        ImageView avatar = view.findViewById(R.id.call_contact_avatar);
        initials.setText(contactInitials(contact.name));
        initials.setVisibility(View.VISIBLE);
        avatar.setImageDrawable(null);
        avatar.setVisibility(View.GONE);
        avatar.setTag(contact.id);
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
        View button = view.findViewById(R.id.make_default_phone);
        button.setEnabled(!active);
        button.setVisibility(active ? View.GONE : View.VISIBLE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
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
            showCall(null);
            if (isDefaultDialer()
                    && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS_PERMISSION);
            }
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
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
        activeDetailUserId = -1;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navMenu);
        View view = LayoutInflater.from(this).inflate(R.layout.view_menu, content, false);
        view.findViewById(R.id.menu_import_contact).setOnClickListener(v -> chooseVCardToImport());
        view.findViewById(R.id.menu_export_all_contacts).setOnClickListener(v -> requestExportAllContacts());
        swap(view);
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
    }

    private void showUserDetail(User user) {
        if (user.id <= 0) {
            Toast.makeText(this, R.string.missing_user_id, Toast.LENGTH_LONG).show();
            return;
        }
        activeDetailUserId = user.id;
        detailFromMyContacts = false;
        showingMyContacts = false;
        setTopHeaderVisible(false);
        select(navDirectory);
        View view = LayoutInflater.from(this).inflate(R.layout.view_user_detail, content, false);
        view.setTag(user.id);
        ((TextView) view.findViewById(R.id.detail_name)).setText(user.name);
        ((TextView) view.findViewById(R.id.detail_phone)).setText(user.phone);
        view.findViewById(R.id.detail_back).setOnClickListener(v -> showDirectory());
        view.findViewById(R.id.detail_share).setOnClickListener(v -> shareContact(view));
        view.findViewById(R.id.detail_export_vcard).setOnClickListener(v -> exportVCard(view));
        bindEmailAction(view);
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
            Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email, null));
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException error) {
                Toast.makeText(this, R.string.no_email_app, Toast.LENGTH_SHORT).show();
            }
        });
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

    @Override public void onBackPressed() {
        if (activeDetailUserId > 0 && detailFromMyContacts) showMyContacts();
        else if (activeDetailUserId > 0) showDirectory();
        else super.onBackPressed();
    }

    private void select(View selected) {
        int active = getColor(R.color.navy);
        int inactive = getColor(R.color.text_secondary);
        navDirectoryLabel.setTextColor(navDirectory == selected ? active : inactive);
        navMyContactsLabel.setTextColor(navMyContacts == selected ? active : inactive);
        navCallLabel.setTextColor(navCall == selected ? active : inactive);
        navMenuLabel.setTextColor(navMenu == selected ? active : inactive);
        navDirectory.setAlpha(navDirectory == selected ? 1f : .68f);
        navMyContacts.setAlpha(navMyContacts == selected ? 1f : .68f);
        navCall.setAlpha(navCall == selected ? 1f : .68f);
        navMenu.setAlpha(navMenu == selected ? 1f : .68f);
    }

    @Override protected void onDestroy() {
        if (contactsObserverHandler != null) {
            contactsObserverHandler.removeCallbacks(refreshChangedContacts);
        }
        if (contactsObserver != null) {
            getContentResolver().unregisterContentObserver(contactsObserver);
        }
        executor.shutdownNow();
        avatarLoader.shutdown();
        super.onDestroy();
    }
}
