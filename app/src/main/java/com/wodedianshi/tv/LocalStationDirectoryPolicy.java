package com.wodedianshi.tv;

import java.util.Locale;

/**
 * Canonical identity and administrative placement for domestic local stations.
 *
 * This policy deliberately distinguishes a directory classification from a
 * safe cross-feed merge identity. Province/city evidence must be unambiguous,
 * and generic labels such as "新闻综合" are never enough to merge stations.
 *
 * The policy consumes normalized metadata extracted from feeds; it does not
 * invent channel entries or claim that a classified station is playable.
 */
public final class LocalStationDirectoryPolicy {
    private LocalStationDirectoryPolicy() { }

    public static final class Classification {
        public final String province;
        public final String city;
        public final String canonicalLabel;
        public final String identity;

        private Classification(String province, String city,
                String canonicalLabel, String identity) {
            this.province = province;
            this.city = city;
            this.canonicalLabel = canonicalLabel;
            this.identity = identity;
        }

        public boolean isResolved() {
            return !province.isEmpty() && !city.isEmpty();
        }
    }

    /**
     * Resolve administrative placement from channel name, EPG name, EPG ID and
     * directory group. Contradictory or ambiguous place metadata stays unresolved.
     */
    public static Classification classify(String name, String tvgName,
            String tvgId, String group) {
        String display = safe(name);
        String guide = safe(tvgName);
        String metadata = (display + " " + guide + " " + safe(tvgId)
                + " " + safe(group)).trim();

        String province = ChannelNamePolicy.provinceForLocalChannel(metadata);
        if (province.isEmpty()) return unresolved();

        String city = ChannelNamePolicy.localCityForChannel(metadata);
        if (city.isEmpty()) return unresolved();

        String label = chooseLabel(display, guide);
        String normalized = normalizeLabel(label);
        if (!isMeaningfulLabel(normalized)) return unresolved();

        // Use the canonical province/city tokens and station label. Never merge
        // solely on city or generic programme genre.
        String identity = "local:" + province + "|" + city + "|" + normalized;
        return new Classification(province, city, normalized, identity);
    }

    /** Returns an empty identity when geographic or station evidence is weak. */
    public static String identity(String name, String tvgName, String tvgId, String group) {
        return classify(name, tvgName, tvgId, group).identity;
    }

    private static Classification unresolved() {
        return new Classification("", "", "", "");
    }

    private static String chooseLabel(String name, String guide) {
        if (hasChinese(name) && isMeaningfulLabel(normalizeLabel(name))) return name;
        if (hasChinese(guide) && isMeaningfulLabel(normalizeLabel(guide))) return guide;
        if (isMeaningfulLabel(normalizeLabel(name))) return name;
        return guide;
    }

    private static boolean isMeaningfulLabel(String value) {
        return value != null && value.length() >= 4
                && !value.equals("频道")
                && !value.equals("直播频道")
                && !value.equals("高清频道")
                && !value.equals("新闻综合")
                && !value.equals("综合频道")
                && !value.equals("公共频道");
    }

    private static String normalizeLabel(String value) {
        if (value == null) return "";
        return value.toUpperCase(Locale.ROOT)
                .replaceAll("(?:超高清|高清|超清|标清|FULLHD|FHD|HD|SD|4K|8K|1080P|1080I|720P|720I|直播)", "")
                .replaceAll("[^A-Z0-9\\u4E00-\\u9FFF]", "");
    }

    private static boolean hasChinese(String value) {
        return value != null && value.matches(".*[\\u4E00-\\u9FFF].*");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
