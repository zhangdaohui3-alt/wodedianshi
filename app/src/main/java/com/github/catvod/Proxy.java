package com.github.catvod;

import com.wodedianshi.tv.VodSpiderJavaRuntime;

/** Loopback endpoint resolver used by the CatVod Spider proxyUrl contract. */
public final class Proxy {
    private static volatile int port = -1;

    private Proxy() {}

    /** Upstream TVBox proxy-server port, shared with the embedded YingShiCang UI. */
    public static void set(int value) { port = value; }

    public static int getPort() { return port; }

    /** Upstream-compatible proxy URL used by YingShiCang's own source runtime. */
    public static String getUrl(boolean local) {
        return "http://" + (local ? "127.0.0.1" : com.github.catvod.utils.Util.getIp())
                + ":" + getPort() + "/proxy";
    }

    public static String getUrl(String siteKey, boolean local) {
        return VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, local);
    }

    /** Compatibility entry point for legacy extensions with a single active site. */
    public static String getUrl(boolean local) {
        return VodSpiderJavaRuntime.getDefaultProxyBaseUrl(local);
    }
}
