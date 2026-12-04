package com.wodedianshi.tv;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict parser for the official CCTV video-search response and result pages. */
public final class CctvSearchResultPolicy {
    private static final Pattern GUID = Pattern.compile(
            "var\\s+guid\\s*=\\s*[\\\"']([0-9a-fA-F]{32})[\\\"']");
    private CctvSearchResultPolicy() {}

    public static boolean isOfficialVideoPage(String address) {
        if (address == null || address.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(address.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            boolean official = host.equals("cctv.com") || host.endsWith(".cctv.com")
                    || host.equals("cctv.cn") || host.endsWith(".cctv.cn");
            return official && uri.getPath() != null
                    && (uri.getPath().contains("/VIDE") || uri.getPath().contains("/video/"));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static String guidFromHtml(String html) {
        if (html == null || html.isEmpty()) return "";
        Matcher matcher = GUID.matcher(html);
        return matcher.find() ? matcher.group(1) : "";
    }

    public static boolean isGuid(String value) {
        return value != null && value.matches("[0-9a-fA-F]{32}");
    }
}
