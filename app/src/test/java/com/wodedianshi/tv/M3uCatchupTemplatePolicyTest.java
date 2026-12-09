package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class M3uCatchupTemplatePolicyTest {
    private ReplayRequestPolicy.Request request() {
        return ReplayRequestPolicy.create("m3u-template", "channel", "programme",
                1700000000000L, 1700003600000L, 1700004000000L, 86400000L);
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

    @Test public void rejectsUnsupportedModesAndMissingAppendTemplates() {
        assertEquals(M3uCatchupTemplatePolicy.Status.UNSUPPORTED_MODE,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "flussonic", "x", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.MISSING_TEMPLATE,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "append", "", request()).status);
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


    @Test public void expandsMiguLegacyProgrammeTimesInBeijingTime() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/cctv1.m3u8", "append",
                "&playbackbegin=\u0024{(b)yyyyMMddHHmmss}&playbackend=\u0024{(e)yyyyMMddHHmmss}",
                request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/cctv1.m3u8?playbackbegin=20231115061320&playbackend=20231115071320",
                result.endpoint);
    }

    @Test public void legacyProgrammeTimeCanExplicitlyRequestUtc() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/cctv1.m3u8", "append",
                "?start=\u0024{(b)yyyyMMddHHmmss:utc}", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/cctv1.m3u8?start=20231114221320", result.endpoint);
    }



    @Test public void fsAliasBuildsFlussonicArchive() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/live/index.m3u8", "fs", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/live/timeshift_abs-1700000000.ts", result.endpoint);
    }

    @Test public void xcBuildsProviderTimeshiftUrlFromXtreamLivePath() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://panel.example/live/user/pass/12345.ts", "xc", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://panel.example/timeshift/user/pass/60/2023-11-15:06-13/12345.ts",
                result.endpoint);
    }

    @Test public void xcPreservesM3u8ExtensionQueryAndFragment() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://panel.example/live/user/pass/12345.m3u8?token=abc#player",
                "xc", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://panel.example/timeshift/user/pass/60/2023-11-15:06-13/12345.m3u8?token=abc#player",
                result.endpoint);
    }

    @Test public void xcEncodesCredentialsAndRejectsUnrecognizedLivePaths() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://panel.example/live/john%20doe/p@ss%2Fword/12345.m3u8?token=x",
                "xtream", "", request());
        assertTrue(result.isResolved());
        assertTrue(result.endpoint.contains("/timeshift/john%20doe/p%40ss%2Fword/60/2023-11-15:06-13/12345.m3u8"));
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve(
                        "https://live.example/channel.m3u8", "xc", "", request()).status);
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


    @Test public void flussonicHlsBuildsSeekableProgrammeArchiveAndKeepsToken() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/live/index.m3u8?token=abc#client",
                "flussonic", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/live/timeshift_rel-4000.m3u8?token=abc#client",
                result.endpoint);
    }

    @Test public void flussonicTsBuildsSameSeekableArchiveShape() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/live/mpegts", "flussonic-ts", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/live/timeshift_abs-1700000000.ts", result.endpoint);
    }

    @Test public void relativeCatchupOffsetUsesRetentionClampedStart() {
        ReplayRequestPolicy.Request clipped = ReplayRequestPolicy.create("r", "c", "p",
                1700000000000L, 1700003600000L, 1700004000000L, 3600000L);
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/live/index.m3u8", "flussonic", "", clipped);
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/live/timeshift_rel-3600.m3u8", result.endpoint);
    }

    @Test public void flussonicPreservesNonIndexHlsPlaylistName() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/mono.m3u8?token=secret",
                "flussonic-hls", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/mono-timeshift_rel-4000.m3u8?token=secret",
                result.endpoint);
    }

    @Test public void flussonicGenericLivePathUsesAbsoluteUtcArchive() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/live?token=secret",
                "flussonic", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/timeshift_rel-4000.m3u8?token=secret", result.endpoint);
    }

    @Test public void flussonicTsGenericPathUsesAbsoluteArchive() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://edge.example/325/live.ts?token=secret",
                "flussonic-ts", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://edge.example/325/timeshift_abs-1700000000.ts?token=secret",
                result.endpoint);
    }

    @Test public void flussonicRejectsUnrecognizedLiveUrlInsteadOfGuessing() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://edge.example/live/stream.ts",
                        "flussonic", "", request()).status);
    }

    @Test public void defaultWithoutTemplateUsesStandardShiftQuery() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.ts?token=abc", "default", "", request());
        assertTrue(result.isResolved());
        assertEquals("https://live.example/channel.ts?token=abc&utc=1700000000&lutc=1700004000",
                result.endpoint);
    }

}
