package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SuperItvReplayLineTest {
    @Test public void preservesAllObservedReplayTableColumns() {
        SuperItvReplayLine line = new SuperItvReplayLine(
                "CCTV-1", "https://replay.example/opaque", "telecom", 8000,
                "1080P", "h264", "aac", "timeshift-token", 9, "ready");
        assertEquals("CCTV-1", line.ename);
        assertEquals("https://replay.example/opaque", line.src);
        assertEquals("telecom", line.isp);
        assertEquals(8000, line.bt);
        assertEquals("1080P", line.psize);
        assertEquals("h264", line.vfmt);
        assertEquals("aac", line.afmt);
        assertEquals("timeshift-token", line.timeshift);
        assertEquals(9, line.score);
        assertEquals("ready", line.work);
        assertTrue(line.hasMinimumIdentity());
    }

    @Test public void missingIdentityOrSourceIsNotSelectable() {
        assertFalse(new SuperItvReplayLine("", "https://replay.example/a",
                "", 0, "", "", "", "", 0, "").hasMinimumIdentity());
        assertFalse(new SuperItvReplayLine("CCTV-1", "", "",
                0, "", "", "", "", 0, "").hasMinimumIdentity());
    }

    @Test public void exactStoredLineComparisonDoesNotCollapseDifferentProvidersOrFormats() {
        SuperItvReplayLine base = new SuperItvReplayLine("CCTV-1", "https://replay.example/a",
                "telecom", 8000, "1080P", "h264", "aac", "", 8, "ready");
        SuperItvReplayLine same = new SuperItvReplayLine("CCTV-1", "https://replay.example/a",
                "telecom", 8000, "1080P", "h264", "aac", "", 8, "ready");
        SuperItvReplayLine otherIsp = new SuperItvReplayLine("CCTV-1", "https://replay.example/a",
                "unicom", 8000, "1080P", "h264", "aac", "", 8, "ready");
        assertTrue(base.sameStoredLine(same));
        assertFalse(base.sameStoredLine(otherIsp));
        assertFalse(base.sameStoredLine(null));
    }

    @Test public void nullColumnsAreNormalizedWithoutInventingValues() {
        SuperItvReplayLine line = new SuperItvReplayLine(null, null, null,
                0, null, null, null, null, 0, null);
        assertEquals("", line.ename);
        assertEquals("", line.src);
        assertEquals("", line.isp);
        assertEquals("", line.work);
        assertFalse(line.hasMinimumIdentity());
    }
}
