package com.wodedianshi.tv;

/** Compatibility facade for source discovery identity rules in domain-core. */
public final class SourceDiscoveryIdentityPolicy {
    private SourceDiscoveryIdentityPolicy() {}
    public static String canonicalName(String name) {
        return com.wodedianshi.domain.channel.SourceDiscoveryIdentityPolicy.canonicalName(name);
    }
    public static String identity(String name, String group, String url, String tvgId, String tvgName) {
        return com.wodedianshi.domain.channel.SourceDiscoveryIdentityPolicy.identity(
                name, group, url, tvgId, tvgName);
    }
}
