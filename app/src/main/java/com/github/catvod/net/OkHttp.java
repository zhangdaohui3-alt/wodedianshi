package com.github.catvod.net;

import okhttp3.Dns;

/** Minimal OkHttp compatibility surface required by the CatVod Spider base ABI. */
public final class OkHttp {
    private OkHttp() {}
    public static Dns dns() { return Dns.SYSTEM; }
}
