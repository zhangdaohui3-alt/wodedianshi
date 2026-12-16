package com.github.catvod;

import com.wodedianshi.tv.VodSpiderJavaRuntime;

/** Loopback endpoint resolver used by the CatVod Spider proxyUrl contract. */
public final class Proxy {
    private Proxy() {}

    public static String getUrl(String siteKey, boolean local) {
        return VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, local);
    }

    /** Compatibility entry point for legacy extensions with a single active site. */
    public static String getUrl(boolean local) {
        throw new IllegalStateException("A site key is required for an isolated Spider proxy endpoint");
    }
}
