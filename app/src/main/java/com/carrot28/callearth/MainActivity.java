package com.carrot28.callearth;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int REQUEST_DEFAULT_DIALER = 1001;
    private static final int REQUEST_CALL_PERMISSION = 1002;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private FrameLayout content;
    private Button navDirectory, navCall, navMenu;
    private UserAdapter userAdapter;
    private View directoryView;
    private boolean directoryLoaded;
    private String pendingDialNumber;
    private String pendingCallNumber;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        content = findViewById(R.id.content);
        navDirectory = findViewById(R.id.nav_directory);
        navCall = findViewById(R.id.nav_call);
        navMenu = findViewById(R.id.nav_menu);
        navDirectory.setOnClickListener(v -> showDirectory());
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
        select(navDirectory);
        if (directoryView == null) setupDirectory();
        swap(directoryView);
        if (!directoryLoaded) loadDirectory();
    }

    private void setupDirectory() {
        directoryView = LayoutInflater.from(this).inflate(R.layout.view_directory, content, false);
        userAdapter = new UserAdapter(this, user -> openSystemDialer(user.phone));
        ListView list = directoryView.findViewById(R.id.user_list);
        list.setAdapter(userAdapter);
        EditText search = directoryView.findViewById(R.id.search);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { userAdapter.filter(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
        directoryView.findViewById(R.id.retry).setOnClickListener(v -> loadDirectory());
    }

    private void loadDirectory() {
        showStatus(getString(R.string.loading_directory), "", true, false);
        executor.execute(() -> {
            try {
                DirectoryClient.Result result = new DirectoryClient().load();
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (result.authenticationRequired) {
                        showStatus(getString(R.string.auth_required_title), getString(R.string.auth_required_message), false, true);
                    } else if (result.users.isEmpty()) {
                        showStatus(getString(R.string.empty_directory), "", false, true);
                    } else {
                        directoryLoaded = true;
                        userAdapter.setUsers(result.users);
                        directoryView.findViewById(R.id.status_panel).setVisibility(View.GONE);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!isFinishing()) showStatus(getString(R.string.network_error), "", false, true);
                });
            }
        });
    }

    private void showStatus(String title, String message, boolean loading, boolean retry) {
        View panel = directoryView.findViewById(R.id.status_panel);
        panel.setVisibility(View.VISIBLE);
        ((TextView) directoryView.findViewById(R.id.status_title)).setText(title);
        TextView detail = directoryView.findViewById(R.id.status_message);
        detail.setText(message);
        detail.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        ((ProgressBar) directoryView.findViewById(R.id.progress)).setVisibility(loading ? View.VISIBLE : View.GONE);
        directoryView.findViewById(R.id.retry).setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void showCall(String initialNumber) {
        select(navCall);
        View view = LayoutInflater.from(this).inflate(R.layout.view_call, content, false);
        EditText phone = view.findViewById(R.id.phone_input);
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
        if (requestCode == REQUEST_DEFAULT_DIALER) showCall(null);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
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
        select(navMenu);
        swap(LayoutInflater.from(this).inflate(R.layout.view_menu, content, false));
    }

    private void swap(View view) {
        content.removeAllViews();
        content.addView(view);
    }

    private void select(Button selected) {
        int active = getColor(R.color.navy);
        int inactive = Color.rgb(101, 115, 138);
        navDirectory.setTextColor(navDirectory == selected ? active : inactive);
        navCall.setTextColor(navCall == selected ? active : inactive);
        navMenu.setTextColor(navMenu == selected ? active : inactive);
        navDirectory.setAlpha(navDirectory == selected ? 1f : .68f);
        navCall.setAlpha(navCall == selected ? 1f : .68f);
        navMenu.setAlpha(navMenu == selected ? 1f : .68f);
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
