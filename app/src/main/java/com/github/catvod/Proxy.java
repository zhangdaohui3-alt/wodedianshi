package com.github.catvod;

import com.wodedianshi.tv.VodSpiderJavaRuntime;

/** Host adapter for the CatVod Spider proxyUrl contract. */
public final class Proxy {
    private static volatile int port = -1;

    private Proxy() {}

    /** Retained for compatibility with the upstream proxy-server API. */
    public static void set(int value) { port = value; }

    public static int getPort() { return port; }

    /** Source-aware proxy endpoint used by Java Spider extensions. */
    public static String getUrl(String siteKey, boolean local) {
        return VodSpiderJavaRuntime.getProxyBaseUrl(siteKey, local);
    }

    /** Original YingShiCang global proxy endpoint used by QuickJS and Python Spiders. */
    public static String getUrl(boolean local) {
        return "http://" + (local ? "127.0.0.1" : com.github.catvod.utils.Util.getIp())
                + ":" + getPort() + "/proxy";
    }
}
