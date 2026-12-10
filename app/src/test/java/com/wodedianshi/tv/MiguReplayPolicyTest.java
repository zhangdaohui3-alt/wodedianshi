package com.wodedianshi.tv;

import static org.junit.Assert.*;
import org.junit.Test;

public class MiguReplayPolicyTest {
    private static final String MIGU =
            "https://gslbmgsplive.miguvideo.com/migu/kailu/cctv1/index.m3u8?ProgramID=923287211&token=short-lived";

    @Test public void miguOnlyRefreshRejectsNonMiguPrimaryAndBackupUrls() {
        assertTrue(MiguReplayPolicy.isEligibleForMiguReplayRefresh(
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=123456789", true));
        assertFalse(MiguReplayPolicy.isEligibleForMiguReplayRefresh(
                "https://example.com/live.m3u8", true));
        assertFalse(MiguReplayPolicy.isEligibleForMiguReplayRefresh(
                "https://gslbmgsplive.miguvideo.com/live.m3u8", true));
        assertTrue(MiguReplayPolicy.isEligibleForMiguReplayRefresh(
                "https://example.com/live.m3u8", false));
    }

    @Test public void createsStableProviderOwnerOnlyForVerifiedMiguProgramIds() {
        assertEquals("migu-program:923287211", MiguReplayPolicy.replayOwnerId(MIGU));
        assertEquals("", MiguReplayPolicy.replayOwnerId(
                "https://example.com/live.m3u8?ProgramID=923287211"));
        assertEquals("", MiguReplayPolicy.replayOwnerId(
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=invalid"));
    }

    @Test public void recognizesOnlyMiguHostsWithNumericProgramId() {
        assertEquals("923287211", MiguReplayPolicy.programIdFromUrl(MIGU));
        assertEquals("12345", MiguReplayPolicy.programIdFromUrl(
                "https://wshlslive.migucloud.com/live/test.m3u8?ProgramID=12345"));
        assertEquals("", MiguReplayPolicy.programIdFromUrl(
                "https://miguvideo.com.attacker.invalid/live.m3u8?ProgramID=12345"));
        assertEquals("", MiguReplayPolicy.programIdFromUrl(
                "https://example.com/live.m3u8?ProgramID=12345"));
        assertEquals("", MiguReplayPolicy.programIdFromUrl(
                "https://gslbmgsplive.miguvideo.com/live.m3u8?pid=12345"));
        assertEquals("", MiguReplayPolicy.programIdFromUrl(
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=abc"));
    }

    @Test public void addsProviderCatchupOnlyForChinaMiguRoute() {
        MiguReplayPolicy.Attributes result = MiguReplayPolicy.withDefaults(
                MIGU, "china", "", "", "", "", "CCTV1", "CCTV-1");
        assertTrue(result.autoEnabled);
        assertEquals("append", result.catchup);
        assertEquals("?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}",
                result.catchupSource);
        assertEquals("7", result.catchupDays);
        assertEquals("CCTV1", result.tvgId);
        assertEquals("CCTV1", result.replayTvgId);
        assertEquals("923287211", result.programId);
    }

    @Test public void synthesizesReplayIdentityWithoutChangingChannelIdentity() {
        MiguReplayPolicy.Attributes result = MiguReplayPolicy.withDefaults(
                MIGU, "china", "", "", "", "", "", "CETV2");
        assertTrue(result.autoEnabled);
        assertEquals("", result.tvgId);
        assertEquals("CETV2", result.tvgName);
        assertEquals("migu:923287211", result.replayTvgId);
    }

    @Test public void mapsUntemplatedMiguShiftToProviderSpecificBeijingFormat() {
        MiguReplayPolicy.Attributes shift = MiguReplayPolicy.withDefaults(
                MIGU, "china", "shift", "", "3", "", "CCTV1", "CCTV-1");
        assertTrue(shift.autoEnabled);
        assertEquals("append", shift.catchup);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, shift.catchupSource);
        assertEquals("3", shift.catchupDays);

        MiguReplayPolicy.Attributes append = MiguReplayPolicy.withDefaults(
                MIGU, "china", "append", "", "", "", "CCTV1", "CCTV-1");
        assertTrue(append.autoEnabled);
        assertEquals(MiguReplayPolicy.CATCHUP_SOURCE, append.catchupSource);
    }

    @Test public void supportsCurrentMiguFeedsThatProvideTvgNameButNoTvgId() {
        MiguReplayPolicy.Attributes result = MiguReplayPolicy.withDefaults(
                "https://hlsztemgsplive.miguvideo.com:8080/migu/kailu/cetv1/index.m3u8?ProgramID=923287154&timestamp=20261209120254",
                "china", "", "", "", "", "", "CETV1");
        assertTrue(result.autoEnabled);
        assertEquals("", result.tvgId);
        assertEquals("CETV1", result.tvgName);
        assertEquals("migu:923287154", result.replayTvgId);
        assertEquals("923287154", result.programId);
        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata =
                new com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata(
                        result.catchup, result.catchupSource, result.catchupDays,
                        result.catchupCorrection, "migu-feed", result.replayTvgId, result.tvgName);
        assertTrue(MiguReplayPolicy.isMiguReplayRoute(
                "https://hlsztemgsplive.miguvideo.com:8080/migu/kailu/cetv1/index.m3u8?ProgramID=923287154&timestamp=20261209120254",
                metadata));
    }

    @Test public void preservesExplicitNoneAndThirdPartyTemplate() {
        MiguReplayPolicy.Attributes disabled = MiguReplayPolicy.withDefaults(
                MIGU, "china", "none", "", "", "", "CCTV1", "CCTV-1");
        assertFalse(disabled.autoEnabled);
        assertEquals("none", disabled.catchup);
        assertEquals("", disabled.catchupSource);

        MiguReplayPolicy.Attributes custom = MiguReplayPolicy.withDefaults(
                MIGU, "china", "append", "?start={utc}&end={utcend}",
                "3", "", "CCTV1", "CCTV-1");
        assertFalse(custom.autoEnabled);
        assertEquals("?start={utc}&end={utcend}", custom.catchupSource);
        assertEquals("3", custom.catchupDays);
    }

    @Test public void doesNotPromoteMiguUrlOutsideChinaScope() {
        MiguReplayPolicy.Attributes result = MiguReplayPolicy.withDefaults(
                MIGU, "global", "", "", "", "", "CCTV1", "CCTV-1");
        assertFalse(result.autoEnabled);
        assertEquals("", result.catchup);
        assertEquals("", result.catchupSource);
    }

    @Test public void miguReplayRouteRequiresTheExactKnownTemplate() {
        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata good =
                new com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata(
                        "append", MiguReplayPolicy.CATCHUP_SOURCE, "7", "owner", "CCTV1", "CCTV-1");
        assertTrue(MiguReplayPolicy.isMiguReplayRoute(MIGU, good));
        com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata other =
                new com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata(
                        "append", "?start={utc}", "7", "owner", "CCTV1", "CCTV-1");
        assertFalse(MiguReplayPolicy.isMiguReplayRoute(MIGU, other));
    }
}
