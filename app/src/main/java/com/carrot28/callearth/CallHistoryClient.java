package com.carrot28.callearth;

import android.content.ContentResolver;
import android.database.Cursor;
import android.provider.CallLog;

import java.util.ArrayList;
import java.util.List;

final class CallHistoryClient {
    private static final int MAX_ENTRIES = 200;

    boolean delete(ContentResolver resolver, CallHistoryEntry entry) {
        return resolver.delete(CallLog.Calls.CONTENT_URI,
                CallLog.Calls._ID + " = ? AND " + CallLog.Calls.DATE + " = ?",
                new String[]{Long.toString(entry.id), Long.toString(entry.date)}) == 1;
    }

    List<CallHistoryEntry> load(ContentResolver resolver) {
        List<CallHistoryEntry> entries = new ArrayList<>();
        String[] projection = {
                CallLog.Calls._ID,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
        };
        try (Cursor cursor = resolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                CallLog.Calls.DATE + " DESC")) {
            if (cursor == null) return entries;
            int idColumn = cursor.getColumnIndexOrThrow(CallLog.Calls._ID);
            int nameColumn = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME);
            int numberColumn = cursor.getColumnIndex(CallLog.Calls.NUMBER);
            int typeColumn = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE);
            int dateColumn = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE);
            int durationColumn = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION);
            while (cursor.moveToNext() && entries.size() < MAX_ENTRIES) {
                entries.add(new CallHistoryEntry(
                        cursor.getLong(idColumn),
                        nameColumn < 0 ? "" : cursor.getString(nameColumn),
                        numberColumn < 0 ? "" : cursor.getString(numberColumn),
                        cursor.getInt(typeColumn),
                        cursor.getLong(dateColumn),
                        cursor.getLong(durationColumn)));
            }
        }
        return entries;
    }
}
