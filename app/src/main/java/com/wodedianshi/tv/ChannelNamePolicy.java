package com.wodedianshi.tv;

/**
 * Compatibility facade. Channel naming and regional normalization rules live
 * in the Android-free domain-core module.
 */
final class ChannelNamePolicy {
    private ChannelNamePolicy() {}

    static String provinceForLocalChannel(String metadata) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.provinceForLocalChannel(metadata);
    }
    static String localProvinceEvidence(String metadata) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.localProvinceEvidence(metadata);
    }
    static String canonicalLocalDisplayName(String name, String tvgName, String tvgId, String group) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.canonicalLocalDisplayName(name, tvgName, tvgId, group);
    }
    static String chineseDisplayName(String name, String tvgName, String tvgId, String group) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.chineseDisplayName(name, tvgName, tvgId, group);
    }
    static boolean isDomesticLocalLabel(String metadata, boolean chinaScope) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.isDomesticLocalLabel(metadata, chinaScope);
    }
    static String[] localitiesForProvince(String province) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.localitiesForProvince(province);
    }
    static boolean isKnownLocality(String province, String city) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.isKnownLocality(province, city);
    }
    static boolean matchesLocalCity(String metadata, String province, String city) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.matchesLocalCity(metadata, province, city);
    }
    static boolean matchesLocalCityWithProvince(String metadata, String province, String city, String resolvedProvince) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.matchesLocalCityWithProvince(metadata, province, city, resolvedProvince);
    }
    static String localCityForChannel(String metadata) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.localCityForChannel(metadata);
    }
    static String localCityEvidence(String metadata, String province) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.localCityEvidence(metadata, province);
    }
    static boolean hasSpecificLocalCity(String metadata) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.hasSpecificLocalCity(metadata);
    }
    static String canonicalBroadcasterName(String name, String tvgName, String tvgId, String group) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.canonicalBroadcasterName(name, tvgName, tvgId, group);
    }
    static String consistentBroadcaster(String... fields) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.consistentBroadcaster(fields);
    }
    static String canonicalSatelliteName(String name) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.canonicalSatelliteName(name);
    }
    static boolean isSatellite(String name, String group) {
        return com.wodedianshi.domain.channel.ChannelNamePolicy.isSatellite(name, group);
    }
}
