package com.wodedianshi.tv;

/** Pure time arithmetic for temporary live-source cooldowns. */
public final class SourceCooldownPolicy {
    private SourceCooldownPolicy() {}

    /** Adds a positive duration without allowing the expiration timestamp to wrap negative. */
    public static long expirationTime(long nowMs, long durationMs) {
        if (durationMs <= 0L) return nowMs;
        if (nowMs > Long.MAX_VALUE - durationMs) return Long.MAX_VALUE;
        return nowMs + durationMs;
    }

    /** A cooldown is active only while its stored expiration is strictly in the future. */
    public static boolean isActive(long expirationMs, long nowMs) {
        return expirationMs > nowMs;
    }
}
