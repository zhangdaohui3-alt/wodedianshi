package com.wodedianshi.tv;

import java.net.URI;
import java.util.Locale;

/** Identifies a single remote TVBox/config URL without confusing pasted source batches or playlists. */
public final class VodSourceImportUrlPolicy {
    private VodSourceImportUrlPolicy() {}

    public static boolean shouldFetchRemoteConfig(String value) {
        if (value == null) return false;
        String raw = value.trim();
        if (raw.isEmpty() || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0
                || raw.indexOf(',') >= 0 || raw.indexOf(';') >= 0
                || raw.matches(".*\\s+.*")) return false;
        try {
            URI uri = URI.create(raw);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) return false;
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            return !path.endsWith(".m3u") && !path.endsWith(".m3u8");
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
