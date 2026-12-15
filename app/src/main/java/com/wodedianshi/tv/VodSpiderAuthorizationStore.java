package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Per-source opt-in gate for executable VOD extensions.
 * Unknown sources are denied. ONCE is consumed before the caller starts execution.
 */
public final class VodSpiderAuthorizationStore {
    public enum Policy { DENY, ONCE, ALWAYS }

    private static final String PREFS = "vod_spider_authorization_v1";
    private static final String PREFIX = "source_";

    private VodSpiderAuthorizationStore() {}

    public static void setPolicy(Context context, String sourceId, Policy policy) {
        if (!validSourceId(sourceId) || policy == null) return;
        preferences(context).edit().putString(key(sourceId), policy.name()).apply();
    }

    public static Policy getPolicy(Context context, String sourceId) {
        if (!validSourceId(sourceId)) return Policy.DENY;
        String raw = preferences(context).getString(key(sourceId), Policy.DENY.name());
        try {
            return Policy.valueOf(raw);
        } catch (RuntimeException invalid) {
            return Policy.DENY;
        }
    }

    /** Must be called exactly once at the beginning of a source execution session. */
    public static synchronized boolean consumeAuthorization(Context context, String sourceId) {
        Policy policy = getPolicy(context, sourceId);
        if (policy == Policy.ALWAYS) return true;
        if (policy != Policy.ONCE) return false;
        // Consume before executing, so a crash or retry cannot silently reuse one-time consent.
        setPolicy(context, sourceId, Policy.DENY);
        return true;
    }

    static boolean isAllowed(Policy policy) {
        return policy == Policy.ONCE || policy == Policy.ALWAYS;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean validSourceId(String sourceId) {
        return sourceId != null && !sourceId.trim().isEmpty() && sourceId.length() <= 256;
    }

    private static String key(String sourceId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(sourceId.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(PREFIX);
            for (byte value : digest) result.append(String.format(Locale.ROOT, "%02x", value));
            return result.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
