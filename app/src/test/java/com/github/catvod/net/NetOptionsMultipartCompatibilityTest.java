package com.github.catvod.net;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class NetOptionsMultipartCompatibilityTest {
    @Test public void formDataEncodesFieldsAndRepeatedArrayValues() {
        NetOptions options = NetOptions.from("{\"method\":\"POST\",\"postType\":\"form-data\","
                + "\"data\":{\"keyword\":\"1080p\",\"tag\":[\"movie\",\"series\"]}}");
        String boundary = "MYTVBOUNDARY";
        String body = new String(options.bodyBytes(boundary), StandardCharsets.UTF_8);
        assertEquals("multipart/form-data; boundary=MYTVBOUNDARY", options.contentType(boundary));
        assertTrue(body.contains("Content-Disposition: form-data; name=\"keyword\"\r\n\r\n1080p\r\n"));
        assertTrue(body.contains("Content-Disposition: form-data; name=\"tag\"\r\n\r\nmovie\r\n"));
        assertTrue(body.contains("Content-Disposition: form-data; name=\"tag\"\r\n\r\nseries\r\n"));
        assertTrue(body.endsWith("--MYTVBOUNDARY--\r\n"));
    }

    @Test public void rawByteArrayBodyRequiresAndPreservesContentType() {
        NetOptions options = NetOptions.from("{\"method\":\"POST\",\"headers\":{\"Content-Type\":\"application/octet-stream\"},\"body\":[0,127,128,255]}");
        assertArrayEquals(new byte[]{0,127,(byte)128,(byte)255}, options.bodyBytes(null));
    }

    @Test public void rawByteArrayRejectsMissingContentTypeAndOutOfRangeValues() {
        try {
            NetOptions.from("{\"method\":\"POST\",\"body\":[1,2,3]}");
            fail("raw bytes require Content-Type");
        } catch (IllegalArgumentException expected) { }
        try {
            NetOptions.from("{\"method\":\"POST\",\"headers\":{\"Content-Type\":\"application/octet-stream\"},\"body\":[256]}").bodyBytes(null);
            fail("raw bytes must be in the unsigned byte range");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void acceptsHeadersEncodedAsJsonString() {
        NetOptions options = NetOptions.from("{\\"method\\":\\"POST\\",\\"headers\\":\\"{\\\\\\\"Content-Type\\\\\\\":\\\\\\\"application/octet-stream\\\\\\\"}\\",\\"body\\":[1,2]}");
        assertEquals("application/octet-stream", options.getHeader().get("Content-Type"));
        assertArrayEquals(new byte[]{1,2}, options.bodyBytes(null));
    }

    @Test public void formDataRequiresObjectPayload() {
        NetOptions options = NetOptions.from("{\"method\":\"POST\",\"postType\":\"form-data\",\"data\":\"not-an-object\"}");
        try {
            options.bodyBytes("BOUNDARY");
            fail("multipart data must be an object");
        } catch (IllegalArgumentException expected) { }
    }
}
