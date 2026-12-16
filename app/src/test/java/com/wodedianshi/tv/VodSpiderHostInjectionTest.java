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

    @Test public void validatesCompleteHostAbiBeforeSpiderCanRun() throws Exception {
        VodSpiderJavaRuntime.validateCatVodHostApi(getClass().getClassLoader());
    }

    @Test public void rejectsHostWithoutNetBeforeAuthorizationCanBeConsumed() throws Exception {
        ClassLoader missingNet = new ClassLoader(getClass().getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve)
                    throws ClassNotFoundException {
                if ("com.github.catvod.net.Net".equals(name)
                        || "com.github.catvod.net.Net$Cookies".equals(name)) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        try {
            VodSpiderJavaRuntime.validateCatVodHostApi(missingNet);
            throw new AssertionError("Incomplete CatVod host must be rejected");
        } catch (ClassNotFoundException expected) {
            assertTrue(expected.getMessage().contains("com.github.catvod.net.Net"));
        }
    }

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
