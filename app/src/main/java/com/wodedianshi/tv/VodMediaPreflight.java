package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Small bounded preflight for remote VOD candidates.
 *
 * This proves that a candidate currently returns a recognizable media
 * container/playlist payload. It does not claim codec compatibility or
 * successful playback; the playback session must still verify first frame.
 */
public final class VodMediaPreflight {
    private static final int CONNECT_TIMEOUT_MS = 4500;
    private static final int READ_TIMEOUT_MS = 4500;
    private static final int MAX_PREFIX_BYTES = 1024;

    private VodMediaPreflight() {}

    public static boolean probe(String address) {
        return probeWithOrigin(address, false);
    }

    /** CCTV search results are accepted only when the resolved media remains
     * on an official CCTV/CNTV HTTPS host and returns a real media signature. */
    public static boolean probeOfficialCctv(String address) {
        return probeWithOrigin(address, true);
    }

    private static boolean probeWithOrigin(String address, boolean cctv) {
        if (address == null || !(address.startsWith("https://") || (!cctv && address.startsWith("http://")))) {
            return false;
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Range", "bytes=0-" + (MAX_PREFIX_BYTES - 1));
            connection.setRequestProperty("Accept", "video/*,application/vnd.apple.mpegurl,application/x-mpegURL,application/dash+xml,application/octet-stream;q=0.8");
            connection.setRequestProperty("User-Agent", "MyTV-Android/4.0");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_PARTIAL) return false;
            String finalAddress = connection.getURL().toString();
            String host = connection.getURL().getHost().toLowerCase(Locale.ROOT);
            boolean trustedArchive = host.equals("archive.org") || host.endsWith(".archive.org");
            if (cctv ? !isOfficialCctvMediaAddress(finalAddress) : !trustedArchive) return false;
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.ROOT).startsWith("text/html")) return false;
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[256];
                int remaining = MAX_PREFIX_BYTES;
                while (remaining > 0) {
                    int count = input.read(buffer, 0, Math.min(buffer.length, remaining));
                    if (count < 0) break;
                    output.write(buffer, 0, count);
                    remaining -= count;
                }
                return hasRecognizableMediaSignature(output.toByteArray());
            }
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static boolean isOfficialCctvMediaAddress(String address) {
        if (address == null) return false;
        try {
            java.net.URI uri = java.net.URI.create(address);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return host.equals("cntv.cn") || host.endsWith(".cntv.cn")
                    || host.equals("cctv.com") || host.endsWith(".cctv.com")
                    || host.equals("cctv.cn") || host.endsWith(".cctv.cn");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static boolean hasRecognizableMediaSignature(byte[] data) {
        if (data == null || data.length < 4) return false;
        int start = 0;
        if (data.length >= 3 && (data[0] & 0xff) == 0xef
                && (data[1] & 0xff) == 0xbb && (data[2] & 0xff) == 0xbf) start = 3;
        while (start < data.length && (data[start] == ' ' || data[start] == '\n'
                || data[start] == '\r' || data[start] == '\t')) start++;
        if (startsWithAscii(data, start, "#EXTM3U")) return true;
        if (startsWithAsciiIgnoreCase(data, start, "<?xml")
                || startsWithAsciiIgnoreCase(data, start, "<MPD")) return true;
        // ISO base media (MP4/M4V/MOV) brands are carried by the ftyp box.
        int scanEnd = Math.min(data.length - 4, 64);
        for (int i = 4; i <= scanEnd; i++) {
            if (data[i] == 'f' && data[i + 1] == 't'
                    && data[i + 2] == 'y' && data[i + 3] == 'p') return true;
        }
        // Matroska/WebM EBML document header.
        return (data[0] & 0xff) == 0x1a && (data[1] & 0xff) == 0x45
                && (data[2] & 0xff) == 0xdf && (data[3] & 0xff) == 0xa3;
    }

    private static boolean startsWithAscii(byte[] data, int offset, String value) {
        if (offset < 0 || offset + value.length() > data.length) return false;
        for (int i = 0; i < value.length(); i++) if ((data[offset + i] & 0xff) != value.charAt(i)) return false;
        return true;
    }

    private static boolean startsWithAsciiIgnoreCase(byte[] data, int offset, String value) {
        if (offset < 0 || offset + value.length() > data.length) return false;
        for (int i = 0; i < value.length(); i++) {
            if (Character.toLowerCase((char) (data[offset + i] & 0xff)) != Character.toLowerCase(value.charAt(i))) return false;
        }
        return true;
    }
}
