package com.wodedianshi.tv;

/** Compatibility facade preserving all persisted key formats. */
public final class StableKey {
    private StableKey() {}
    public static String url(String value) {
        return com.wodedianshi.domain.channel.StableKey.url(value);
    }
    public static String channel(String name, String group, String primaryUrl) {
        return com.wodedianshi.domain.channel.StableKey.channel(name, group, primaryUrl);
    }
    public static String channelIdentity(String identity) {
        return com.wodedianshi.domain.channel.StableKey.channelIdentity(identity);
    }
    public static String legacyUrl(String value) {
        return com.wodedianshi.domain.channel.StableKey.legacyUrl(value);
    }
    public static String legacyChannel(String name, String group, String primaryUrl) {
        return com.wodedianshi.domain.channel.StableKey.legacyChannel(name, group, primaryUrl);
    }
}
