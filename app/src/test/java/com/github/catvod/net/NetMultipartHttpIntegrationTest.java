package com.github.catvod.net;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetMultipartHttpIntegrationTest {
    @Test public void sendsMultipartBodyWithMatchingBoundary() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setBody("ok"));
            server.start();
            String options = "{\"method\":\"POST\",\"postType\":\"form-data\","
                    + "\"data\":{\"q\":\"1080p\",\"kind\":[\"movie\",\"tv\"]}}";
            Net.Result result = net.request(server.url("/search").toString(), NetOptions.from(options));
            RecordedRequest request = server.takeRequest();
            String contentType = request.getHeader("Content-Type");
            assertTrue(contentType.startsWith("multipart/form-data; boundary="));
            String boundary = contentType.substring(contentType.indexOf("boundary=") + 9);
            String body = request.getBody().readUtf8();
            assertTrue(body.contains("--" + boundary + "\r\n"));
            assertTrue(body.contains("name=\"q\"\r\n\r\n1080p"));
            assertTrue(body.contains("name=\"kind\"\r\n\r\nmovie"));
            assertTrue(body.contains("name=\"kind\"\r\n\r\ntv"));
            assertTrue(body.endsWith("--" + boundary + "--\r\n"));
            assertEquals("ok", result.text());
        }
    }
}
