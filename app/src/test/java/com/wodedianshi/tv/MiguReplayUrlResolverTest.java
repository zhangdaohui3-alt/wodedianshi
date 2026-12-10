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
        // Golden vector cross-checked against the public Migu Android 720p
        // ddCalcu implementation (2026-12-08, ProgramID 123456789).
        assertEquals("0a9bv8ca7dx6ea5f4132", first);
        assertEquals(first, second);
        // The public 720p algorithm indexes the first digit of yyyyMMdd.
        // A pre-2000 vector distinguishes date[0] from date[2], both of which
        // happen to be '2' for current 20xx dates.
        assertEquals("0a9bv8cd7dx6ea5f4132",
                MiguReplayUrlResolver.buildGuestDdCalcu("abcdef1234567890",
                        "123456789", beijingMillis(1999, 12, 8, 20, 0, 0)));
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

    @Test public void invalidReplayBoundsAreRejected() {
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow(
                "https://cdn.miguvideo.com/live.m3u8?ProgramID=123456789", 10L, 10L));
        assertEquals("", MiguReplayUrlResolver.appendReplayWindow("", 10L, 20L));
    }

    @Test public void resolvesCompleteMiguReplayChainWithMockedProviderAndCdn() {
        long now=beijingMillis(2026,12,8,20,0,0);
        long start=beijingMillis(2026,12,8,19,30,0);
        long end=beijingMillis(2026,12,8,20,0,0);
        ReplayRequestPolicy.Request request=ReplayRequestPolicy.create(
                "migu","migu","room-channel","programme-1",start,end,now,7L*86400000L);
        final int[] calls={0};
        final String[] firstRequest={""};
        final String[] cdnRequest={""};
        MiguReplayUrlResolver.Transport transport=(url,headers)->{
            calls[0]++;
            if(calls[0]==1){
                firstRequest[0]=url;
                assertEquals("android",headers.get("TerminalId"));
                assertEquals("miguvideo_default_android",headers.get("appCode"));
                return new MiguReplayUrlResolver.Response(200,
                        "{\\"body\\":{\\"urlInfo\\":{\\"url\\":\\"https://cdn.miguvideo.com/live.m3u8?puData=abcdef1234567890&token=abc\\"},"
                        +"\\"content\\":{\\"contId\\":\\"123456789\\"}}}","");
            }
            cdnRequest[0]=url;
            return new MiguReplayUrlResolver.Response(200,"","");
        };
        String result=MiguReplayUrlResolver.resolveReplayEndpoint(
                "https://live.miguvideo.com/live.m3u8?ProgramID=123456789",
                request,now,transport,"12345625");
        assertEquals(2,calls[0]);
        assertTrue(firstRequest[0].contains("contId=123456789"));
        assertEquals("https://cdn.miguvideo.com/live.m3u8?puData=abcdef1234567890&token=abc",
                cdnRequest[0]);
        assertTrue(result.contains("ddCalcu=0a9bv8ca7dx6ea5f4132"));
        assertTrue(result.contains("sv=10004"));
        assertTrue(result.contains("ct=android"));
        assertTrue(result.contains("playbackbegin=20261208193000"));
        assertTrue(result.contains("playbackend=20261208200000"));
    }

    @Test public void rejectsMiguPlayResponseForAnotherProgramBeforeCdnProbe() {
        long now=beijingMillis(2026,12,8,20,0,0);
        ReplayRequestPolicy.Request request=ReplayRequestPolicy.create(
                "migu","migu","room-channel","programme-1",now-1800000L,now,now,7L*86400000L);
        final int[] calls={0};
        MiguReplayUrlResolver.Transport transport=(url,headers)->{
            calls[0]++;
            return new MiguReplayUrlResolver.Response(200,
                    "{\\"body\\":{\\"urlInfo\\":{\\"url\\":\\"https://cdn.miguvideo.com/live.m3u8?puData=abcdef1234567890\\"},"
                    +"\\"content\\":{\\"contId\\":\\"987654321\\"}}}","");
        };
        assertEquals("",MiguReplayUrlResolver.resolveReplayEndpoint(
                "https://live.miguvideo.com/live.m3u8?ProgramID=123456789",
                request,now,transport,"12345625"));
        assertEquals(1,calls[0]);
    }

}
