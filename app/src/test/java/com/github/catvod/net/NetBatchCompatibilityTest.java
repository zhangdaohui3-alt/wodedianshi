package com.github.catvod.net;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetBatchCompatibilityTest {
    @Test public void batchRunsRequestsConcurrentlyAndKeepsRequestOrder() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest request) {
                    return new MockResponse().setBody(request.getPath().contains("/one") ? "first" : "second");
                }
            });
            server.start();
            String requests = "["
                    + "{\"url\":\"" + server.url("/one") + "\",\"options\":{\"method\":\"GET\"}},"
                    + "{\"url\":\"" + server.url("/two") + "\",\"options\":{\"method\":\"GET\"}}"
                    + "]";
            Net.Result[] results = net.batch(requests, 2);
            assertEquals(2, results.length);
            assertEquals("first", results[0].text());
            assertEquals("second", results[1].text());
        }
    }

    @Test public void invalidBatchShapeIsRejectedBeforeNetworkAccess() throws Exception {
        try (Net net = new Net()) {
            try {
                net.batch("[{\"url\":42}]");
                fail("non-string URL must be rejected");
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("Invalid batch"));
            }
        }
    }
}
