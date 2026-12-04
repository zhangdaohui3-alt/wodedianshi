package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Bounded network preflight for direct VOD media candidates.
 *
 * A successful preflight means the URL currently returns a recognizable media
 * response or playlist. It does not prove device decoder compatibility or
 * sustained playback; those require the real player and first-frame/audio health.
 */
public final class VodMediaPreflightValidator {
    private static final int MAX_PREFIX_BYTES = 128 * 1024;

    private VodMediaPreflightValidator() {}

    public static boolean isReachableMedia(String address) {
        if (address == null || !address.trim().startsWith("https://")) return false;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(2500);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Range", "bytes=0-" + (MAX_PREFIX_BYTES - 1));
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "MyTV/4.0 AndroidTV media-preflight");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK
                    && status != HttpURLConnection.HTTP_PARTIAL) return false;
            String type = connection.getContentType();
            byte[] prefix;
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while (output.size() < MAX_PREFIX_BYTES
                        && (count = input.read(buffer, 0,
                        Math.min(buffer.length, MAX_PREFIX_BYTES - output.size()))) != -1) {
                    output.write(buffer, 0, count);
                    if (isPlausibleMediaResponse(address, type, output.toByteArray())) return true;
                }
                prefix = output.toByteArray();
            }
            return isPlausibleMediaResponse(address, type, prefix);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Pure format check kept public so malformed-response cases can be unit tested. */
    public static boolean isPlausibleMediaResponse(String address, String contentType, byte[] prefix) {
        if (address == null || prefix == null || prefix.length == 0) return false;
        String path = address.toLowerCase(Locale.ROOT);
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (type.contains("text/html") || type.contains("application/json")
                || type.contains("text/plain")) return false;

        if (path.contains(".m3u8") || type.contains("mpegurl")) {
            String playlist = new String(prefix, StandardCharsets.UTF_8).trim();
            return playlist.startsWith("#EXTM3U")
                    && (playlist.contains("#EXTINF:") || playlist.contains("#EXT-X-STREAM-INF:"))
                    && hasPlaylistMediaReference(playlist);
        }
        if (path.contains(".mpd") || type.contains("dash+xml")) {
            String manifest = new String(prefix, StandardCharsets.UTF_8).trim();
            return manifest.contains("<MPD") && manifest.contains("</MPD>");
        }
        if (path.matches(".*\\.(mp4|m4v|mov)(?:[?#].*)?$")
                || type.contains("video/mp4") || type.contains("quicktime")) {
            return hasAsciiAt(prefix, 4, "ftyp");
        }
        if (path.matches(".*\\.(webm|mkv)(?:[?#].*)?$")
                || type.contains("video/webm") || type.contains("matroska")) {
            return prefix.length >= 4 && (prefix[0] & 0xff) == 0x1a
                    && (prefix[1] & 0xff) == 0x45
                    && (prefix[2] & 0xff) == 0xdf
                    && (prefix[3] & 0xff) == 0xa3;
        }
        return false;
    }

    private static boolean hasPlaylistMediaReference(String playlist) {
        String[] lines = playlist.split("\\r?\\n");
        for (String line : lines) {
            String candidate = line.trim();
            if (!candidate.isEmpty() && !candidate.startsWith("#")) return true;
        }
        return false;
    }

    private static boolean hasAsciiAt(byte[] bytes, int offset, String expected) {
        if (bytes.length < offset + expected.length()) return false;
        for (int i = 0; i < expected.length(); i++) {
            if ((bytes[offset + i] & 0xff) != expected.charAt(i)) return false;
        }
        return true;
    }
}
