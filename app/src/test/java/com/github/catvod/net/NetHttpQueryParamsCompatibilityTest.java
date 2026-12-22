package com.github.catvod.net;

import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/** Query encoding follows CatVod's repeated-key array convention. */
public class NetHttpQueryParamsCompatibilityTest {
    @Test public void appendsScalarAndRepeatedArrayParamsWithoutDroppingExistingQuery()
            throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setBody("{\"ok\":true}"));
            server.start();

            String options = "{\"params\":{\"page\":2,\"genre\":[\"drama\",\"action\"],\"q\":\"hello world\",\"skip\":null}}";
            String response = net.req(server.url("/vod?token=abc").toString(), options);
            assertNotNull(response);

            RecordedRequest request = server.takeRequest();
            assertNotNull(request);
            HttpUrl actual = HttpUrl.parse(request.getPath());
            assertNotNull(actual);
            assertEquals("abc", actual.queryParameter("token"));
            assertEquals(Arrays.asList("drama", "action"),
                    actual.queryParameterValues("genre"));
            assertEquals("2", actual.queryParameter("page"));
            assertEquals("hello world", actual.queryParameter("q"));
            assertEquals(Collections.emptyList(), actual.queryParameterValues("skip"));
        }
    }

    @Test public void rejectsNestedQueryValuesRatherThanStringifyingObjects() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.start();
            try {
                net.req(server.url("/vod").toString(), "{\"params\":{\"filter\":{\"year\":2025}}}");
                throw new AssertionError("Nested query values must be rejected");
            } catch (IllegalArgumentException expected) {
                assertEquals("Query values must be scalar", expected.getMessage());
            }
        }
    }
}
