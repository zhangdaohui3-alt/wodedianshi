package com.wodedianshi.tv;

import java.util.Locale;

/** Conservative China-first origin gate for CMS/T4 catalogue metadata. */
public final class VodRegionPolicy {
    private VodRegionPolicy() {}

    private static final String[] CHINA = {
            "中国", "大陆", "内地", "香港", "台湾", "澳门", "港澳台",
            "华语", "国产", "mainland", "china", "hong kong", "taiwan", "macau"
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
    public static boolean isClearlyForeign(String area, String language) {
        String normalizedArea = normalize(area);
        String normalizedLanguage = normalize(language);
        if (!normalizedArea.isEmpty()) {
            if (containsAny(normalizedArea, FOREIGN)) return true;
            if (containsAny(normalizedArea, CHINA)) return false;
            return true;
        }
        if (containsAny(normalizedLanguage, FOREIGN)) return true;
        if (containsAny(normalizedLanguage, CHINA)
                || normalizedLanguage.contains("中文")
                || normalizedLanguage.contains("汉语")
                || normalizedLanguage.contains("国语")
                || normalizedLanguage.contains("普通话")
                || normalizedLanguage.contains("粤语")
                || normalizedLanguage.contains("闽南语")
                || normalizedLanguage.contains("客家话")
                || normalizedLanguage.contains("华语")
                || normalizedLanguage.contains("chinese")
                || normalizedLanguage.contains("mandarin")
                || normalizedLanguage.contains("cantonese")
                || normalizedLanguage.contains("zh-cn")
                || normalizedLanguage.contains("zh-tw")
                || normalizedLanguage.contains("zh-hk")) return false;
        return false;
    }

    private static boolean containsAny(String value, String[] markers) {
        for (String marker : markers) if (value.contains(marker)) return true;
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
