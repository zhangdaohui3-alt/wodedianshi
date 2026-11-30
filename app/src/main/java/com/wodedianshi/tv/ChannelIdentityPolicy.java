package com.wodedianshi.tv;

/** Compatibility facade for channel identity rules now owned by domain-core. */
public final class ChannelIdentityPolicy {
    private ChannelIdentityPolicy() {}

    static String identity(String broadcaster, String tvgId, String fallbackIdentity) {
        return com.wodedianshi.domain.channel.ChannelIdentityPolicy.identity(broadcaster, tvgId, fallbackIdentity);
    }
    static String identity(String broadcaster, String tvgId, String fallbackIdentity, String localStationIdentity) {
        return com.wodedianshi.domain.channel.ChannelIdentityPolicy.identity(
                broadcaster, tvgId, fallbackIdentity, localStationIdentity);
    }
    static String broadcasterIdentity(String broadcaster) {
        return com.wodedianshi.domain.channel.ChannelIdentityPolicy.broadcasterIdentity(broadcaster);
    }
    public static String localStationIdentity(String name, String tvgName) {
        return com.wodedianshi.domain.channel.ChannelIdentityPolicy.localStationIdentity(name, tvgName);
    }
    static String normalizeTvgId(String value) {
        return com.wodedianshi.domain.channel.ChannelIdentityPolicy.normalizeTvgId(value);
    }
}
