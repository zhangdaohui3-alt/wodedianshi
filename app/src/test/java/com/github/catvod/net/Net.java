package com.github.catvod.net;

public final class Net {
    public interface Cookies {
        String getCookie(String url);
        boolean setCookie(String url, String cookie);
    }
    public final Cookies cookies;
    public final String siteKey;
    public boolean closed;
    public Net(Cookies cookies, String siteKey) {
        this.cookies = cookies;
        this.siteKey = siteKey;
    }
    public void close() { closed = true; }
}
