package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayLiveRestorePolicyTest {
    private ReplayLiveRestorePolicy.Snapshot snapshot() {
        return new ReplayLiveRestorePolicy.Snapshot(
                41L, 42L, "cctv-1.cn", "https://live.example/cctv1.m3u8", "china-main");
    }

    @Test public void restoresOnlyWhenReplaySessionStillOwnsPlayback() {
        assertTrue(ReplayLiveRestorePolicy.canRestore(snapshot(), 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "cctv-1.cn", "https://live.example/cctv1.m3u8"));
    }

    @Test public void newerUserTunePreventsOldLiveRestoration() {
        assertFalse(ReplayLiveRestorePolicy.canRestore(snapshot(), 43L,
                "live:43:cctv-2", "replay:42:programme-7",
                "cctv-1.cn", "https://live.example/cctv1.m3u8"));
    }

    @Test public void staleReplayMediaCallbackCannotRestoreLive() {
        assertFalse(ReplayLiveRestorePolicy.canRestore(snapshot(), 42L,
                "live:42:cctv-2", "replay:42:programme-7",
                "cctv-1.cn", "https://live.example/cctv1.m3u8"));
    }

    @Test public void changedSourceUrlPreventsRestorationToDifferentLine() {
        assertFalse(ReplayLiveRestorePolicy.canRestore(snapshot(), 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "cctv-1.cn", "https://backup.example/cctv1.m3u8"));
    }

    @Test public void channelNameIsNotAnIdentityAndMissingTvgIdFailsClosed() {
        ReplayLiveRestorePolicy.Snapshot unknown =
                new ReplayLiveRestorePolicy.Snapshot(41L, 42L, "", 
                        "https://live.example/cctv1.m3u8", "china-main");
        assertFalse(unknown.hasRestorableIdentity());
        assertFalse(ReplayLiveRestorePolicy.canRestore(unknown, 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "", "https://live.example/cctv1.m3u8"));
    }

    @Test public void exactCanonicalChannelAndPlaylistAreRequiredWhenCaptured() {
        ReplayLiveRestorePolicy.Snapshot exact = new ReplayLiveRestorePolicy.Snapshot(
                41L,42L,"cctv-1.cn","https://live.example/cctv1.m3u8",
                "china-main","room-channel-1");
        assertTrue(ReplayLiveRestorePolicy.canRestore(exact,42L,
                "replay:42:programme-7","replay:42:programme-7",
                "cctv-1.cn","https://live.example/cctv1.m3u8",
                "room-channel-1","china-main"));
        assertFalse(ReplayLiveRestorePolicy.canRestore(exact,42L,
                "replay:42:programme-7","replay:42:programme-7",
                "cctv-1.cn","https://live.example/cctv1.m3u8",
                "room-channel-2","china-main"));
        assertFalse(ReplayLiveRestorePolicy.canRestore(exact,42L,
                "replay:42:programme-7","replay:42:programme-7",
                "cctv-1.cn","https://live.example/cctv1.m3u8",
                "room-channel-1","other-playlist"));
    }

    @Test public void failedReplayRestoresOnlyTheStillOwnedOriginalRoute() {
        assertTrue(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "china-main", "cctv-1.cn", "room-channel-1", "china-main", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "china-main", "cctv-2.cn", "room-channel-1", "china-main", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "china-main", "cctv-1.cn", "room-channel-2", "china-main", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "china-main", "cctv-1.cn", "room-channel-1", "other-playlist", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "china-main", "cctv-1.cn", "room-channel-1", "china-main", false));
    }

    @Test public void missingCapturedPlaylistIdentityDoesNotInventAConstraint() {
        assertTrue(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "cctv-1.cn", "https://live.example/cctv1.m3u8", "room-channel-1",
                "", "cctv-1.cn", "room-channel-1", "", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "", "https://live.example/cctv1.m3u8", "room-channel-1",
                "", "cctv-1.cn", "room-channel-1", "", true));
    }

    @Test public void exactRoomAndSourceIdentityCanRestoreWhenLiveTvgIdIsAbsent() {
        String url = "http://migu.example/live/program.m3u8?ProgramID=12345";
        ReplayLiveRestorePolicy.Snapshot exact = new ReplayLiveRestorePolicy.Snapshot(
                41L, 42L, "", url, "migu-feed", "room-channel-migu");
        assertTrue(exact.hasRestorableIdentity());
        assertTrue(ReplayLiveRestorePolicy.canRestore(exact, 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "", url, "room-channel-migu", "migu-feed"));
        assertFalse(ReplayLiveRestorePolicy.canRestore(exact, 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "", url, "other-room-channel", "migu-feed"));
        assertFalse(ReplayLiveRestorePolicy.canRestore(exact, 42L,
                "replay:42:programme-7", "replay:42:programme-7",
                "", "http://other.example/live.m3u8", "room-channel-migu", "migu-feed"));
        assertTrue(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "", url, "room-channel-migu", "migu-feed",
                "", "room-channel-migu", "migu-feed", true));
        assertFalse(ReplayLiveRestorePolicy.canRestoreOriginalRoute(
                "", url, "room-channel-migu", "migu-feed",
                "", "room-channel-migu", "migu-feed", false));
    }

    @Test public void rejectsInvalidGenerationOrder() {
        try {
            new ReplayLiveRestorePolicy.Snapshot(42L, 42L, "cctv-1.cn",
                    "https://live.example/cctv1.m3u8", "china-main");
            fail("Replay generation must be newer than live generation");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
