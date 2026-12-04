package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.util.Locale;

/**
 * Bounded preflight for publicly reachable VOD candidates.
 *
 * A recognizable media payload is only a discovery filter. It does not prove
 * codec compatibility or successful playback; the playback session must still
 * verify first frame and sustained health before the item becomes visible.
 */
public final class VodMediaPreflight {
    private static final int CONNECT_TIMEOUT_MS = 4500;
    private static final int READ_TIMEOUT_MS = 4500;
    private static final int MAX_PREFIX_BYTES = 1024;
    private static final int MAX_REDIRECTS = 4;

    private VodMediaPreflight() {}

    /** Accepts public HTTP(S) hosts; source reputation is not an allowlist. */
    public static boolean probe(String address) {
        return probeWithOrigin(address, false);
    }

    /** CCTV results additionally remain on official CCTV/CNTV HTTPS hosts. */
    public static boolean probeOfficialCctv(String address) {
        return probeWithOrigin(address, true);
    }

    private static boolean probeWithOrigin(String address, boolean cctv) {
        if (address == null) return false;
        HttpURLConnection connection = null;
        try {
            URL current = new URL(address);
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                String currentAddress = current.toString();
                if (!isSafePublicHttpAddress(currentAddress)
                        || (cctv && !isOfficialCctvMediaAddress(currentAddress))) return false;
                connection = (HttpURLConnection) current.openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setRequestProperty("Range", "bytes=0-" + (MAX_PREFIX_BYTES - 1));
                connection.setRequestProperty("Accept", "video/*,application/vnd.apple.mpegurl,application/x-mpegURL,application/dash+xml,application/octet-stream;q=0.8");
                connection.setRequestProperty("User-Agent", "MyTV-Android/4.0");
                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_MOVED_PERM
                        || status == HttpURLConnection.HTTP_MOVED_TEMP
                        || status == HttpURLConnection.HTTP_SEE_OTHER
                        || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    connection = null;
                    if (location == null || hop == MAX_REDIRECTS) return false;
                    current = new URL(current, location);
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK
                        && status != HttpURLConnection.HTTP_PARTIAL) return false;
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
            }
            return false;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Rejects local/private destinations and unsafe schemes before every request
     * and redirect. All DNS answers must be globally routable to reduce SSRF risk.
     */
    public static boolean isSafePublicHttpAddress(String address) {
        if (address == null) return false;
        try {
            URI uri = URI.create(address);
            String scheme = uri.getScheme();
            if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || uri.getUserInfo() != null || uri.getHost() == null) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (host.equals("localhost") || host.endsWith(".localhost")
                    || host.endsWith(".local") || host.endsWith(".internal")) return false;
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) return false;
            for (InetAddress ip : addresses) {
                if (ip.isAnyLocalAddress() || ip.isLoopbackAddress()
                        || ip.isLinkLocalAddress() || ip.isSiteLocalAddress()
                        || ip.isMulticastAddress() || isReservedIpv4(ip.getAddress())) return false;
                byte[] raw = ip.getAddress();
                // IPv6 unique-local fc00::/7 is not covered consistently by all runtimes.
                if (raw.length == 16 && (raw[0] & 0xfe) == 0xfc) return false;
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isReservedIpv4(byte[] ip) {
        if (ip == null || ip.length != 4) return false;
        int a = ip[0] & 0xff, b = ip[1] & 0xff;
        return a == 0 || a == 10 || a == 127 || a >= 224
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 198 && (b == 18 || b == 19));
    }

    public static boolean isOfficialCctvMediaAddress(String address) {
        if (address == null) return false;
        try {
            URI uri = URI.create(address);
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
        int scanEnd = Math.min(data.length - 4, 64);
        for (int i = 4; i <= scanEnd; i++) {
            if (data[i] == 'f' && data[i + 1] == 't'
                    && data[i + 2] == 'y' && data[i + 3] == 'p') return true;
        }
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
