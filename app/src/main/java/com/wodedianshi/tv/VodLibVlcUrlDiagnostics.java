package com.wodedianshi.tv;

import java.net.URI;
import java.util.Locale;

/**
 * Safe URL-shape diagnostics for LibVLC failures.
 * Never records hosts, paths, credentials, query strings, or fragments.
 */
final class VodLibVlcUrlDiagnostics {
    private VodLibVlcUrlDiagnostics() { }

    static String describe(String playbackUrl, boolean softwareDecoderAttempt) {
        String scheme = "unknown";
        String suffix = "unknown";
        if (playbackUrl != null && !playbackUrl.trim().isEmpty()) {
            try {
                URI uri = URI.create(playbackUrl.trim());
                if (uri.getScheme() != null) {
                    scheme = uri.getScheme().toLowerCase(Locale.US);
                }
                String path = uri.getRawPath();
                if (path != null) {
                    int slash = path.lastIndexOf('/');
                    int dot = path.lastIndexOf('.');
                    if (dot > slash && dot < path.length() - 1) {
                        String candidate = path.substring(dot + 1).toLowerCase(Locale.US);
                        if (candidate.matches("[a-z0-9]{1,8}")) suffix = candidate;
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Malformed or provider-specific URLs remain safely unknown.
            }
        }
        return "urlScheme=" + scheme
                + " urlSuffix=" + suffix
                + " decoderAttempt=" + (softwareDecoderAttempt ? "software" : "hardware");
    }
}
