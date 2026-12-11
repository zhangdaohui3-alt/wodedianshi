package com.wodedianshi.tv;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Independent CCTV/央视频 historical-timeshift adapter.
 *
 * <p>The JCE request is isolated from Migu: it accepts an explicit CCTV pid/sid
 * pair and returns a provider-issued HLS URL. It does not infer identifiers
 * from a channel name and does not claim that a programme is available.</p>
 */
public final class YangshipinReplayUrlResolver {
    private static final String API = "https://jacc.ysp.cctv.cn";
    private static final String APP_ID = "1200013";
    private static final int QMF_APP_ID = 10012;
    private static final int QMF_PLATFORM = 1;
    private static final int BIZ_ID = 0;
    private static final String VERSION_NAME = "3.2.7.26212";
    private static final String VERSION_CODE = "302070";
    private static final String CHANNEL_ID = "10070";
    private static final int COMMAND = 25312;
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final long RESOLUTION_TIMEOUT_SECONDS = 20L;

    private YangshipinReplayUrlResolver() {}

    /** Call from a worker thread. Times are Unix milliseconds. */
    public static String resolveReplayUrl(String pid, String sid,
            long startMillis, long endMillis, String stream) {
        String mediaUrl = resolveReplayUrl(pid, sid, startMillis, endMillis, stream,
                new HttpReplayTransport(), (int) (System.currentTimeMillis() & 0x7fffffffL),
                UUID.randomUUID().toString().replace("-", ""));
        // A syntactically valid provider URL is not enough: reject expired CDN
        // endpoints and HTML challenge pages before advertising a replay route.
        return verifyHlsPlaylist(mediaUrl) ? mediaUrl : "";
    }

    /** Production entry point for a known CCTV channel key; call from a worker thread. */
    public static String resolveReplayUrlForChannel(String channelKey,
            long startMillis, long endMillis) {
        YangshipinReplayChannelPolicy.Identity identity =
                YangshipinReplayChannelPolicy.forChannelKey(channelKey);
        if (identity == null) return "";
        return resolveReplayUrl(identity.pid, identity.sid, startMillis, endMillis,
                identity.stream);
    }

    /** Resolves the explicit CCTV channel mapping and programme window in one call. */
    static String resolveReplayUrlForChannel(String channelKey, long startMillis,
            long endMillis, ReplayTransport transport, int requestId, String guid) {
        YangshipinReplayChannelPolicy.Identity identity =
                YangshipinReplayChannelPolicy.forChannelKey(channelKey);
        if (identity == null) return "";
        return resolveReplayUrl(identity.pid, identity.sid, startMillis, endMillis,
                identity.stream, transport, requestId, guid);
    }

    /** Injectable transport keeps the provider protocol testable without China-network access. */
    interface ReplayTransport {
        byte[] post(byte[] packet) throws Exception;
    }

    static String resolveReplayUrl(String pid, String sid, long startMillis,
            long endMillis, String stream, ReplayTransport transport,
            int requestId, String guid) {
        if (!validIdentity(pid, sid) || startMillis <= 0L || endMillis <= startMillis
                || empty(stream) || transport == null) return "";
        try {
            byte[] packet = buildRequestPacket(pid, sid, startMillis, endMillis,
                    stream, requestId, guid);
            String mediaUrl = parseResponseUrl(transport.post(packet));
            return isSafeHlsUrl(mediaUrl) ? mediaUrl : "";
        } catch (Exception failure) {
            android.util.Log.w("MyTVReplay", "Yangshipin timeshift failed: "
                    + failure.getClass().getSimpleName());
            return "";
        }
    }

