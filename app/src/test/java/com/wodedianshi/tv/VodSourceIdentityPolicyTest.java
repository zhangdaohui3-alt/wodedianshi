package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSourceIdentityPolicyTest {
    private static final String SOURCE_ID = "vodsrc:0123456789abcdef01234567";

    @Test public void extractsCompleteCmsSourceIdIncludingItsColon() {
        assertEquals(SOURCE_ID, VodSourceIdentityPolicy.sourceIdFromIdentifier(
                "cms:" + SOURCE_ID + ":501"));
    }

    @Test public void extractsT4AndM3uSourceIdsWithoutReadingRecordId() {
        assertEquals(SOURCE_ID, VodSourceIdentityPolicy.sourceIdFromIdentifier(
                "t4:" + SOURCE_ID + ":video-9"));
        assertEquals(SOURCE_ID, VodSourceIdentityPolicy.sourceIdFromIdentifier(
                "m3u:" + SOURCE_ID + ":https://cdn.example/movie.m3u8"));
    }

    @Test public void extractsSpiderSiteKeyForPersistentPlaybackHealth() {
        assertEquals("spider:csp_Demo", VodSourceIdentityPolicy.sourceIdFromIdentifier(
                "spider:csp_Demo:dmVyc2lvbjE="));
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier("spider::dmVyc2lvbjE="));
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier("spider:csp_Demo"));
    }

    @Test public void rejectsUnknownOrMalformedIdentifiers() {
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier(null));
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier("cctv:abc"));
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier("cms:vodsrc:short:1"));
        assertEquals("", VodSourceIdentityPolicy.sourceIdFromIdentifier("cms:vodsrc:0123456789abcdef01234567"));
    }
}
