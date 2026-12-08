package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class M3uCatchupTemplatePolicyTest {
    private ReplayRequestPolicy.Request request() {
        return ReplayRequestPolicy.create("m3u-template", "channel", "programme",
                1700000000000L, 1700003600000L, 1700004000000L, 86400000L);
    }

    @Test public void expandsAptvDocumentedStartAndEndTimeTokensInUtc() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "append",
                "?playseek=${(b)yyyyMMddHHmmss:utc}-${(e)yyyyMMddHHmmss:utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?playseek=20231114221320-20231114231320",
                result.endpoint);
    }

    @Test public void expandsAptvDocumentedStartAndEndTimeTokensInLocalTime() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "append",
                "?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}", request());
        assertTrue(result.isResolved());
        assertFalse(result.endpoint.contains("${(b)"));
        assertFalse(result.endpoint.contains("${(e)"));
    }

    @Test public void expandsAptvStartAndEndTimestampTokensAsUnixSeconds() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "append",
                "?start=${(b)timestamp}&end=${(e)timestamp}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?start=1700000000&end=1700003600", result.endpoint);
    }

    @Test public void defaultUsesExplicitFullUrlAndExpandsUtcTokens() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "default",
                "https://archive.example/{utc}-{duration}.m3u8", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/1700000000-3600.m3u8", result.endpoint);
    }

    @Test public void appendAddsExplicitQueryToLiveUrl() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "append",
                "&start={utc}&end={utcend}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?start=1700000000&end=1700003600", result.endpoint);
    }

    @Test public void appendUsesAmpersandWhenLiveUrlAlreadyHasQuery() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8?token=abc", "append",
                "?start={utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?token=abc&start=1700000000", result.endpoint);
    }

    @Test public void appendsBareQueryWithCorrectSeparator() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8?token=abc", "append",
                "start={utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?token=abc&start=1700000000", result.endpoint);
    }

    @Test public void appendInsertsCatchupQueryBeforeLiveUrlFragment() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8#player=compact", "append",
                "?start={utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?start=1700000000#player=compact",
                result.endpoint);
    }

    @Test public void appendPreservesExistingQueryAndFragment() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8?token=abc#player=compact", "append",
                "&start={utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?token=abc&start=1700000000#player=compact",
                result.endpoint);
    }

    @Test public void expandsFormattedUtcAndUtcEndTokens() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{utc:Ymd-H-M}?end=${end:YmdHM}", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/20231114-22-13?end=202311142313", result.endpoint);
    }

    @Test public void expandsFormattedUtcPathWithSlashAndColonSeparators() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{utc:Y/m/d/H:M:S}.m3u8", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/2023/11/14/22:13:20.m3u8", result.endpoint);
    }

    @Test public void buildsXtreamCodesCatchupForTsAndHlsRoutes() {
        java.util.TimeZone previous = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
            M3uCatchupTemplatePolicy.Result ts = M3uCatchupTemplatePolicy.resolve(
                    "http://list.tv:8080/user/pass/1477", "xc", "", request());
            assertTrue(ts.isResolved());
            assertEquals("http://list.tv:8080/timeshift/user/pass/60/2023-11-14:22-13/1477.ts",
                    ts.endpoint);
            M3uCatchupTemplatePolicy.Result hls = M3uCatchupTemplatePolicy.resolve(
                    "https://list.tv:8443/live/user%40name/p%2Fass/1477.m3u8", "xc", "", request());
            assertTrue(hls.isResolved());
            assertEquals("https://list.tv:8443/timeshift/user%40name/p%2Fass/60/2023-11-14:22-13/1477.m3u8",
                    hls.endpoint);
        } finally {
            java.util.TimeZone.setDefault(previous);
        }
    }

    @Test public void supportsMatureTimeshiftAndXtreamAliases() {
        M3uCatchupTemplatePolicy.Result shifted = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "timeshift", "", request());
        assertTrue(shifted.isResolved());
        assertEquals("https://live.example/channel.m3u8?utc=1700000000&lutc=1700004000",
                shifted.endpoint);

        M3uCatchupTemplatePolicy.Result xtream = M3uCatchupTemplatePolicy.resolve(
                "http://list.tv:8080/live/user/pass/1477.ts", "xtream", "", request());
        assertTrue(xtream.isResolved());
        assertEquals("http://list.tv:8080/timeshift/user/pass/60/2023-11-14:22-13/1477.ts",
                xtream.endpoint);
    }

    @Test public void rejectsAmbiguousXtreamCodesRouteShapes() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://host.example/live/user/pass/1477?token=x",
                        "xc", "", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://host.example/live/user/pass/a/b/1477",
                        "xc", "", request()).status);
    }

    @Test public void identifiesOnlyDocumentedGeneratedCatchupModes() {
        for (String mode : new String[]{"shift", "timeshift", "xc", "xtream", "fs", "flussonic",
                "flussonic-hls", "flussonic-ts", "SHIFT", "TIMESHIFT", "XC", "XTREAM"}) {
            assertTrue(mode, M3uCatchupTemplatePolicy.supportsGeneratedMode(mode));
        }
        assertFalse(M3uCatchupTemplatePolicy.supportsGeneratedMode("append"));
        assertFalse(M3uCatchupTemplatePolicy.supportsGeneratedMode("unknown"));
    }

    @Test public void preservesPipeHeadersWhenBuildingArchiveUrl() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8|User-Agent=MyTV&Referer=https%3A%2F%2Fexample.com",
                "shift", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?utc=1700000000&lutc=1700004000"
                + "|User-Agent=MyTV&Referer=https%3A%2F%2Fexample.com", result.endpoint);
    }

    @Test public void expandsChannelboxTimeTokensAndTimezone() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{Y}/{m}/{d}/{H}/{M}/{S}?s={start}&e={end}&n={now}&o={offset}{tz=UTC}",
                request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/2023/11/14/22/13/20?s=1700000000&e=1700003600"
                + "&n=1700004000&o=4000", result.endpoint);
    }

    @Test public void rejectsUnsupportedModesAndMissingTemplates() {
        assertEquals(M3uCatchupTemplatePolicy.Status.UNSUPPORTED_MODE,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "unknown", "", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.MISSING_TEMPLATE,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default", "", request()).status);
    }

    @Test public void rejectsUnsafeOrUnexpandedEndpoints() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default",
                        "javascript:alert(1)", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default",
                        "https://archive.example/{unknown}", request()).status);
    }

    @Test public void shiftModeAddsStandardUtcQueryToLiveUrl() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "shift", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?utc=1700000000&lutc=1700004000",
                result.endpoint);
    }

    @Test public void shiftModeUsesAmpersandWhenLiveUrlAlreadyHasQuery() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8?token=abc", "shift", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.m3u8?token=abc&utc=1700000000&lutc=1700004000",
                result.endpoint);
    }

    @Test public void shiftModeRejectsUnexpectedTemplate() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_INPUT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "shift",
                        "?from={utc}", request()).status);
    }

    @Test public void expandsOffsetInSecondsAndMinutes() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{utc}?offset={offset:1}&minutes={offset:60}", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/1700000000?offset=4000&minutes=66", result.endpoint);
    }

    @Test public void expandsOnlyRealProviderCatchupIds() {
        ReplayRequestPolicy.Request providerRequest = ReplayRequestPolicy.create(
                "provider", "m3u-template", "channel", "episode 42",
                1700000000000L, 1700003600000L, 1700004000000L, 86400000L);
        M3uCatchupTemplatePolicy.Result resolved = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{catchup-id}.m3u8", providerRequest);
        assertTrue(resolved.isResolved());
        assertEquals("https://archive.example/episode%2042.m3u8", resolved.endpoint);

        ReplayRequestPolicy.Request syntheticRequest = ReplayRequestPolicy.create(
                "provider", "m3u-template", "channel", "xmltv:channel|1700000000000|news",
                1700000000000L, 1700003600000L, 1700004000000L, 86400000L);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default",
                        "https://archive.example/{catchup-id}.m3u8", syntheticRequest).status);
    }

    @Test public void rejectsUnsupportedOffsetAndCatchupIdPlaceholders() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default",
                        "https://archive.example/{offset:0}", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "default",
                        "https://archive.example/{catchup-id}.m3u8", request()).status);
    }

    @Test public void expandsUtcCalendarAndDurationDivisor() {
        ReplayRequestPolicy.Request shortRequest = ReplayRequestPolicy.create("r","c","p",
                1700000000000L,1700003600000L,1700004000000L,86400000L);
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/{Y}/{m}/{d}/{H}/{M}/{S}?duration={duration:60}&now={lutc}",
                shortRequest);
        assertTrue(result.isResolved());
        assertTrue(result.endpoint.contains("duration=60"));
        assertTrue(result.endpoint.contains("now=1700004000"));
    }


    @Test public void flussonicHlsIndexUsesRelativeArchiveAndPreservesToken() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/index.m3u8?token=secret", "flussonic", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/timeshift_rel-4000.m3u8?token=secret",
                result.endpoint);
    }

    @Test public void flussonicNamedHlsPlaylistPreservesPlaylistName() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/mono.m3u8?token=secret", "flussonic-hls", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/mono-timeshift_rel-4000.m3u8?token=secret",
                result.endpoint);
    }

    @Test public void flussonicMpegTsUsesAbsoluteProgrammeStart() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/151/mpegts?token=secret", "flussonic", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/151/timeshift_abs-1700000000.ts?token=secret",
                result.endpoint);
    }

    @Test public void fsAliasInfersHlsFromLiveManifest() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/index.m3u8?token=secret", "fs", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/timeshift_rel-4000.m3u8?token=secret",
                result.endpoint);
    }

    @Test public void flussonicTsAliasUsesAbsoluteProgrammeStart() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/live?token=secret", "flussonic-ts", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/timeshift_abs-1700000000.ts?token=secret",
                result.endpoint);
    }

    @Test public void flussonicRejectsCustomTemplateAndMalformedPath() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_INPUT,
                M3uCatchupTemplatePolicy.resolve("https://edge.example/325/index.m3u8",
                        "flussonic", "?utc={utc}", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://edge.example/", "flussonic", "",
                        request()).status);
    }

    /** A provider-supplied Flussonic-style path template is expanded, not guessed. */
    @Test public void expandsExplicitFlussonicStyleAbsoluteTimePathTemplate() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/live/channel.m3u8", "default",
                "https://edge.example/live/channel/timeshift_abs-{utc}/3600.m3u8", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/live/channel/timeshift_abs-1700000000/3600.m3u8",
                result.endpoint);
    }

    /** Xtream-style path layouts work only when the source supplies the complete route. */
    @Test public void expandsExplicitXtreamStyleTimeshiftPathTemplate() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://panel.example/live/stream.m3u8", "default",
                "https://panel.example/timeshift/demo-user/demo-pass/{duration}/{utc}/42.ts",
                request());
        assertTrue(result.isResolved());
        assertEquals("https://panel.example/timeshift/demo-user/demo-pass/3600/1700000000/42.ts",
                result.endpoint);
    }
}
