package com.github.catvod.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.github.catvod.Runtime;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Per-site persistent key/value storage for Java Spider extensions. */
public final class Local {
    public final String siteKey;
    private final String preferencesName;

    public Local(String siteKey) {
        if (siteKey == null || siteKey.trim().isEmpty())
            throw new IllegalArgumentException("Local requires a site key");
        this.siteKey = siteKey;
        preferencesName = "spider_local_" + digest(siteKey);
    }

    public String get(String key) { return preferences().getString(requireKey(key), null); }

    public void set(String key, String value) {
        if (value == null) throw new IllegalArgumentException("Local value cannot be null");
        preferences().edit().putString(requireKey(key), value).apply();
    }

    public void delete(String key) { preferences().edit().remove(requireKey(key)).apply(); }

    public void clear() { preferences().edit().clear().apply(); }

    private SharedPreferences preferences() {
        Context context = Runtime.context();
        return context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE);
    }

    private static String requireKey(String key) {
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("Local key is required");
        return key;
    }

    private static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) out.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            return out.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
