package com.carrot28.callearth;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

final class UserDetailCache {
    static final long FRESH_FOR_MS = 24L * 60L * 60L * 1000L;
    private static final String PREFERENCES = "user_detail_cache_v1";
    private final SharedPreferences preferences;

    static final class Entry {
        final UserDetail detail;
        final long savedAt;

        Entry(UserDetail detail, long savedAt) {
            this.detail = detail;
            this.savedAt = savedAt;
        }

        boolean isFresh(long now) {
            return savedAt > 0 && now >= savedAt && now - savedAt < FRESH_FOR_MS;
        }
    }

    UserDetailCache(Context context) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    Entry get(long userId) {
        String json = preferences.getString(jsonKey(userId), null);
        if (json == null || json.isEmpty()) return null;
        try {
            UserDetail detail = UserDetail.fromJson(userId, new JSONObject(json));
            return new Entry(detail, preferences.getLong(timeKey(userId), 0));
        } catch (Exception invalidCache) {
            preferences.edit().remove(jsonKey(userId)).remove(timeKey(userId)).apply();
            return null;
        }
    }

    void put(UserDetail detail) {
        preferences.edit()
                .putString(jsonKey(detail.id), detail.toJson())
                .putLong(timeKey(detail.id), System.currentTimeMillis())
                .apply();
    }

    private static String jsonKey(long id) { return "detail_json_" + id; }
    private static String timeKey(long id) { return "detail_time_" + id; }
}
