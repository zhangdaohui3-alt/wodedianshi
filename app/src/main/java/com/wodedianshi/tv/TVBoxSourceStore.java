package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists only validated, user-supplied TVBox CMS configuration. */
public final class TVBoxSourceStore {
    private static final String PREFS = "mytv_tvbox_sources";
    private static final String KEY_CONFIG = "config_json";
    private static final String KEY_SAVED_AT = "saved_at";

    private TVBoxSourceStore() {}

    public static TVBoxConfigParser.Config save(Context context, String rawJson) {
        if (context == null) throw new IllegalArgumentException("Context is required");
        TVBoxConfigParser.Config config = TVBoxConfigParser.parse(rawJson);
        if (config.sites.isEmpty()) {
            throw new IllegalArgumentException("No supported CMS sources found in config");
        }
        preferences(context).edit()
                .putString(KEY_CONFIG, rawJson.trim())
                .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                .apply();
        return config;
    }

    public static String loadRaw(Context context) {
        if (context == null) return "";
        return preferences(context).getString(KEY_CONFIG, "");
    }

    public static TVBoxConfigParser.Config load(Context context) {
        String raw = loadRaw(context);
        if (raw.isEmpty()) return TVBoxConfigParser.parse("{\"sites\":[]}");
        try {
            return TVBoxConfigParser.parse(raw);
        } catch (IllegalArgumentException corrupted) {
            // Keep the stored bytes for diagnosis/export; do not silently overwrite.
            return TVBoxConfigParser.parse("{\"sites\":[]}");
        }
    }

    public static long savedAt(Context context) {
        if (context == null) return 0L;
        return preferences(context).getLong(KEY_SAVED_AT, 0L);
    }

    public static void clear(Context context) {
        if (context != null) preferences(context).edit().clear().apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
