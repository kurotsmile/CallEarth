package com.carrot28.callearth;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

final class UserDetail {
    final long id;
    final LinkedHashMap<String, String> fields;

    UserDetail(long id, LinkedHashMap<String, String> fields) {
        this.id = id;
        this.fields = fields;
    }

    String value(String key) {
        String value = fields.get(key);
        return value == null ? "" : value;
    }

    String toJson() {
        return new JSONObject(fields).toString();
    }

    static UserDetail fromJson(long fallbackId, JSONObject object) throws JSONException {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.toLowerCase(java.util.Locale.ROOT).contains("password")) continue;
            Object raw = object.opt(key);
            values.put(key, raw == null || raw == JSONObject.NULL ? "" : String.valueOf(raw));
        }
        long id = object.optLong("id", fallbackId);
        return new UserDetail(id, values);
    }
}
