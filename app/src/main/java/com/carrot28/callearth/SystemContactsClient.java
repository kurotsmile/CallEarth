package com.carrot28.callearth;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.provider.ContactsContract;
import android.net.Uri;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class SystemContactsClient {
    Bitmap loadPhoto(ContentResolver resolver, long contactId) {
        Uri contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId);
        try (InputStream stream = ContactsContract.Contacts.openContactPhotoInputStream(
                resolver, contactUri, true)) {
            return stream == null ? null : BitmapFactory.decodeStream(stream);
        } catch (Exception ignored) {
            return null;
        }
    }

    LinkedHashMap<String, String> loadDetails(ContentResolver resolver, long contactId) {
        LinkedHashMap<String, String> fields = new LinkedHashMap<>();
        putJoined(fields, "phone", queryValues(
                resolver,
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                contactId));
        putJoined(fields, "email", queryValues(
                resolver,
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?",
                contactId));
        putJoined(fields, "address", queryValues(
                resolver,
                ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_URI,
                ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID + "=?",
                contactId));
        putJoined(fields, "organization", queryValues(
                resolver,
                ContactsContract.Data.CONTENT_URI,
                ContactsContract.CommonDataKinds.Organization.COMPANY,
                ContactsContract.Data.CONTACT_ID + "=? AND "
                        + ContactsContract.Data.MIMETYPE + "=?",
                String.valueOf(contactId),
                ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE));
        return fields;
    }

    private static Set<String> queryValues(ContentResolver resolver, Uri uri, String column,
                                           String selection, long contactId) {
        return queryValues(resolver, uri, column, selection, String.valueOf(contactId));
    }

    private static Set<String> queryValues(ContentResolver resolver, Uri uri, String column,
                                           String selection, String... selectionArgs) {
        Set<String> values = new LinkedHashSet<>();
        try (Cursor cursor = resolver.query(uri, new String[]{column}, selection, selectionArgs, null)) {
            if (cursor == null) return values;
            int valueColumn = cursor.getColumnIndex(column);
            while (cursor.moveToNext()) {
                String value = valueColumn < 0 ? null : cursor.getString(valueColumn);
                if (value != null && !value.trim().isEmpty()) values.add(value.trim());
            }
        } catch (Exception ignored) {
            // Other readable contact fields can still be shown if one provider query fails.
        }
        return values;
    }

    private static void putJoined(LinkedHashMap<String, String> fields, String key, Set<String> values) {
        if (!values.isEmpty()) fields.put(key, android.text.TextUtils.join("\n", values));
    }

    String findDisplayName(ContentResolver resolver, String phone) {
        if (phone == null || phone.trim().isEmpty()) return null;
        Uri lookupUri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phone.trim()));
        String[] projection = {ContactsContract.PhoneLookup.DISPLAY_NAME};
        try (Cursor cursor = resolver.query(lookupUri, projection, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            String name = cursor.getString(cursor.getColumnIndexOrThrow(
                    ContactsContract.PhoneLookup.DISPLAY_NAME));
            return name == null || name.trim().isEmpty() ? null : name.trim();
        }
    }

    List<User> load(ContentResolver resolver) {
        List<User> contacts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String[] projection = {
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
        };
        String order = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC";
        try (Cursor cursor = resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                order
        )) {
            if (cursor == null) return contacts;
            int idColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID);
            int nameColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
            int numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER);
            int normalizedColumn = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER);
            while (cursor.moveToNext()) {
                long id = cursor.getLong(idColumn);
                String name = cursor.getString(nameColumn);
                String number = cursor.getString(numberColumn);
                String normalized = normalizedColumn >= 0 ? cursor.getString(normalizedColumn) : null;
                if (number == null || number.trim().isEmpty()) continue;
                String identity = id + "|" + (normalized == null || normalized.isEmpty() ? number : normalized);
                if (seen.add(identity)) contacts.add(new User(id, name, number, ""));
            }
        }
        return contacts;
    }
}
