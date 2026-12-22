package com.github.catvod.net;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Redirect handling preserves per-hop cookies and browser-compatible method changes. */
public class NetRedirectCookieCompatibilityTest {
    @Test public void sessionReceivesCookieSetByIntermediateRedirect() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net owner = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(302)
                    .addHeader("Location", "/private/data")
                    .addHeader("Set-Cookie", "login=ok; Path=/; HttpOnly"));
            server.enqueue(new MockResponse().setBody("protected"));
            server.start();

            try (Net session = owner.session()) {
                assertEquals("protected", session.get(server.url("/login").toString()));
                RecordedRequest login = server.takeRequest(3, TimeUnit.SECONDS);
                RecordedRequest data = server.takeRequest(3, TimeUnit.SECONDS);
                assertNotNull(login);
                assertNotNull(data);
                assertEquals("GET", login.getMethod());
                assertEquals("GET", data.getMethod());
                assertTrue(data.getHeader("Cookie").contains("login=ok"));
            }
        }
    }

    @Test public void postBecomesGetAfter302() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(302)
                    .addHeader("Location", "/complete"));
            server.enqueue(new MockResponse().setBody("done"));
            server.start();

            assertEquals("done", net.post(server.url("/submit").toString(), "payload"));
            RecordedRequest submit = server.takeRequest(3, TimeUnit.SECONDS);
            RecordedRequest complete = server.takeRequest(3, TimeUnit.SECONDS);
            assertNotNull(submit);
            assertNotNull(complete);
            assertEquals("POST", submit.getMethod());
            assertEquals("payload", submit.getBody().readUtf8());
            assertEquals("GET", complete.getMethod());
            assertEquals("", complete.getBody().readUtf8());
        }
    }

    @Test public void postBodyIsPreservedAfter307() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(307)
                    .addHeader("Location", "/upload"));
            server.enqueue(new MockResponse().setBody("uploaded"));
            server.start();

            assertEquals("uploaded", net.post(server.url("/start").toString(), "payload"));
            RecordedRequest first = server.takeRequest(3, TimeUnit.SECONDS);
            RecordedRequest second = server.takeRequest(3, TimeUnit.SECONDS);
            assertNotNull(first);
            assertNotNull(second);
            assertEquals("POST", second.getMethod());
            assertEquals("payload", second.getBody().readUtf8());
        }
    }
}