    private static final class HttpReplayTransport implements ReplayTransport {
        @Override public byte[] post(byte[] packet) throws Exception {
            HttpURLConnection connection = null;
            try {
                final long deadlineNanos = System.nanoTime()
                    + java.util.concurrent.TimeUnit.SECONDS.toNanos(RESOLUTION_TIMEOUT_SECONDS);
                connection = (HttpURLConnection) new URL(API).openConnection();
                connection.setRequestMethod("POST");
                int initialBudget = remainingTimeoutMillis(deadlineNanos);
                if (initialBudget <= 0) throw new java.net.SocketTimeoutException("Yangshipin replay deadline exceeded");
                connection.setConnectTimeout(Math.min(CONNECT_TIMEOUT_MS, initialBudget));
                connection.setReadTimeout(Math.min(READ_TIMEOUT_MS, initialBudget));
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/octet-stream");
                connection.setRequestProperty("Accept", "application/octet-stream");
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(packet);
                }
                // Connection setup and request upload consume the same overall
                // deadline. Recompute the response wait instead of granting a
                // fresh full read timeout after those earlier stages.
                int responseBudget = remainingTimeoutMillis(deadlineNanos);
                if (responseBudget <= 0)
                    throw new java.net.SocketTimeoutException("Yangshipin replay deadline exceeded");
                connection.setReadTimeout(Math.min(READ_TIMEOUT_MS, responseBudget));
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) {
                    throw new java.io.IOException("Yangshipin HTTP " + status);
                }
                try (InputStream input = connection.getInputStream()) {
                    return readBounded(input, deadlineNanos);
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }

    /**
     * Performs bounded playlist and first-segment checks before handing the URL
     * to the player. This confirms one media response, not sustained playback.
     * Redirects are deliberately not followed so signed HTTPS URLs cannot silently
     * downgrade to cleartext or an unrelated host.
     */
    static boolean verifyHlsPlaylist(String mediaUrl) {
        if (!isSafeHlsUrl(mediaUrl)) return false;
        HttpURLConnection connection = null;
        final long deadlineNanos = System.nanoTime()
                + java.util.concurrent.TimeUnit.SECONDS.toNanos(8L);
        try {
            connection = (HttpURLConnection) new URL(mediaUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            int budget = remainingTimeoutMillis(deadlineNanos);
            if (budget <= 0) return false;
            connection.setConnectTimeout(Math.min(4000, budget));
            connection.setReadTimeout(Math.min(2500, budget));
            connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl,application/x-mpegURL,*/*");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) return false;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream prefix = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                while (prefix.size() < 8192) {
                    throwIfDeadlineExceeded(deadlineNanos);
                    int count = input.read(buffer, 0,
                            Math.min(buffer.length, 8192 - prefix.size()));
                    if (count < 0) break;
                    if (count == 0) break;
                    prefix.write(buffer, 0, count);
                }
                byte[] playlist = prefix.toByteArray();
                if (!hasHlsPlaylistResource(playlist)) return false;
                String firstResource = firstPlaylistResource(playlist);
                if (empty(firstResource)) return false;
                URL resourceUrl = new URL(new URL(mediaUrl), firstResource);
                if (!isSameSecureOrigin(new URL(mediaUrl), resourceUrl)) return false;
                if (resourceUrl.getPath() != null
                        && resourceUrl.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
                    byte[] variant = readSmallHlsResource(resourceUrl, deadlineNanos, 8192);
                    if (variant == null || !hasHlsPlaylistResource(variant)) return false;
                    String segment = firstPlaylistResource(variant);
                    if (empty(segment)) return false;
                    URL segmentUrl = new URL(resourceUrl, segment);
                    if (!isSameSecureOrigin(new URL(mediaUrl), segmentUrl)
                            || (segmentUrl.getPath() != null
                            && segmentUrl.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8"))) return false;
                    return probeFirstSegment(segmentUrl, deadlineNanos);
                }
                return probeFirstSegment(resourceUrl, deadlineNanos);
            }
        } catch (Exception unavailable) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] readSmallHlsResource(URL url, long deadlineNanos, int maxBytes)
            throws Exception {
        HttpURLConnection connection = null;
        try {
            throwIfDeadlineExceeded(deadlineNanos);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            int budget = remainingTimeoutMillis(deadlineNanos);
            if (budget <= 0) return null;
            connection.setConnectTimeout(Math.min(2500, budget));
            connection.setReadTimeout(Math.min(2000, budget));
            connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl,application/x-mpegURL,*/*");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                while (output.size() < maxBytes) {
                    throwIfDeadlineExceeded(deadlineNanos);
                    int count = input.read(buffer, 0, Math.min(buffer.length, maxBytes - output.size()));
                    if (count <= 0) break;
                    output.write(buffer, 0, count);
                }
                return output.toByteArray();
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean probeFirstSegment(URL url, long deadlineNanos) throws Exception {
        HttpURLConnection connection = null;
        try {
            throwIfDeadlineExceeded(deadlineNanos);
            int budget = remainingTimeoutMillis(deadlineNanos);
            if (budget <= 0) return false;
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(Math.min(2500, budget));
            connection.setReadTimeout(Math.min(2000, budget));
            connection.setRequestProperty("Range", "bytes=0-1023");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_PARTIAL) return false;
            try (InputStream input = connection.getInputStream()) {
                throwIfDeadlineExceeded(deadlineNanos);
                return input.read() >= 0;
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String firstPlaylistResource(byte[] playlist) {
        if (playlist == null || !MiguReplayUrlResolver.isHlsPlaylistPrefix(playlist)) return "";
        String text = new String(playlist, StandardCharsets.UTF_8).replace("\r", "");
        String[] lines = text.split("\n");

        // Prefer a declared video variant in master playlists. Audio renditions
        // may appear before video variants and must not win the preflight probe.
        boolean expectVariantUri = false;
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                expectVariantUri = true;
                continue;
            }
            if (expectVariantUri && !line.startsWith("#")) return line;
            if (expectVariantUri && line.startsWith("#")) expectVariantUri = false;
        }

        // For media playlists, probe the first actual segment before any optional
        // audio rendition URI. This avoids mistaking a healthy audio playlist for
        // a healthy video route when the video segment list is broken.
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (!line.isEmpty() && !line.startsWith("#")) return line;
        }

        // A rendition-only master has no variant or media URI; use its audio
        // rendition as a last-resort availability signal rather than returning empty.
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (!line.startsWith("#EXT-X-MEDIA:")) continue;
            int uri = line.indexOf("URI=\"");
            if (uri < 0) continue;
            int start = uri + 5;
            int end = line.indexOf('"', start);
            if (end > start) return line.substring(start, end);
        }
        return "";
    }

