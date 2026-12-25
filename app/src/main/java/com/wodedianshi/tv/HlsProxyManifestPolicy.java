package com.wodedianshi.tv;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rewrites HLS resource references so every manifest child is fetched through its Spider session. */
final class HlsProxyManifestPolicy {
    static final int MAX_MANIFEST_BYTES = 1024 * 1024;
    private static final Pattern URI_ATTRIBUTE =
            Pattern.compile("(?i)(URI\\s*=\\s*)([\"'])(.*?)\\2");

    private HlsProxyManifestPolicy() {}

    static boolean isManifest(String contentType, String mediaUrl) {
        String type = contentType == null ? "" : contentType.toLowerCase(java.util.Locale.ROOT);
        if (type.contains("mpegurl")) return true;
        if (mediaUrl == null) return false;
        String path = mediaUrl;
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        int fragment = path.indexOf('#');
        if (fragment >= 0) path = path.substring(0, fragment);
        return path.toLowerCase(java.util.Locale.ROOT).endsWith(".m3u8");
    }

    static byte[] rewrite(byte[] source, String baseUrl, String proxyBaseUrl) {
        if (source == null || source.length == 0 || baseUrl == null || proxyBaseUrl == null)
            return source == null ? new byte[0] : source;
        String text = new String(source, StandardCharsets.UTF_8);
        String[] lines = text.split("\\n", -1);
        StringBuilder output = new StringBuilder(text.length() + 128);
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String rewritten = line;
            if (line.trim().startsWith("#")) {
                Matcher matcher = URI_ATTRIBUTE.matcher(line);
                StringBuffer buffer = new StringBuffer();
                while (matcher.find()) {
                    String replacement = proxyResource(matcher.group(3), baseUrl, proxyBaseUrl);
                    if (!replacement.equals(matcher.group(3))) changed = true;
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement(
                            matcher.group(1) + matcher.group(2) + replacement + matcher.group(2)));
                }
                matcher.appendTail(buffer);
                rewritten = buffer.toString();
            } else if (!line.trim().isEmpty()) {
                int start = 0, end = line.length();
                while (start < end && Character.isWhitespace(line.charAt(start))) start++;
                while (end > start && Character.isWhitespace(line.charAt(end - 1))) end--;
                String value = line.substring(start, end);
                String replacement = proxyResource(value, baseUrl, proxyBaseUrl);
                if (!replacement.equals(value)) {
                    rewritten = line.substring(0, start) + replacement + line.substring(end);
                    changed = true;
                }
            }
            output.append(rewritten);
            if (i < lines.length - 1) output.append('\n');
        }
        return changed ? output.toString().getBytes(StandardCharsets.UTF_8) : source;
    }

    private static String proxyResource(String reference, String baseUrl, String proxyBaseUrl) {
        if (reference == null || reference.trim().isEmpty()) return reference == null ? "" : reference;
        try {
            URI resolved = new URI(baseUrl).resolve(new URI(reference.trim()));
            String scheme = resolved.getScheme();
            if (scheme == null || !("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme)) || resolved.getHost() == null)
                return reference;
            return proxyBaseUrl + "?url=" + URLEncoder.encode(resolved.toString(), "UTF-8");
        } catch (URISyntaxException | IllegalArgumentException | java.io.UnsupportedEncodingException ignored) {
            return reference;
        }
    }
}
