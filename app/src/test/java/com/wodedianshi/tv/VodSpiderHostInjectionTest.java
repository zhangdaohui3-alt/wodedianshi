package com.wodedianshi.tv;

import com.github.catvod.crawler.Spider;
import com.github.catvod.net.Net;
import com.github.catvod.utils.Local;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VodSpiderHostInjectionTest {
    public static final class FixtureSpider extends Spider {}

    @Test public void injectsSiteKeyNetworkAndSiteScopedLocalStore() throws Exception {
        FixtureSpider spider = new FixtureSpider();

        VodSpiderJavaRuntime.injectCatVodHost(
                spider, getClass().getClassLoader(), "site-demo");

        assertEquals("site-demo", spider.siteKey);
        assertNotNull(spider.net);
        assertEquals("site-demo", spider.net.siteKey);
        assertNotNull(spider.net.cookies);
        assertNotNull(spider.local);
        assertEquals("site-demo", spider.local.siteKey);
    }

    @Test public void cookieBridgeImplementsCatVodCookieContract() throws Exception {
        FixtureSpider spider = new FixtureSpider();
        VodSpiderJavaRuntime.injectCatVodHost(
                spider, getClass().getClassLoader(), "cookie-site");

        assertTrue(Net.Cookies.class.isInstance(spider.net.cookies));
    }
}
