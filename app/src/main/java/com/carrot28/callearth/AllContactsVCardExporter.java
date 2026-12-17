package com.carrot28.callearth;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class AllContactsVCardExporter {
    static final class Result {
        final int exported;
        final int total;
        final String fileName;

        Result(int exported, int total, String fileName) {
            this.exported = exported;
            this.total = total;
            this.fileName = fileName;
        }
    }

    private AllContactsVCardExporter() {}

    static Result export(ContentResolver resolver, Uri treeUri) throws Exception {
        List<String> lookupKeys = loadLookupKeys(resolver);
        if (lookupKeys.isEmpty()) return new Result(0, 0, "");

        String fileName = "CallEarth_contacts_"
                + new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(new Date())
                + ".vcf";
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri));
        Uri outputUri = DocumentsContract.createDocument(resolver, parent, "text/vcard", fileName);
        if (outputUri == null) throw new IOException("Could not create vCard document");

        int exported = 0;
        try (OutputStream output = resolver.openOutputStream(outputUri, "w")) {
            if (output == null) throw new IOException("Could not open vCard document");
            byte[] buffer = new byte[8192];
            for (String lookupKey : lookupKeys) {
                Uri vcardUri = Uri.withAppendedPath(
                        ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKey);
                try (InputStream input = resolver.openInputStream(vcardUri)) {
                    if (input == null) continue;
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                    exported++;
                } catch (Exception ignored) {
                    // Continue exporting the remaining readable contacts.
                }
            }
        } catch (Exception error) {
            try {
                DocumentsContract.deleteDocument(resolver, outputUri);
            } catch (Exception ignored) {
                // Some document providers do not support deleting a failed new document.
            }
            throw error;
        }

        if (exported == 0) {
            try {
                DocumentsContract.deleteDocument(resolver, outputUri);
            } catch (Exception ignored) {
                // Some document providers do not support deleting an empty new document.
            }
            return new Result(0, lookupKeys.size(), fileName);
        }
        return new Result(exported, lookupKeys.size(), fileName);
    }

    private static List<String> loadLookupKeys(ContentResolver resolver) {
        List<String> lookupKeys = new ArrayList<>();
        try (Cursor cursor = resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts.LOOKUP_KEY},
                null,
                null,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC")) {
            if (cursor == null) return lookupKeys;
            int lookupColumn = cursor.getColumnIndex(ContactsContract.Contacts.LOOKUP_KEY);
            while (cursor.moveToNext()) {
                String lookupKey = lookupColumn < 0 ? null : cursor.getString(lookupColumn);
                if (lookupKey != null && !lookupKey.isEmpty()) lookupKeys.add(lookupKey);
            }
        }
        return lookupKeys;
    }
}
