package com.wodedianshi.tv;

import java.util.Locale;

/** China-first origin gate: reject explicit foreign metadata, retain unknown origin for category-level filtering. */
public final class VodRegionPolicy {
    private VodRegionPolicy() {}

    private static final String[] CHINA = {
            "中国", "中國", "大陆", "大陸", "内地", "內地", "香港", "台湾", "臺灣", "澳门", "澳門", "港澳台", "港澳臺",
            "华语", "華語", "国产", "國產", "mainland", "china", "hong kong", "taiwan", "macau"
    };
    private static final String[] FOREIGN = {
            "美国", "英国", "日本", "韩国", "法国", "德国", "泰国", "印度",
            "加拿大", "澳大利亚", "俄罗斯", "意大利", "西班牙", "新加坡",
            "马来西亚", "菲律宾", "越南", "巴西", "墨西哥", "土耳其",
            "欧美", "海外", "国外", "english", "japanese", "korean",
            "french", "german", "spanish", "hindi", "thai", "russian",
            "italian", "portuguese"
    };

    /** Explicit foreign metadata wins over mixed/ambiguous Chinese labels. */
    public static boolean isExplicitlyForeign(String area, String language) {
        String normalizedArea = normalize(area);
        String normalizedLanguage = normalize(language);
        if (!normalizedArea.isEmpty()) {
            if (containsAny(normalizedArea, FOREIGN)) return true;
            if (containsAny(normalizedArea, CHINA)) return false;
            return false;
        }
        if (containsAny(normalizedLanguage, FOREIGN)) return true;
        if (containsAny(normalizedLanguage, CHINA)
                || normalizedLanguage.contains("中文")
                || normalizedLanguage.contains("汉语")
                || normalizedLanguage.contains("国语")
                || normalizedLanguage.contains("國語")
                || normalizedLanguage.contains("普通话")
                || normalizedLanguage.contains("普通話")
                || normalizedLanguage.contains("粤语")
                || normalizedLanguage.contains("粵語")
                || normalizedLanguage.contains("闽南语")
                || normalizedLanguage.contains("閩南語")
                || normalizedLanguage.contains("客家话")
                || normalizedLanguage.contains("客家話")
                || normalizedLanguage.contains("华语")
                || normalizedLanguage.contains("chinese")
                || normalizedLanguage.contains("mandarin")
                || normalizedLanguage.contains("cantonese")
                || normalizedLanguage.contains("zh-cn")
                || normalizedLanguage.contains("zh-tw")
                || normalizedLanguage.contains("zh-hk")) return false;
        // Missing or unrecognized metadata is not evidence of foreign origin.
        // The provider's category remains the primary classifier; playback is
        // validated separately before a title is treated as playable.
        return false;
    }

    /** M3U rows lack structured area/language fields; require an explicit Chinese group label. */
    public static boolean isChineseM3uCategory(String category) {
        String value = normalize(category);
        if (value.isEmpty()) return false;
        String[] markers = {
                "中国", "中國", "大陆", "大陸", "内地", "內地", "香港", "台湾", "臺灣",
                "澳门", "澳門", "港澳台", "港澳臺", "华语", "華語", "国产", "國產",
                "mainland", "china", "chinese", "mandarin", "hong kong", "taiwan", "macau"
        };
        return containsAny(value, markers);
    }

    private static boolean containsAny(String value, String[] markers) {
        for (String marker : markers) if (value.contains(marker)) return true;
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
