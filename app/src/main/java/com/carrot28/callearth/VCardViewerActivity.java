package com.carrot28.callearth;

import android.Manifest;
import android.app.Activity;
import android.content.ContentProviderOperation;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VCardViewerActivity extends Activity {
    private static final int MAX_VCARD_BYTES = 2 * 1024 * 1024;
    private static final int REQUEST_WRITE_CONTACTS = 2001;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private List<VCardParser.Contact> loadedContacts = Collections.emptyList();
    private boolean importing;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_vcard_viewer);
        findViewById(R.id.vcard_back).setOnClickListener(view -> finish());
        findViewById(R.id.vcard_import).setOnClickListener(view -> requestImport());
        loadVCard(getIntent());
    }

    private void loadVCard(Intent intent) {
        Uri uri = intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())
                ? null : intent.getData();
        if (uri == null) {
            showError(R.string.vcard_open_error);
            return;
        }
        setLoading(true);
        executor.execute(() -> {
            try {
                byte[] bytes = readLimited(uri);
                List<VCardParser.Contact> contacts = VCardParser.parse(bytes);
                if (contacts.isEmpty()) throw new IOException("No vCard records");
                runOnUiThread(() -> renderContacts(contacts));
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) showError(R.string.vcard_open_error);
                });
            }
        });
    }

    private byte[] readLimited(Uri uri) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Unable to open vCard");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > MAX_VCARD_BYTES) throw new IOException("vCard is too large");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private void renderContacts(List<VCardParser.Contact> contacts) {
        if (isFinishing() || isDestroyed()) return;
        LinearLayout container = findViewById(R.id.vcard_contacts);
        container.removeAllViews();
        for (int i = 0; i < contacts.size(); i++) {
            if (i > 0) addDivider(container);
            addContact(container, contacts.get(i), i + 1);
        }
        TextView title = findViewById(R.id.vcard_title);
        title.setText(contacts.size() == 1
                ? getString(R.string.vcard_view_title)
                : getString(R.string.vcard_contacts_count, contacts.size()));
        loadedContacts = contacts;
        findViewById(R.id.vcard_import).setEnabled(true);
        setLoading(false);
        findViewById(R.id.vcard_scroll).setVisibility(View.VISIBLE);
    }

    private void requestImport() {
        if (importing || loadedContacts.isEmpty()) return;
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_CONTACTS}, REQUEST_WRITE_CONTACTS);
            return;
        }
        importContacts();
    }

    private void importContacts() {
        importing = true;
        Button button = findViewById(R.id.vcard_import);
        button.setEnabled(false);
        button.setText(R.string.importing_contacts);
        List<VCardParser.Contact> contacts = new ArrayList<>(loadedContacts);
        executor.execute(() -> {
            int imported = 0;
            for (VCardParser.Contact contact : contacts) {
                if (Thread.currentThread().isInterrupted()) break;
                if (insertContact(contact)) imported++;
            }
            int importedCount = imported;
            runOnUiThread(() -> showImportResult(importedCount, contacts.size()));
        });
    }

    private boolean insertContact(VCardParser.Contact contact) {
        ArrayList<ContentProviderOperation> operations = new ArrayList<>();
        operations.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build());

        String name = contact.name();
        if (!name.isEmpty()) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                    .build());
        }
        for (String phone : contact.values("TEL")) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                            ContactsContract.CommonDataKinds.Phone.TYPE_OTHER)
                    .build());
        }
        for (String email : contact.values("EMAIL")) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE,
                            ContactsContract.CommonDataKinds.Email.TYPE_OTHER)
                    .build());
        }
        for (String address : contact.values("ADR")) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, address)
                    .withValue(ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                            ContactsContract.CommonDataKinds.StructuredPostal.TYPE_OTHER)
                    .build());
        }

        String organization = contact.first("ORG");
        String title = contact.first("TITLE");
        if (!organization.isEmpty() || !title.isEmpty()) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, organization)
                    .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, title)
                    .build());
        }
        String birthday = contact.first("BDAY");
        if (!birthday.isEmpty()) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Event.START_DATE, birthday)
                    .withValue(ContactsContract.CommonDataKinds.Event.TYPE,
                            ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
                    .build());
        }
        for (String website : contact.values("URL")) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Website.URL, website)
                    .withValue(ContactsContract.CommonDataKinds.Website.TYPE,
                            ContactsContract.CommonDataKinds.Website.TYPE_OTHER)
                    .build());
        }
        for (String note : contact.values("NOTE")) {
            operations.add(dataInsert(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, note)
                    .build());
        }

        try {
            getContentResolver().applyBatch(ContactsContract.AUTHORITY, operations);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private ContentProviderOperation.Builder dataInsert(String mimeType) {
        return ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, mimeType);
    }

    private void showImportResult(int imported, int total) {
        if (isFinishing() || isDestroyed()) return;
        importing = false;
        Button button = findViewById(R.id.vcard_import);
        if (imported > 0) {
            button.setText(R.string.contacts_imported_button);
            button.setEnabled(false);
            int message = imported == total ? R.string.contacts_imported : R.string.contacts_imported_partial;
            Toast.makeText(this, getString(message, imported, total), Toast.LENGTH_LONG).show();
        } else {
            button.setText(R.string.import_to_my_contacts);
            button.setEnabled(true);
            Toast.makeText(this, R.string.contacts_import_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                      int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_WRITE_CONTACTS) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            importContacts();
        } else {
            Toast.makeText(this, R.string.contacts_import_permission_denied, Toast.LENGTH_LONG).show();
        }
    }

    private void addContact(LinearLayout container, VCardParser.Contact contact, int position) {
        TextView name = new TextView(this);
        String contactName = contact.name();
        name.setText(contactName.isEmpty()
                ? getString(R.string.unnamed_vcard_contact, position) : contactName);
        name.setTextColor(getColor(R.color.text_primary));
        name.setTextSize(25);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setTextIsSelectable(true);
        name.setPadding(0, dp(14), 0, dp(10));
        container.addView(name, matchWrap());

        addValues(container, R.string.phone_number, contact.values("TEL"));
        addValues(container, R.string.email, contact.values("EMAIL"));
        addValues(container, R.string.address, contact.values("ADR"));
        addValues(container, R.string.organization, contact.values("ORG"));
        addValues(container, R.string.job_title, contact.values("TITLE"));
        addValues(container, R.string.birthday, contact.values("BDAY"));
        addValues(container, R.string.website, contact.values("URL"));
        addValues(container, R.string.note, contact.values("NOTE"));
    }

    private void addValues(LinearLayout container, int labelResource, List<String> values) {
        if (values.isEmpty()) return;
        LinearLayout field = new LinearLayout(this);
        field.setOrientation(LinearLayout.VERTICAL);
        field.setPadding(0, dp(9), 0, dp(9));

        TextView label = new TextView(this);
        label.setText(labelResource);
        label.setTextColor(getColor(R.color.text_secondary));
        label.setTextSize(12);
        field.addView(label, matchWrap());

        TextView value = new TextView(this);
        value.setText(joinLines(values));
        value.setTextColor(getColor(R.color.text_primary));
        value.setTextSize(16);
        value.setTextIsSelectable(true);
        value.setPadding(0, dp(3), 0, 0);
        field.addView(value, matchWrap());
        container.addView(field, matchWrap());
    }

    private void addDivider(LinearLayout container) {
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        params.setMargins(0, dp(22), 0, dp(8));
        container.addView(divider, params);
    }

    private void setLoading(boolean loading) {
        ((ProgressBar) findViewById(R.id.vcard_progress)).setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.vcard_error).setVisibility(View.GONE);
    }

    private void showError(int messageResource) {
        setLoading(false);
        TextView error = findViewById(R.id.vcard_error);
        error.setText(messageResource);
        error.setVisibility(View.VISIBLE);
        findViewById(R.id.vcard_scroll).setVisibility(View.GONE);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private static String joinLines(List<String> values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (result.length() > 0) result.append('\n');
            result.append(value.trim());
        }
        return result.toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
