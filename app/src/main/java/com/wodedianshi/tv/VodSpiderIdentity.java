package com.wodedianshi.tv;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;

/**
 * Stable, URL-safe identity token for a Spider site.
 *
 * TVBox depots may contain the same site key in different repositories. A key
 * alone is therefore not enough to recover the provider that produced a VOD
 * item. Include the complete execution descriptor in new item identifiers.
 */
public final class VodSpiderIdentity {
    private static final String PREFIX = "id_";

    private VodSpiderIdentity() {}

    public static String token(VodSpiderSiteConfig site) {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        String identity = VodSpiderRegistryStore.identity(site);
        if (identity.isEmpty()) throw new IllegalArgumentException("Spider identity could not be encoded");
        return PREFIX + encode(identity);
    }

    /** New IDs match the complete identity; pre-7.47 key-only IDs remain supported. */
    public static boolean matches(VodSpiderSiteConfig site, String tokenOrLegacyKey) {
        if (site == null || tokenOrLegacyKey == null) return false;
        if (!tokenOrLegacyKey.startsWith(PREFIX)) {
            return site.key != null && site.key.equals(tokenOrLegacyKey);
        }
        String decoded = decode(tokenOrLegacyKey.substring(PREFIX.length()));
        return !decoded.isEmpty()
                && (decoded.equals(VodSpiderRegistryStore.identity(site))
                    || decoded.equals(VodSpiderRegistryStore.identity(site.key, site.api, site.jar)));
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8")
                    .replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value == null ? "" : value, "UTF-8");
        } catch (Exception invalid) {
            return "";
        }
    }
}
