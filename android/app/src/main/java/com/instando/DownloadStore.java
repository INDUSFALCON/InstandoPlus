package com.instando;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Single source of truth for native download records (SharedPreferences).
 */
public final class DownloadStore {

    public static final String PREFS_NAME = "instando_native_downloads";
    public static final String PREF_KEY_ITEMS = "download_items_json";

    private DownloadStore() {}

    public static synchronized JSONArray getAll(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(PREF_KEY_ITEMS, "[]");
            return new JSONArray(raw);
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    public static synchronized JSONObject get(Context context, String id) {
        if (id == null) return null;
        JSONArray array = getAll(context);
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) {
                return item;
            }
        }
        return null;
    }

    /**
     * Inserts or updates a record. New records are prepended.
     */
    public static synchronized JSONObject upsert(Context context, String id, JSONObject updates) {
        if (id == null) return null;

        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(PREF_KEY_ITEMS, "[]");
            JSONArray array = new JSONArray(raw);

            JSONObject item = null;
            int index = -1;
            for (int i = 0; i < array.length(); i++) {
                JSONObject candidate = array.optJSONObject(i);
                if (candidate != null && id.equals(candidate.optString("id"))) {
                    item = candidate;
                    index = i;
                    break;
                }
            }

            if (item == null) {
                item = new JSONObject();
                item.put("id", id);
                item.put("createdAt", System.currentTimeMillis());
            }

            if (updates != null) {
                JSONArray keys = updates.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i++) {
                        String key = keys.optString(i);
                        Object value = updates.opt(key);
                        if (value == JSONObject.NULL) {
                            item.remove(key);
                        } else {
                            item.put(key, value);
                        }
                    }
                }
            }

            if (index >= 0) {
                array.put(index, item);
            } else {
                JSONArray next = new JSONArray();
                next.put(item);
                for (int i = 0; i < array.length(); i++) {
                    next.put(array.get(i));
                }
                array = next;
            }

            prefs.edit().putString(PREF_KEY_ITEMS, array.toString()).apply();
            return item;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static synchronized void remove(Context context, String id) {
        if (id == null) return;
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            JSONArray array = new JSONArray(prefs.getString(PREF_KEY_ITEMS, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null || !id.equals(item.optString("id"))) {
                    next.put(item);
                }
            }
            prefs.edit().putString(PREF_KEY_ITEMS, next.toString()).apply();
        } catch (Exception ignored) {}
    }
}
