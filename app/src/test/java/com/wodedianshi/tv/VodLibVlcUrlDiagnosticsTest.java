package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodLibVlcUrlDiagnosticsTest {
    @Test public void reportsSchemeAndSuffixWithoutQueryOrHost() {
        String value = VodLibVlcUrlDiagnostics.describe(
                "https://private.example/path/movie.m3u8?token=secret#part", false);
        assertEquals("urlScheme=https urlSuffix=m3u8 decoderAttempt=hardware", value);
        assertFalse(value.contains("private.example"));
        assertFalse(value.contains("secret"));
    }

    @Test public void reportsSoftwareDecoderAttemptAfterFallback() {
        assertEquals("urlScheme=rtsp urlSuffix=mp4 decoderAttempt=software",
                VodLibVlcUrlDiagnostics.describe("rtsp://host/live.mp4", true));
    }

    @Test public void safelyHandlesMalformedAndMissingUrls() {
        assertEquals("urlScheme=unknown urlSuffix=unknown decoderAttempt=hardware",
                VodLibVlcUrlDiagnostics.describe(null, false));
        assertEquals("urlScheme=unknown urlSuffix=unknown decoderAttempt=software",
                VodLibVlcUrlDiagnostics.describe("not a valid url", true));
    }

    @Test public void doesNotInferSuffixFromQueryString() {
        assertEquals("urlScheme=https urlSuffix=unknown decoderAttempt=hardware",
                VodLibVlcUrlDiagnostics.describe("https://host/play?format=m3u8", false));
    }
}
