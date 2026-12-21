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
    static final class EditableContact {
        final long id;
        final String name;
        final String phone;
        final String email;
        final String address;
        final String organization;

        EditableContact(long id, String name, String phone, String email,
                        String address, String organization) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.phone = phone == null ? "" : phone;
            this.email = email == null ? "" : email;
            this.address = address == null ? "" : address;
            this.organization = organization == null ? "" : organization;
        }
    }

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

    User findSimilarByPhone(ContentResolver resolver, String phone) {
        String query = phoneDigits(phone);
        if (query.isEmpty()) return null;
        String[] projection = {
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
        };
        User best = null;
        int bestScore = -1;
        try (Cursor cursor = resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
        )) {
            if (cursor == null) return null;
            int idColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID);
            int nameColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
            int numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER);
            int normalizedColumn = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER);
            while (cursor.moveToNext()) {
                String number = cursor.getString(numberColumn);
                String normalized = normalizedColumn >= 0 ? cursor.getString(normalizedColumn) : null;
                int score = Math.max(phoneMatchScore(phoneDigits(number), query),
                        phoneMatchScore(phoneDigits(normalized), query));
                if (score < 0) continue;
                if (score <= bestScore) continue;
                bestScore = score;
                best = new User(cursor.getLong(idColumn), cursor.getString(nameColumn), number, "");
            }
        } catch (Exception ignored) {
            return null;
        }
        return best;
    }

    User loadSummary(ContentResolver resolver, long contactId) {
        String[] projection = {
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
        };
        try (Cursor cursor = resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                new String[]{String.valueOf(contactId)},
                null
        )) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            return new User(cursor.getLong(cursor.getColumnIndexOrThrow(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID)),
                    cursor.getString(cursor.getColumnIndexOrThrow(
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)),
                    cursor.getString(cursor.getColumnIndexOrThrow(
                            ContactsContract.CommonDataKinds.Phone.NUMBER)), "");
        } catch (Exception ignored) {
            return null;
        }
    }

    EditableContact loadEditableContact(ContentResolver resolver, long contactId,
                                        String fallbackName, String fallbackPhone) {
        String name = firstValue(resolver, ContactsContract.Contacts.CONTENT_URI,
                ContactsContract.Contacts.DISPLAY_NAME,
                ContactsContract.Contacts._ID + "=?", String.valueOf(contactId));
        String phone = firstValue(resolver, ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?", String.valueOf(contactId));
        String email = firstValue(resolver, ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.CONTACT_ID + "=?", String.valueOf(contactId));
        String address = firstValue(resolver, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_URI,
                ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID + "=?", String.valueOf(contactId));
        String organization = firstValue(resolver, ContactsContract.Data.CONTENT_URI,
                ContactsContract.CommonDataKinds.Organization.COMPANY,
                ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?",
                String.valueOf(contactId), ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE);
        return new EditableContact(contactId,
                name.isEmpty() ? fallbackName : name,
                phone.isEmpty() ? fallbackPhone : phone,
                email, address, organization);
    }

    void updateContact(ContentResolver resolver, EditableContact contact) throws Exception {
        long rawContactId = firstRawContactId(resolver, contact.id);
        if (rawContactId <= 0) throw new IllegalStateException("Missing raw contact");
        java.util.ArrayList<android.content.ContentProviderOperation> operations =
                new java.util.ArrayList<>();
        addDataChange(operations, resolver, rawContactId,
                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.name);
        addDataChange(operations, resolver, rawContactId,
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Phone.NUMBER, contact.phone);
        addDataChange(operations, resolver, rawContactId,
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Email.ADDRESS, contact.email);
        addDataChange(operations, resolver, rawContactId,
                ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, contact.address);
        addDataChange(operations, resolver, rawContactId,
                ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Organization.COMPANY, contact.organization);
        resolver.applyBatch(ContactsContract.AUTHORITY, operations);
    }

    private static String firstValue(ContentResolver resolver, Uri uri, String column,
                                     String selection, String... selectionArgs) {
        try (Cursor cursor = resolver.query(uri, new String[]{column}, selection, selectionArgs, null)) {
            if (cursor == null || !cursor.moveToFirst()) return "";
            String value = cursor.getString(cursor.getColumnIndexOrThrow(column));
            return value == null ? "" : value.trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static long firstRawContactId(ContentResolver resolver, long contactId) {
        String[] phoneProjection = {ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID};
        try (Cursor cursor = resolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                phoneProjection, ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?",
                new String[]{String.valueOf(contactId)}, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(cursor.getColumnIndexOrThrow(
                        ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID));
            }
        } catch (Exception ignored) {
            // Fall through to the raw contacts table.
        }
        try (Cursor cursor = resolver.query(ContactsContract.RawContacts.CONTENT_URI,
                new String[]{ContactsContract.RawContacts._ID},
                ContactsContract.RawContacts.CONTACT_ID + "=? AND "
                        + ContactsContract.RawContacts.DELETED + "=0",
                new String[]{String.valueOf(contactId)}, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(cursor.getColumnIndexOrThrow(ContactsContract.RawContacts._ID));
            }
        } catch (Exception ignored) {
            return -1;
        }
        return -1;
    }

    private static void addDataChange(
            java.util.ArrayList<android.content.ContentProviderOperation> operations,
            ContentResolver resolver, long rawContactId, String mimeType, String column, String value) {
        Long dataId = null;
        try (Cursor cursor = resolver.query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data._ID},
                ContactsContract.Data.RAW_CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + "=?",
                new String[]{String.valueOf(rawContactId), mimeType}, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                dataId = cursor.getLong(cursor.getColumnIndexOrThrow(ContactsContract.Data._ID));
            }
        } catch (Exception ignored) {
            // A missing row is handled as an insert below.
        }
        String cleanValue = value == null ? "" : value.trim();
        if (dataId != null) {
            Uri dataUri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId);
            if (cleanValue.isEmpty()) {
                operations.add(android.content.ContentProviderOperation.newDelete(dataUri).build());
            } else {
                operations.add(android.content.ContentProviderOperation.newUpdate(dataUri)
                        .withValue(column, cleanValue).build());
            }
        } else if (!cleanValue.isEmpty()) {
            operations.add(android.content.ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(ContactsContract.Data.MIMETYPE, mimeType)
                    .withValue(column, cleanValue)
                    .build());
        }
    }

    private static int phoneMatchScore(String candidate, String query) {
        if (candidate.isEmpty() || !candidate.contains(query)) return -1;
        int score = candidate.equals(query) ? 4000
                : candidate.startsWith(query) ? 3000
                : candidate.endsWith(query) ? 2000
                : 1000;
        return score - (candidate.length() - query.length());
    }

    static String phoneDigits(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("\\D+", "");
        return digits.startsWith("00") ? digits.substring(2) : digits;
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

    List<User> search(ContentResolver resolver, String query, int limit) {
        String text = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        String digits = phoneDigits(query);
        List<User> results = new ArrayList<>();
        if (text.isEmpty()) return results;
        for (User contact : load(resolver)) {
            boolean nameMatch = contact.name.toLowerCase(java.util.Locale.ROOT).contains(text);
            boolean phoneMatch = !digits.isEmpty() && phoneDigits(contact.phone).contains(digits);
            if (nameMatch || phoneMatch) results.add(contact);
            if (results.size() >= Math.max(1, limit)) break;
        }
        return results;
    }
}
