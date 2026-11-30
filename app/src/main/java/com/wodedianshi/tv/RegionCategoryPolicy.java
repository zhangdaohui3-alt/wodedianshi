package com.wodedianshi.tv;

/** Compatibility facade for region classification rules in domain-core. */
final class RegionCategoryPolicy {
    private RegionCategoryPolicy() {}
    static String catalogueScope(String name, String group, String tvgName, String tvgId, String requestedScope) {
        return com.wodedianshi.domain.channel.RegionCategoryPolicy.catalogueScope(
                name, group, tvgName, tvgId, requestedScope);
    }
    static String catalogueScope(String name, String group, String requestedScope) {
        return com.wodedianshi.domain.channel.RegionCategoryPolicy.catalogueScope(name, group, requestedScope);
    }
    static boolean isHongKongMacauTaiwan(String name, String group) {
        return com.wodedianshi.domain.channel.RegionCategoryPolicy.isHongKongMacauTaiwan(name, group);
    }
    static String subcategory(String name, String group) {
        return com.wodedianshi.domain.channel.RegionCategoryPolicy.subcategory(name, group);
    }
}
