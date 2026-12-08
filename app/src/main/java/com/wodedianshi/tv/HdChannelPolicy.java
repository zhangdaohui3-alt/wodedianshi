package com.wodedianshi.tv;

import java.util.Locale;
import java.util.regex.Pattern;

/** Conservative HD membership based on explicit channel metadata, not URL guesses. */
final class HdChannelPolicy {
    private static final Pattern LATIN_QUALITY = Pattern.compile(
        "(?i)(?:^|[^A-Z0-9])(?:FHD|UHD|HD|4K|8K|2160P|1080P|720P)(?:$|[^A-Z0-9])"
        + "|(?<=\\d)(?:FHD|UHD|HD)");
    private HdChannelPolicy() {}

    static boolean matches(String name, String group, String tvgName, String tvgId) {
        String metadata = ((name == null ? "" : name) + " "
            + (group == null ? "" : group) + " "
            + (tvgName == null ? "" : tvgName) + " "
            + (tvgId == null ? "" : tvgId)).toLowerCase(Locale.ROOT);
        if (metadata.contains("高清") || metadata.contains("超清")
                || metadata.contains("2160p") || metadata.contains("1080p")
                || metadata.contains("720p") || metadata.contains("4k")
                || metadata.contains("8k")) return true;
        return LATIN_QUALITY.matcher(metadata).find();
    }
}
