package com.wodedianshi.domain.channel;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Identifies channels advertised as HD/UHD from explicit playlist metadata or
 * resolution-qualified stream labels. A bitrate label alone is not resolution
 * evidence, and URL hints do not claim that a device has decoded the stream.
 * Kept in domain-core so classification is deterministic and testable without
 * Android or player dependencies.
 */
public final class HdChannelPolicy {
    private HdChannelPolicy() {}

    private static final Pattern METADATA_QUALITY_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])(?:8k|4320p|4k|2160p|uhd|1440p|fhd|full[ _-]?hd|1080p|1080i|720p|720i|hd)(?:$|[^a-z0-9])");
    // A bare "hd" URL segment is too ambiguous to classify a channel. Keep
    // concrete resolution labels only for route-based advertised capability.
    private static final Pattern ROUTE_RESOLUTION_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])(?:8k|4320p|4k|2160p|uhd|1440p|fhd|full[ _-]?hd|1080p|1080i|720p|720i)(?:$|[^a-z0-9])");
    private static final Pattern PIXEL_DIMENSION = Pattern.compile(
            "(?:^|[^0-9])(?:1280x720|1920x1080|2560x1440|3840x2160|7680x4320)(?:$|[^0-9])");

    /**
     * Returns whether the channel is advertised/capable of HD by explicit
     * metadata or at least one resolution-qualified route. Backup routes are
     * considered because a channel remains HD-capable when its preferred route
     * is temporarily SD. This is not a device-verified playback guarantee.
     */
    public static boolean isHd(String name, String group, String tvgName,
            String tvgId, String url, Iterable<String> backupUrls) {
        if (hasMetadataEvidence(join(name, group, tvgName, tvgId))) return true;
        if (hasRouteEvidence(url)) return true;
        if (backupUrls != null) {
            for (String backup : backupUrls) {
                if (hasRouteEvidence(backup)) return true;
            }
        }
        return false;
    }

    private static boolean hasMetadataEvidence(String value) {
        String normalized = normalize(value);
        if (normalized.isEmpty()) return false;
        if (normalized.contains("高清") || normalized.contains("超清")
                || normalized.contains("超高清")) return true;
        return METADATA_QUALITY_TOKEN.matcher(normalized).find();
    }

    private static boolean hasRouteEvidence(String route) {
        String value = normalize(route);
        if (value.isEmpty()) return false;
        return ROUTE_RESOLUTION_TOKEN.matcher(value).find()
                || PIXEL_DIMENSION.matcher(value).find();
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
