package com.wodedianshi.tv;

import java.util.Locale;

/**
 * Conservative cross-feed channel identity.
 *
 * Recognized CCTV/satellite identities keep their established keys. Other
 * channels may share backups across hosts only when a sufficiently specific
 * tvg-id is present; display names alone are not strong enough to merge local
 * stations from different cities or providers.
 */
public final class ChannelIdentityPolicy {
    private ChannelIdentityPolicy() {}

    static String canonicalName(String name) {
        String value = name == null ? "" : name.trim().toUpperCase(Locale.ROOT)
                .replaceAll("[\\s_—–·•]", "");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:CCTV|中央电视台|央视)[-]?(\\d{1,2}\\+?|NEWS|4K|8K)").matcher(value);
        if (m.find()) return "CCTV-" + m.group(1);
        String[] chinese = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二", "十三", "十四", "十五", "十六", "十七"};
        for (int i=1;i<chinese.length;i++) if (value.matches(".*中央(?:电视台)?"+chinese[i]+"套.*")) return "CCTV-"+i;
        if (value.contains("中央电视台综合频道")) return "CCTV-1";
        if (value.contains("中央电视台财经频道")) return "CCTV-2";
        if (value.contains("中央电视台综艺频道")) return "CCTV-3";
        if (value.contains("中央电视台中文国际频道")) return "CCTV-4";
        if (value.contains("中央电视台体育频道")) return "CCTV-5";
        if (value.contains("中央电视台电影频道")) return "CCTV-6";
        java.util.regex.Matcher e = java.util.regex.Pattern
                .compile("(?:CETV|中国教育电视台|教育电视台)[-]?(\\d)").matcher(value);
        if (e.find()) return "CETV-" + e.group(1);
        value=value.replace("超高清","").replace("高清","").replace("超清","")
                .replace("1080P","").replace("720P","").replace("4K高清","")
                .replace("HD","").replace("FHD","").replace("直播","").replace("频道直播","");
        if(value.endsWith("湖南台"))return "湖南卫视";
        if(value.endsWith("浙江台"))return "浙江卫视";
        if(value.endsWith("江苏台"))return "江苏卫视";
        if(value.endsWith("东方台"))return "东方卫视";
        if(value.endsWith("北京台"))return "北京卫视";
        if(value.endsWith("广东台"))return "广东卫视";
        return value;
    }

    static String channelIdentity(String name, String group) {
        return channelIdentity(name, group, null);
    }

    static String channelIdentity(String name, String group, String url) {
        String canonical = canonicalName(name);
        String known = broadcasterIdentity(canonical);
        if (!known.isEmpty()) return known;
        String base = canonical.toLowerCase(Locale.ROOT) + "|"
                + (group == null ? "" : group.trim().toLowerCase(Locale.ROOT));
        try {
            java.net.URI uri = java.net.URI.create(url == null ? "" : url);
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) return base + "|host:" + host.toLowerCase(Locale.ROOT);
        } catch (RuntimeException ignored) {
        }
        return base + "|url:" + (url == null ? "" : url.trim());
    }

    static String identity(String broadcaster, String tvgId, String fallbackIdentity) {
        return identity(broadcaster, tvgId, fallbackIdentity, "");
    }

    static String identity(String broadcaster, String tvgId, String fallbackIdentity,
                           String localStationIdentity) {
        String known = broadcasterIdentity(broadcaster);
        if (!known.isEmpty()) return known;

        // For a confidently identified Chinese city station, provider-specific
        // tvg-id namespaces are weaker than the shared province + station label.
        // This joins backups published by different feeds without merging
        // ambiguous city names or generic "新闻综合" labels.
        if (localStationIdentity != null && !localStationIdentity.isEmpty()) {
            return localStationIdentity;
        }
        String stableId = normalizeTvgId(tvgId);
        if (!stableId.isEmpty()) return "tvgid:" + stableId;
        return fallbackIdentity == null ? "" : fallbackIdentity;
    }

    /** The established broadcaster keys take precedence over all other metadata. */
    static String broadcasterIdentity(String broadcaster) {
        String canonical = broadcaster == null ? "" : broadcaster.trim();
        if (canonical.startsWith("CCTV-")) return canonical + "|cctv";
        if (canonical.startsWith("CETV-")) return canonical + "|cetv";
        if (canonical.endsWith("卫视")) return canonical.toLowerCase(Locale.ROOT) + "|satellite";
        return "";
    }

    public static String localStationIdentity(String name, String tvgName) {
        String displayName = name == null ? "" : name.trim();
        String guideName = tvgName == null ? "" : tvgName.trim();
        String metadata = (displayName + " " + guideName).trim();
        String province = ChannelNamePolicy.provinceForLocalChannel(metadata);
        String city = ChannelNamePolicy.localCityForChannel(metadata);
        if (province.isEmpty() || city.isEmpty()) return "";

        String label;
        if (hasChinese(displayName) && hasMeaningfulStationLabel(displayName)) {
            label = displayName;
        } else if (hasChinese(guideName) && hasMeaningfulStationLabel(guideName)) {
            // Prefer the Chinese guide label when a feed exposes an English
            // display title for the same station.
            label = guideName;
        } else {
            label = hasMeaningfulStationLabel(displayName) ? displayName : guideName;
        }
        String normalizedLabel = normalizeLocalStationLabel(label);
        if (normalizedLabel.length() < 4) return "";
        return "local:" + province + "|" + city + "|" + normalizedLabel;
    }

    private static boolean hasChinese(String value) {
        return value != null && value.matches(".*[\\u4E00-\\u9FFF].*");
    }

    private static boolean hasMeaningfulStationLabel(String value) {
        String normalized = normalizeLocalStationLabel(value);
        return normalized.length() >= 4
                && !normalized.equals("频道")
                && !normalized.equals("直播频道")
                && !normalized.equals("高清频道")
                && !normalized.equals("新闻综合")
                && !normalized.equals("综合频道");
    }

    private static String normalizeLocalStationLabel(String value) {
        if (value == null) return "";
        return value.toUpperCase(Locale.ROOT)
                .replaceAll("(?:超高清|高清|超清|标清|FULLHD|FHD|HD|SD|4K|8K|1080P|1080I|720P|720I|直播)", "")
                .replaceAll("[^A-Z0-9\\u4E00-\\u9FFF]", "");
    }

    /**
     * Reject short or purely numeric IDs: feeds sometimes use generic values
     * such as "1" or "101" for unrelated channels. Keep punctuation because
     * provider namespaces (for example FJTV.FUZHOU) are meaningful.
     */
    static String normalizeTvgId(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (normalized.length() < 4 || !normalized.matches(".*[a-z\\u4e00-\\u9fff].*")) return "";
        return normalized;
    }
}
