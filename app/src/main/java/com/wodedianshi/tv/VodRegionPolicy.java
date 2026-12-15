package com.wodedianshi.tv;

import java.util.Locale;

/** Region metadata is descriptive for browsing; auto-activation has a separate China-evidence gate. */
public final class VodRegionPolicy {
    private VodRegionPolicy() {}

    /** Overseas titles remain valid catalogue entries; this is not a catalogue exclusion rule. */
    public static boolean isExplicitlyForeign(String area, String language) {
        return false;
    }

    /** Keep Chinese, overseas, generic, and unlabelled M3U VOD rows in the browse catalogue. */
    public static boolean isChineseM3uCategory(String category) {
        return true;
    }

    /** True only when metadata provides a recognizable China/Chinese-language signal. */
    public static boolean isNotVerifiedChina(String area, String language) {
        String region = normalize(area);
        String lang = normalize(language);
        boolean chinaRegion = containsAny(region, "中国", "大陆", "香港", "澳门", "台湾", "港台", "华语地区");
        boolean chineseLanguage = containsAny(lang, "中文", "汉语", "国语", "普通话", "粤语", "闽南语",
                "华语", "中国话", "chinese", "mandarin", "cantonese");
        return !(chinaRegion || chineseLanguage);
    }

    /** China-specific evidence used only before automatically enabling a newly found M3U source. */
    public static boolean isChinaM3uEvidence(String category) {
        String value = normalize(category);
        return containsAny(value, "中国", "大陆", "国产", "华语", "港台", "香港", "澳门", "台湾",
                "chinese", "mandarin", "cantonese");
    }

    private static boolean containsAny(String value, String... candidates) {
        if (value == null || value.isEmpty()) return false;
        for (String candidate : candidates) if (value.contains(candidate)) return true;
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "");
    }
}
