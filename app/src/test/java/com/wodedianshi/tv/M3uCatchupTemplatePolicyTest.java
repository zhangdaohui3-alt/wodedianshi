package com.wodedianshi.tv;

import java.util.TimeZone;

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

    @Test public void expandsLowercaseYearAliasesUsedByIndependentReplayFeeds() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/play?start=${start:yyyyMMddHHmmss}"
                        + "&end=${end:yyyyMMddHHmmss}&now=${now:yyyyMMddHHmmss}",
                request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/play?start=20231114221320"
                        + "&end=20231114231320&now=20231114232000", result.endpoint);
    }

    @Test public void formattedAliasesUseSimpleDateFormatRunsWithoutRepeatingYear() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/play?start=${start:yyyyMMddHHmmss}"
                        + "&end=${end:yyyyMMddHHmmss}", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/play?start=20231114221320"
                        + "&end=20231114231320", result.endpoint);
    }

    @Test public void rejectsInvalidFormattedAliasInsteadOfReturningPartialArchiveUrl() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/a", "default",
                "https://archive.example/play?start=${start:yyyyQQdd}", request());
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT, result.status);
    }

    @Test public void rejectsUnsupportedModesAndMissingTemplates() {
        assertEquals(M3uCatchupTemplatePolicy.Status.UNSUPPORTED_MODE,
                M3uCatchupTemplatePolicy.resolve("https://live.example/a", "vod", "x", request()).status);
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

    @Test public void expandsDollarPrefixedCarrierUtcDateTemplates() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel.m3u8", "default",
                "https://archive.example/ch/index.m3u8?starttime=${utc:yyyyMMddHHmmss}"
                        + "&endtime=${utcend:yyyyMMddHHmmss}", request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/ch/index.m3u8?starttime=20231114221320"
                        + "&endtime=20231114231320", result.endpoint);
    }

    @Test public void resolvesFlussonicHlsAndTsArchivePaths() {
        M3uCatchupTemplatePolicy.Result hls = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/cctv/index.m3u8?token=abc#view",
                "flussonic", "", request());
        assertTrue(hls.isResolved());
        assertEquals("https://live.example/cctv/timeshift_rel-4000.m3u8?token=abc#view",
                hls.endpoint);

        M3uCatchupTemplatePolicy.Result ts = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/cctv/stream.ts?token=abc",
                "flussonic-ts", "", request());
        assertTrue(ts.isResolved());
        assertEquals("https://live.example/cctv/timeshift_abs-1700000000.ts?token=abc",
                ts.endpoint);
    }

    @Test public void resolvesXtreamArchiveUsingProviderLocalTimeAndPreservesToken() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://xc.example/live/user/pass/12.ts?token=abc",
                    "xc", "", request());
            assertTrue(result.isResolved());
            assertEquals("https://xc.example/timeshift/user/pass/60/2023-11-14:22-13/12.ts?token=abc",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void automaticModesRequireRecognizedLiveUrlShapes() {
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/channel.m3u8",
                        "xc", "", request()).status);
        assertEquals(M3uCatchupTemplatePolicy.Status.INVALID_ENDPOINT,
                M3uCatchupTemplatePolicy.resolve("https://live.example/channel.mkv",
                        "flussonic", "", request()).status);
    }

    @Test public void flussonicMatchesIndexMonoAndLegacyFsRoutes() {
        M3uCatchupTemplatePolicy.Result mono = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/325/mono.m3u8?token=abc",
                "flussonic", "", request());
        assertTrue(mono.isResolved());
        assertEquals("https://live.example/325/mono-timeshift_rel-4000.m3u8?token=abc",
                mono.endpoint);

        M3uCatchupTemplatePolicy.Result fs = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/325/mpegts?token=abc",
                "fs", "", request());
        assertTrue(fs.isResolved());
        assertEquals("https://live.example/325/timeshift_abs-1700000000.ts?token=abc",
                fs.endpoint);
    }

    @Test public void xtreamSupportsLegacyPathWithoutLivePrefixOrExtension() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://xc.example/my@account.xc/password/1477",
                    "xc", "", request());
            assertTrue(result.isResolved());
            assertEquals("https://xc.example/timeshift/my@account.xc/password/60/2023-11-14:22-13/1477.ts",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }
    @Test public void supportsProviderBoundaryPlaceholdersAndRtspCatchupEndpoints() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel/index.m3u8",
                "default",
                "rtsp://archive.example/iptv/Tvod/ch1205.rsc?tvdr={utc:YmdHMS}GMT-{utcend:YmdHMS}GMT",
                request());
        assertTrue(result.isResolved());
        assertEquals("rtsp://archive.example/iptv/Tvod/ch1205.rsc?tvdr=20231114221320GMT-20231114231320GMT",
                result.endpoint);
    }

    @Test public void miguUnsuffixedPlaybackBeginAlwaysUsesBeijingTime() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://gslbmgsplive.miguvideo.com/live/cctv1.m3u8?ProgramID=923287211",
                    "append",
                    "?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}",
                    request());
            assertTrue(result.isResolved());
            assertEquals("https://gslbmgsplive.miguvideo.com/live/cctv1.m3u8?ProgramID=923287211&playbackbegin=20231115061320&playbackend=20231115071320",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void supportsExplicitUtcSuffixUsedByChinaCatchupPlaylists() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://live.example/channel/index.m3u8",
                    "default",
                    "https://archive.example/play?Playseek=${(b)yyyyMMddHHmmss:utc}-${(e)yyyyMMddHHmmss:utc}",
                    request());
            assertTrue(result.isResolved());
            assertEquals("https://archive.example/play?Playseek=20231114221320-20231114231320",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void expandsMiguPlaybackBeginAndEndInChinaDeviceTimezone() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://migu-proxy.example/live/123456",
                    "append",
                    "?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}",
                    request());
            assertTrue(result.isResolved());
            assertEquals("https://migu-proxy.example/live/123456?playbackbegin=20231115061320&playbackend=20231115071320",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void usesDeviceTimezoneWhenAptvTemplateHasNoTimezoneSuffix() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                    "https://live.example/channel/index.m3u8",
                    "default",
                    "https://archive.example/play?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}",
                    request());
            assertTrue(result.isResolved());
            assertEquals("https://archive.example/play?playseek=20231115061320-20231115071320",
                    result.endpoint);
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test public void supportsBAndEBoundaryDateTemplatesUsedByPublicIptvPlaylists() {
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                "https://live.example/channel/index.m3u8",
                "default",
                "https://archive.example/play?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}",
                request());
        assertTrue(result.isResolved());
        assertEquals("https://archive.example/play?playseek=20231114221320-20231114231320",
                result.endpoint);
    }
}
