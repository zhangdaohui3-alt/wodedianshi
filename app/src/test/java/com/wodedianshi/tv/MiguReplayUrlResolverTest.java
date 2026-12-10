package com.wodedianshi.tv;

import static org.junit.Assert.*;
import java.util.Calendar;
import java.util.TimeZone;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MiguReplayUrlResolverTest {
    private static long beijingMillis(int year, int month, int day, int hour, int minute, int second) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"));
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute, second);
        return calendar.getTimeInMillis();
    }

    @Test public void replayWindowUsesBeijingWallClockAndPreservesExistingQuery() {
        long start = beijingMillis(2026, 12, 8, 19, 30, 0);
        long end = beijingMillis(2026, 12, 8, 20, 0, 0);
        String result = MiguReplayUrlResolver.appendReplayWindow(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=123456789&token=abc"
                        + "&playbackbegin=old&playbackend=old#player",
                start, end);
        assertTrue(result.contains("ProgramID=123456789"));
        assertTrue(result.contains("token=abc"));
        assertTrue(result.contains("playbackbegin=20261208193000"));
        assertTrue(result.contains("playbackend=20261208200000"));
        assertTrue(result.endsWith("#player"));
        assertFalse(result.contains("playbackbegin=old"));
    }

    @Test public void guestDdCalcuIsDeterministicAndRequiresProviderInputs() {
        long now = beijingMillis(2026, 12, 8, 20, 0, 0);
        String first = MiguReplayUrlResolver.buildGuestDdCalcu("abcdef1234567890",
                "123456789", now);
        String second = MiguReplayUrlResolver.buildGuestDdCalcu("abcdef1234567890",
                "123456789", now);
        assertFalse(first.isEmpty());
        assertEquals(first, second);
        assertEquals("", MiguReplayUrlResolver.buildGuestDdCalcu("", "123456789", now));
        assertEquals("", MiguReplayUrlResolver.buildGuestDdCalcu("abcdef", "123", now));
    }

    @Test public void cdnRedirectMustResolveToHttpMediaUrl() {
        assertEquals("https://cdn.example.com/live.m3u8?token=abc",
                MiguReplayUrlResolver.redirectTarget(
                        "https://edge.example.com/resolve", "https://cdn.example.com/live.m3u8?token=abc"));
        assertEquals("https://edge.example.com/media/live.m3u8",
                MiguReplayUrlResolver.redirectTarget(
                        "https://edge.example.com/resolve", "/media/live.m3u8"));
        assertEquals("", MiguReplayUrlResolver.redirectTarget(
                "https://edge.example.com/resolve", "http://bofang.example.com/wait"));
        assertEquals("", MiguReplayUrlResolver.redirectTarget(
                "https://edge.example.com/resolve", "https://bofang.example.com/wait"));
        assertEquals("", MiguReplayUrlResolver.redirectTarget(
                "https://edge.example.com/resolve", "file:///etc/passwd"));
    }

    @Test public void miguBofangRedirectIsRecognizedAsTransientWait() {
        assertTrue(MiguReplayUrlResolver.isBofangWaitRedirect("http://bofang.example/wait"));
        assertTrue(MiguReplayUrlResolver.isBofangWaitRedirect("https://bofang/wait"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("file:///etc/passwd"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("https://cdn.example.com/live.m3u8"));
    }

    @Test public void directMediaResponseRequiresSuccessfulHttpStatus() {
        assertTrue(MiguReplayUrlResolver.isSuccessfulMediaStatus(200));
        assertTrue(MiguReplayUrlResolver.isSuccessfulMediaStatus(206));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(301));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(304));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(403));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(404));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(500));
    }

    @Test public void transientRedirectWithoutLocationIsRetryableOnlyFor3xx() {
        assertTrue(MiguReplayUrlResolver.shouldRetryEmptyRedirect(302));
        assertTrue(MiguReplayUrlResolver.shouldRetryEmptyRedirect(307));
        assertFalse(MiguReplayUrlResolver.shouldRetryEmptyRedirect(200));
        assertFalse(MiguReplayUrlResolver.shouldRetryEmptyRedirect(404));
    }

    @Test public void providerProgrammeIdentityMustBeExplicitAndExact() {
        assertTrue(MiguReplayUrlResolver.matchesProgramId("123456789", "123456789"));
        assertFalse(MiguReplayUrlResolver.matchesProgramId("123456789", ""));
        assertFalse(MiguReplayUrlResolver.matchesProgramId("123456789", "987654321"));
    }

    @Test public void livePlayurlResponseSelectsRequestedRateFromParallelArrays() throws Exception {
        org.json.JSONObject body = new org.json.JSONObject(
                "{\"urlInfos\":[{\"url\":\"https://cdn.example/sd.m3u8\"},"
                + "{\"url\":\"https://cdn.example/hd.m3u8\"}],"
                + "\"mediaFiles\":[{\"rateType\":\"2\"},{\"rateType\":\"3\"}]}");
        assertEquals("https://cdn.example/hd.m3u8",
                MiguReplayUrlResolver.selectMediaUrl(body, "3"));
    }

    @Test public void livePlayurlResponseDoesNotSilentlyDowngradeWhenRequestedRateMissing()
            throws Exception {
        org.json.JSONObject body = new org.json.JSONObject(
                "{\"urlInfos\":[{\"url\":\"https://cdn.example/sd.m3u8\"}],"
                + "\"mediaFiles\":[{\"rateType\":\"2\"}]}");
        assertEquals("", MiguReplayUrlResolver.selectMediaUrl(body, "3"));
    }

    @Test public void invalidReplayBoundsAreRejected() {
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=123456789", 10L, 10L));
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow("", 10L, 20L));
    }
}
