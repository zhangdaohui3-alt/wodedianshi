package com.github.catvod.net;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Session cookies follow normal host/path rules without leaking between Spider sessions. */
public class NetSessionCookieCompatibilityTest {
    @Test public void sessionCookieIsReusedAcrossPathsButIsolatedFromSiblingSessions()
            throws Exception {
        try (MockWebServer server = new MockWebServer(); Net owner = new Net()) {
            server.enqueue(new MockResponse()
                    .addHeader("Set-Cookie", "sid=abc123; Path=/; HttpOnly")
                    .setBody("login"));
            server.enqueue(new MockResponse().setBody("api"));
            server.enqueue(new MockResponse().setBody("isolated"));
            server.start();

            String root = server.url("/").toString();
            try (Net first = owner.session(); Net second = owner.session()) {
                assertEquals("login", first.get(root + "login"));
                assertEquals("api", first.get(root + "api"));
                assertEquals("isolated", second.get(root + "api"));

                RecordedRequest login = server.takeRequest(3, TimeUnit.SECONDS);
                RecordedRequest api = server.takeRequest(3, TimeUnit.SECONDS);
                RecordedRequest isolated = server.takeRequest(3, TimeUnit.SECONDS);
                assertNotNull(login);
                assertNotNull(api);
                assertNotNull(isolated);
                assertNull(login.getHeader("Cookie"));
                assertTrue(api.getHeader("Cookie").contains("sid=abc123"));
                assertNull(isolated.getHeader("Cookie"));
            }
        }
    }

    @Test public void sessionCookieHonorsConfiguredPath() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net owner = new Net()) {
            server.enqueue(new MockResponse()
                    .addHeader("Set-Cookie", "account=private; Path=/account")
                    .setBody("login"));
            server.enqueue(new MockResponse().setBody("outside"));
            server.enqueue(new MockResponse().setBody("inside"));
            server.start();

            String root = server.url("/").toString();
            try (Net session = owner.session()) {
                session.get(root + "account/login");
                session.get(root + "api");
                session.get(root + "account/profile");
                server.takeRequest(3, TimeUnit.SECONDS);
                RecordedRequest outside = server.takeRequest(3, TimeUnit.SECONDS);
                RecordedRequest inside = server.takeRequest(3, TimeUnit.SECONDS);
                assertNotNull(outside);
                assertNotNull(inside);
                assertNull(outside.getHeader("Cookie"));
                assertTrue(inside.getHeader("Cookie").contains("account=private"));
            }
        }
    }
}
