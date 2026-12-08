package com.wodedianshi.domain.channel;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Identifies channels with explicit HD/UHD evidence in playlist metadata or
 * stream labels. Kept in domain-core so classification is deterministic and
 * testable without Android or player dependencies.
 */
public final class HdChannelPolicy {
    private HdChannelPolicy() {}

    private static final Pattern QUALITY_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])(?:8k|4320p|4k|2160p|uhd|1440p|fhd|full[ _-]?hd|1080p|1080i|720p|720i|hd)(?:$|[^a-z0-9])");
    private static final Pattern PIXEL_DIMENSION = Pattern.compile(
            "(?:^|[^0-9])(?:1280x720|1920x1080|2560x1440|3840x2160|7680x4320)(?:$|[^0-9])");
    private static final Pattern BITRATE_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])(?:2300|3000|4000|5000|6000|8000)kbps(?:$|[^a-z0-9])");

    public static boolean isHd(String name, String group, String tvgName,
            String tvgId, String url, Iterable<String> backupUrls) {
        if (hasHdEvidence(join(name, group, tvgName, tvgId))) return true;
        if (hasRouteEvidence(url)) return true;
        if (backupUrls != null) {
            for (String backup : backupUrls) {
                if (hasRouteEvidence(backup)) return true;
            }
        }
        return false;
    }

    private static boolean hasHdEvidence(String value) {
        String normalized = normalize(value);
        if (normalized.isEmpty()) return false;
        if (normalized.contains("高清") || normalized.contains("超清")
                || normalized.contains("超高清")) return true;
        return QUALITY_TOKEN.matcher(normalized).find();
    }

    private static boolean hasRouteEvidence(String route) {
        String value = normalize(route);
        if (value.isEmpty()) return false;
        if (QUALITY_TOKEN.matcher(value).find() || BITRATE_TOKEN.matcher(value).find()
                || PIXEL_DIMENSION.matcher(value).find()) return true;
        return value.contains("master_2300") || value.contains("master_3000")
                || value.contains("master_4000") || value.contains("master_5000")
                || value.contains("master_6000") || value.contains("master_8000");
    }

    private static String join(String... values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value != null && !value.isEmpty()) result.append(' ').append(value);
        }
        return result.toString();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim()
                .replace('：', ':');
    }
}
