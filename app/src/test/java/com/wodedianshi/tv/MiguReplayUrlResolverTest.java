package com.wodedianshi.tv;

import static org.junit.Assert.*;
import java.util.Calendar;
import java.util.TimeZone;
import org.junit.Test;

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

    @Test public void guestDdCalcuUsesTheFirstDigitOfBeijingDate() {
        long now = beijingMillis(2035, 12, 8, 20, 0, 0);
        assertEquals("0a9bv8ca7dx6ea5f4132",
                MiguReplayUrlResolver.buildGuestDdCalcu(
                        "abcdef1234567890", "123456789", now));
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
        assertEquals("", MiguReplayUrlResolver.redirectTarget(
                "https://edge.example.com/resolve", "http://cdn.example.com/live.m3u8"));
    }

    @Test public void miguBofangRedirectIsRecognizedAsTransientWait() {
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("http://bofang.example/wait"));
        assertTrue(MiguReplayUrlResolver.isBofangWaitRedirect("https://bofang/wait"));
        assertTrue(MiguReplayUrlResolver.isBofangWaitRedirect("https://bofang.miguvideo.com/wait"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("https://bofang-attacker.example/wait"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("https://cdn.example.com/bofang/wait"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("file:///etc/passwd"));
        assertFalse(MiguReplayUrlResolver.isBofangWaitRedirect("https://cdn.example.com/live.m3u8"));
    }

    @Test public void finalMiguResponseMustContainAnHlsPlaylistSignature() {
        assertTrue(MiguReplayUrlResolver.isHlsPlaylistPrefix(
                "#EXTM3U\n#EXT-X-VERSION:3".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(MiguReplayUrlResolver.isHlsPlaylistPrefix(
                "\uFEFF  #EXTM3U\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertFalse(MiguReplayUrlResolver.isHlsPlaylistPrefix(
                "<html><title>temporarily unavailable</title>".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8)));
        assertFalse(MiguReplayUrlResolver.isHlsPlaylistPrefix(new byte[0]));
    }

    @Test public void onlySuccessfulHttpResponsesCanConfirmFinalMediaUrl() {
        assertTrue(MiguReplayUrlResolver.isSuccessfulMediaStatus(200));
        assertTrue(MiguReplayUrlResolver.isSuccessfulMediaStatus(206));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(302));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(403));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(404));
        assertFalse(MiguReplayUrlResolver.isSuccessfulMediaStatus(503));
    }

    @Test public void transientRedirectWithoutLocationIsRetryableOnlyFor3xx() {
        assertTrue(MiguReplayUrlResolver.shouldRetryEmptyRedirect(302));
        assertTrue(MiguReplayUrlResolver.shouldRetryEmptyRedirect(307));
        assertFalse(MiguReplayUrlResolver.shouldRetryEmptyRedirect(200));
        assertFalse(MiguReplayUrlResolver.shouldRetryEmptyRedirect(404));
    }

    @Test public void providerProgrammeIdentityMustBeExplicitAndExact() {
        assertTrue(MiguReplayUrlResolver.matchesProgramId("123456789", "123456789"));
        assertTrue(MiguReplayUrlResolver.matchesProgramId("123456789", ""));
        assertTrue(MiguReplayUrlResolver.matchesProgramId("123456789", null));
        assertFalse(MiguReplayUrlResolver.matchesProgramId("123456789", "987654321"));
    }

    @Test public void providerFailureCodeIsLoggedWithoutResponseTextOrUrl() throws Exception {
        org.json.JSONObject root = new org.json.JSONObject(
                "{\\"body\\":{\\"playCode\\":\\"403001001\\","
                        + "\\"message\\":\\"region restricted\\","
                        + "\\"urlInfo\\":{\\"url\\":\\"https://secret.example/token=abc\\"}}}");
        assertEquals("403001001", MiguReplayUrlResolver.safeProviderCode(
                root, root.optJSONObject("body")));
        assertEquals("", MiguReplayUrlResolver.safeProviderCode(
                new org.json.JSONObject("{\\"body\\":{\\"message\\":\\"failed\\"}}"),
                new org.json.JSONObject()));
    }

    @Test public void redirectChainTimeoutIsBoundedAndNeverNegative() {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2L);
        int remaining = MiguReplayUrlResolver.remainingTimeoutMillis(deadline);
        assertTrue(remaining > 0 && remaining <= 2000);
        assertEquals(0, MiguReplayUrlResolver.remainingTimeoutMillis(
                System.nanoTime() - 1L));
    }

    @Test public void expiredResolutionDeadlineStopsFurtherResponseReads() throws Exception {
        try {
            MiguReplayUrlResolver.throwIfDeadlineExceeded(System.nanoTime() - 1L);
            fail("expired replay deadline must stop response reads");
        } catch (java.net.SocketTimeoutException expected) {
            assertTrue(expected.getMessage().contains("deadline"));
        }
    }

    @Test public void invalidReplayBoundsAreRejected() {
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=123456789", 10L, 10L));
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow("", 10L, 20L));
    }
}