    static boolean isSameSecureOrigin(URL base, URL resource) {
        return base != null && resource != null
                && "https".equalsIgnoreCase(base.getProtocol())
                && "https".equalsIgnoreCase(resource.getProtocol())
                && base.getHost() != null && resource.getHost() != null
                && base.getHost().equalsIgnoreCase(resource.getHost())
                && effectivePort(base) == effectivePort(resource)
                && resource.getUserInfo() == null;
    }

    private static int effectivePort(URL url) {
        return url.getPort() == -1 ? 443 : url.getPort();
    }

    /** Reject truncated/empty manifests that advertise no playlist or media resource. */
    static boolean hasHlsPlaylistResource(byte[] prefix) {
        if (prefix == null || prefix.length == 0
                || !MiguReplayUrlResolver.isHlsPlaylistPrefix(prefix)) return false;
        String text = new String(prefix, StandardCharsets.UTF_8);
        String[] lines = text.replace("\r", "").split("\n");
        boolean expectVariantUri = false;
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                expectVariantUri = true;
                continue;
            }
            if (line.startsWith("#")) {
                // URI attributes on rendition and I-frame declarations are valid
                // resources in a master playlist; no arbitrary tag text is accepted.
                if (line.startsWith("#EXT-X-MEDIA:") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF:")) {
                    int uri = line.indexOf("URI=\"");
                    if (uri >= 0 && line.indexOf('"', uri + 5) > uri + 5) return true;
                }
                continue;
            }
            // A non-comment line is a media segment URI or the variant URI
            // immediately following EXT-X-STREAM-INF.
            if (expectVariantUri || !line.startsWith("#")) return true;
        }
        return false;
    }

    static boolean validIdentity(String pid, String sid) {
        return pid != null && pid.matches("[0-9]{5,20}")
                && sid != null && sid.matches("[0-9]{5,20}");
    }

    static byte[] encodeReplayBody(String pid, String sid, long startMillis,
            long endMillis, String stream) {
        if (!validIdentity(pid, sid) || startMillis <= 0L || endMillis <= startMillis
                || empty(stream)) throw new IllegalArgumentException("invalid replay identity/window");
        TarsWriter writer = new TarsWriter();
        writer.string(pid, 0);
        writer.string(sid, 1);
        // The JCE contract uses Unix seconds, while the app's EPG model stores milliseconds.
        writer.longValue(startMillis / 1000L, 2);
        writer.longValue(endMillis / 1000L, 3);
        writer.string(stream, 4);
        return writer.bytes();
    }

    static byte[] buildRequestPacket(String pid, String sid, long startMillis,
            long endMillis, String stream, int requestId, String guid) throws Exception {
        if (guid == null || !guid.matches("[0-9a-fA-F]{32}"))
            throw new IllegalArgumentException("invalid guid");
        byte[] body = encodeReplayBody(pid, sid, startMillis, endMillis, stream);
        TarsWriter envelope = new TarsWriter();
        envelope.struct(w -> {
            w.intValue(requestId, 0);
            w.intValue(COMMAND, 1);
            w.struct(q -> writeQua(q, guid), 2);
            w.string(APP_ID, 3);
            w.string(guid, 4);
            w.listEmpty(5);
            w.structEmpty(6);
            w.listEmpty(7);
            w.intValue(0, 8);
            w.intValue(0, 9);
            w.intValue(0, 10);
        }, 0);
        envelope.bytesValue(body, 1);
        byte[] requestCommand = envelope.bytes();

        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        inner.write(38);
        writeInt(inner, requestCommand.length + 17);
        inner.write(1);
        inner.write(new byte[10]);
        inner.write(requestCommand);
        inner.write(40);
        byte[] innerBytes = inner.toByteArray();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(innerBytes);
        }
        byte[] zipped = compressed.toByteArray();

        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        packet.write(19);
        writeInt(packet, 0); // patched with total packet length below
        writeShort(packet, 2);
        writeShort(packet, 65281);
        writeShort(packet, COMMAND);
        writeShort(packet, 0);
        writeLong(packet, requestId & 0xffffffffL);
        writeInt(packet, 531);
        writeInt(packet, QMF_APP_ID);
        writeLong(packet, BIZ_ID);
        packet.write(guid.getBytes(StandardCharsets.US_ASCII));
        packet.write(QMF_PLATFORM);
        writeInt(packet, Integer.parseInt(VERSION_CODE));
        packet.write(new byte[6]);
        packet.write(0);
        writeShort(packet, 0);
        writeShort(packet, 0);
        writeInt(packet, innerBytes.length);
        packet.write(zipped);
        packet.write(3);
        byte[] result = packet.toByteArray();
        ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN).putInt(1, result.length);
        return result;
    }

    private static void writeQua(TarsWriter w, String guid) {
        w.string(VERSION_NAME, 0);
        w.string(VERSION_CODE, 1);
        w.intValue(1080, 2);
        w.intValue(2400, 3);
        w.intValue(3, 4);
        w.string("12", 5);
        w.intValue(1, 6);
        w.intValue(1, 7);
        w.intValue(420, 8);
        w.string(CHANNEL_ID, 9);
        for (int tag = 10; tag < 15; tag++) w.string("", tag);
        w.struct(q -> {
            q.intValue(0, 0);
            q.byteValue(0, 1);
            q.string("", 2);
        }, 15);
        w.string("", 16);
        w.string("", 17);
        w.string("", 18);
        w.struct(q -> {
            q.intValue(0, 0);
            q.floatValue(0, 1);
            q.floatValue(0, 2);
            q.doubleValue(0, 3);
        }, 19);
        w.string(guid.substring(0, 16), 20);
        w.string("Pixel 6", 21);
        w.intValue(1, 22);
        for (int tag = 23; tag < 27; tag++) w.intValue(0, tag);
        w.string("", 27);
        w.string("", 28);
        w.string(guid, 29);
    }

    /** Parses the outer JCE packet and returns response struct tag 2 (media URL). */
    static String parseResponseUrl(byte[] packet) throws Exception {
        if (packet == null || packet.length < 91 || packet[0] != 19
                || packet[packet.length - 1] != 3) return "";
        int declaredLength = ByteBuffer.wrap(packet, 1, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        if (declaredLength != packet.length) return "";
        int flags = ByteBuffer.wrap(packet, 21, 4).order(ByteOrder.BIG_ENDIAN).getInt();
        int payloadLength = packet.length - 90;
        if (payloadLength <= 0 || payloadLength > MAX_RESPONSE_BYTES) return "";
        byte[] payload = new byte[payloadLength];
        System.arraycopy(packet, 89, payload, 0, payloadLength);
        if ((flags & 2) != 0) payload = gunzip(payload);
        if (payload.length < 18 || payload[0] != 38 || payload[payload.length - 1] != 40)
            return "";
        byte[] responseStruct = new byte[payload.length - 17];
        System.arraycopy(payload, 16, responseStruct, 0, responseStruct.length);
        Map<Integer, Object> envelope = new TarsReader(responseStruct).readStruct();
        Object responseBody = envelope.get(1);
        if (!(responseBody instanceof byte[])) return "";
        Map<Integer, Object> fields = new TarsReader((byte[]) responseBody).readStruct();
        Object error = fields.get(0);
        if (!(error instanceof Number) || ((Number) error).intValue() != 0) return "";
        Object url = fields.get(2);
        return url instanceof String ? ((String) url).trim() : "";
    }

    static boolean isSafeHlsUrl(String value) {
        if (empty(value)) return false;
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            String host = uri.getHost();
            return uri.isAbsolute() && host != null && !host.trim().isEmpty()
                    && uri.getUserInfo() == null
                    && uri.getFragment() == null
                    && (port == -1 || port == 80 || port == 443)
                    && !host.equalsIgnoreCase("localhost")
                    // The provider has been observed returning this retired replay CDN host.
                    // A syntactically valid HLS URL on it is not a playable replay route.
                    && !host.equalsIgnoreCase("liverecord.video.cloud.cctv.com")
                    && !host.endsWith(".localhost")
                    && !host.endsWith(".local")
                    && "https".equalsIgnoreCase(scheme)
                    && path.endsWith(".m3u8");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static void throwIfDeadlineExceeded(long deadlineNanos) throws java.net.SocketTimeoutException {
        if (deadlineNanos - System.nanoTime() <= 0L) {
            throw new java.net.SocketTimeoutException("Yangshipin replay deadline exceeded");
        }
    }

    static int remainingTimeoutMillis(long deadlineNanos) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0L) return 0;
        long millis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remainingNanos);
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, millis));
    }

    private static byte[] readBounded(InputStream input, long deadlineNanos) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count, total = 0;
        while (true) {
            throwIfDeadlineExceeded(deadlineNanos);
            count = input.read(buffer);
            if (count == -1) break;
            total += count;
            if (total > MAX_RESPONSE_BYTES) throw new java.io.IOException("response too large");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    static byte[] gunzip(byte[] input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(input))) {
            byte[] buffer = new byte[4096];
            int count, total = 0;
            while ((count = gzip.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE_BYTES)
                    throw new java.io.IOException("decompressed response too large");
                output.write(buffer, 0, count);
            }
        }
        return output.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write((value >>> 8) & 255);
        out.write(value & 255);
    }
    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 255);
        out.write((value >>> 16) & 255);
        out.write((value >>> 8) & 255);
        out.write(value & 255);
    }
    private static void writeLong(ByteArrayOutputStream out, long value) {
        for (int shift = 56; shift >= 0; shift -= 8) out.write((int) (value >>> shift) & 255);
    }
    private static boolean empty(String value) { return value == null || value.trim().isEmpty(); }

    private interface StructWriter { void write(TarsWriter writer); }

    private static final class TarsWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private void head(int type, int tag) {
            if (tag < 15) out.write((tag << 4) | (type & 15));
            else { out.write(240 | (type & 15)); out.write(tag); }
        }
        void byteValue(int value, int tag) {
            if (value == 0) head(12, tag);
            else { head(0, tag); out.write(value & 255); }
        }
        void intValue(int value, int tag) {
            if (value == 0) { head(12, tag); return; }
            if (value >= -128 && value <= 127) { byteValue(value, tag); return; }
            if (value >= -32768 && value <= 32767) {
                head(1, tag); writeShort(out, value);
            } else { head(2, tag); writeInt(out, value); }
        }
        void longValue(long value, int tag) {
            if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                intValue((int) value, tag);
            } else { head(3, tag); writeLong(out, value); }
        }
        void floatValue(float value, int tag) {
            head(4, tag);
            writeInt(out, Float.floatToIntBits(value));
        }
        void doubleValue(double value, int tag) {
            head(5, tag);
            writeLong(out, Double.doubleToLongBits(value));
        }
        void string(String value, int tag) {
            if (value == null) return;
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 255) {
                head(7, tag); writeInt(out, bytes.length);
            } else {
                head(6, tag); out.write(bytes.length);
            }
            out.write(bytes, 0, bytes.length);
        }
        void bytesValue(byte[] value, int tag) {
            head(13, tag);
            head(0, 0);
            intValue(value.length, 0);
            out.write(value, 0, value.length);
        }
        void struct(StructWriter writer, int tag) {
            head(10, tag); writer.write(this); head(11, 0);
        }
        void structEmpty(int tag) { struct(w -> {}, tag); }
        void listEmpty(int tag) { head(9, tag); intValue(0, 0); }
        byte[] bytes() { return out.toByteArray(); }
    }

    private static final class TarsReader {
        private final byte[] data;
        private int position;
        TarsReader(byte[] data) { this.data = data; }
        Map<Integer, Object> readStruct() throws Exception {
            Map<Integer, Object> values = new HashMap<>();
            while (position < data.length) {
                Head head = readHead();
                if (head.type == 11) break;
                values.put(head.tag, readValue(head.type));
            }
            return values;
        }
        private Object readValue(int type) throws Exception {
            switch (type) {
                case 0: return (int) (byte) readUnsignedByte();
                case 1: return (int) (short) readUnsignedShort();
                case 2: return readInt();
                case 3: return readLong();
                case 4: return Float.intBitsToFloat(readInt());
                case 5: return Double.longBitsToDouble(readLong());
                case 6: return new String(readBytes(readUnsignedByte()), StandardCharsets.UTF_8);
                case 7: return new String(readBytes(readInt()), StandardCharsets.UTF_8);
                case 8: {
                    int size = readIntValue();
                    for (int i = 0; i < size; i++) { skipValue(); skipValue(); }
                    return null;
                }
                case 9: {
                    int size = readIntValue();
                    for (int i = 0; i < size; i++) skipValue();
                    return null;
                }
                case 10: readStruct(); return null;
                case 11: return null;
                case 12: return 0;
                case 13: {
                    Head sub = readHead();
                    int size = readIntValue();
                    return readBytes(size);
                }
                default: throw new IllegalArgumentException("unsupported Tars type " + type);
            }
        }
        private void skipValue() throws Exception {
            Head head = readHead();
            readValue(head.type);
        }
        private int readIntValue() throws Exception {
            Head head = readHead();
            Object value = readValue(head.type);
            return ((Number) value).intValue();
        }
        private Head readHead() throws Exception {
            int value = readUnsignedByte();
            int tag = (value >>> 4) & 15;
            if (tag == 15) tag = readUnsignedByte();
            return new Head(value & 15, tag);
        }
        private int readUnsignedByte() throws Exception {
            require(1); return data[position++] & 255;
        }
        private int readUnsignedShort() throws Exception {
            return (readUnsignedByte() << 8) | readUnsignedByte();
        }
        private int readInt() throws Exception {
            return (readUnsignedByte() << 24) | (readUnsignedByte() << 16)
                    | (readUnsignedByte() << 8) | readUnsignedByte();
        }
        private long readLong() throws Exception {
            long value = 0L;
            for (int i = 0; i < 8; i++) value = (value << 8) | readUnsignedByte();
            return value;
        }
        private byte[] readBytes(int length) throws Exception {
            if (length < 0) throw new IllegalArgumentException("negative Tars length");
            require(length);
            byte[] result = new byte[length];
            System.arraycopy(data, position, result, 0, length);
            position += length;
            return result;
        }
        private void require(int length) {
            if (length > data.length - position) throw new IllegalArgumentException("truncated Tars value");
        }
        private static final class Head {
            final int type, tag;
            Head(int type, int tag) { this.type = type; this.tag = tag; }
        }
    }
}
