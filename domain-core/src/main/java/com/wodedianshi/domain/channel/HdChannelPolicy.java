package com.wodedianshi.domain.channel;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Conservative HD-candidate classification.
 *
 * Playlist names and URL labels are claims, not proof of rendered resolution.
 * We accept explicit channel metadata or an explicit 720p+ route marker, but
 * never infer HD from an EPG identifier, host name, or bitrate alone.
 */
public final class HdChannelPolicy {
    private HdChannelPolicy() {}

    private static final Pattern QUALITY_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])(?:8k|4320p|4k|2160p|uhd|1440p|fhd|full[ _-]?hd|1080p|1080i|720p|720i)(?:$|[^a-z0-9])");
    private static final Pattern METADATA_HD_TOKEN = Pattern.compile(
            "(?:^|[^a-z0-9])hd(?:$|[^a-z0-9])");
    private static final Pattern PIXEL_DIMENSION = Pattern.compile(
            "(?:^|[^0-9])(?:1280x720|1920x1080|2560x1440|3840x2160|7680x4320)(?:$|[^0-9])");

    public static boolean isHd(String name, String group, String tvgName,
            String tvgId, String url, Iterable<String> backupUrls) {
        // tvgId is an identifier, not a quality field. Feeds frequently append
        // arbitrary @HD suffixes to IDs, so it must never promote a channel.
        if (hasMetadataEvidence(join(name, group, tvgName))) return true;
        if (hasRouteEvidence(url)) return true;
        if (backupUrls != null) {
            for (String backup : backupUrls) {
                if (hasRouteEvidence(backup)) return true;
            }
        }
        return false;
    }

    /** True only for an observed video rendition meeting the 720p HD floor.
     * Callers must supply dimensions tied to the exact source URL being played. */
    public static boolean isMeasuredHd(int width,int height) {
        return width>=1280 && height>=720;
    }

    private static boolean hasMetadataEvidence(String value) {
        String normalized = normalize(value);
        if (normalized.isEmpty()) return false;
        if (normalized.contains("高清") || normalized.contains("超清")) return true;
        return QUALITY_TOKEN.matcher(normalized).find()
                || METADATA_HD_TOKEN.matcher(normalized).find();
    }

    private static boolean hasRouteEvidence(String route) {
        String value = routeMetadata(route);
        if (value.isEmpty()) return false;
        // Generic "hd" path fragments and bitrate-only labels are not enough.
        // Require an explicit resolution/format token or pixel dimensions.
        return QUALITY_TOKEN.matcher(value).find()
                || PIXEL_DIMENSION.matcher(value).find();
    }

    private static String routeMetadata(String route) {
        if (route == null || route.trim().isEmpty()) return "";
        try {
            URI uri = new URI(route.trim());
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            String query = uri.getRawQuery() == null ? "" : uri.getRawQuery();
            return normalize(path + " " + query);
        } catch (URISyntaxException invalid) {
            // For non-standard but otherwise usable playlist URLs, strip the
            // authority before looking at path/query markers.
            String value = route.trim();
            int scheme = value.indexOf("://");
            if (scheme >= 0) {
                int start = value.indexOf('/', scheme + 3);
                int query = value.indexOf('?', scheme + 3);
                int cut = start < 0 ? query : query < 0 ? start : Math.min(start, query);
                value = cut < 0 ? "" : value.substring(cut);
            }
            return normalize(value);
        }
    }

    private static String join(String... values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value != null && !value.isEmpty()) result.append(' ').append(value);
        }
        return result.toString();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replace('：', ':');
    }
}
