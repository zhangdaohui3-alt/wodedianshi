package com.wodedianshi.domain.epg;

import com.wodedianshi.domain.channel.StableKey;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class XmlTvChannelMappingPolicyTest {
    @Test public void resolvesOnlyAnExactExplicitProviderId() {
        XmlTvChannelMappingPolicy.Resolution result = XmlTvChannelMappingPolicy.resolve(
                "cctv1",
                Collections.singletonList(new XmlTvChannelMappingPolicy.Mapping(
                        "cctv1", "CCTV-1|cctv")));
        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
        assertEquals("CCTV-1|cctv", result.canonicalChannelIdentity);
        assertEquals(StableKey.channelIdentity("CCTV-1|cctv"), result.canonicalChannelKey);
    }

    @Test public void doesNotGuessFromDisplayNameOrCaseFoldProviderIds() {
        XmlTvChannelMappingPolicy.Resolution result = XmlTvChannelMappingPolicy.resolve(
                "CCTV1",
                Collections.singletonList(new XmlTvChannelMappingPolicy.Mapping(
                        "cctv1", "CCTV-1|cctv")));
        assertEquals(XmlTvChannelMappingPolicy.Status.UNMAPPED, result.status);
        assertEquals("", result.canonicalChannelKey);
    }

    @Test public void conflictingProviderMappingsAreAmbiguous() {
        XmlTvChannelMappingPolicy.Resolution result = XmlTvChannelMappingPolicy.resolve(
                "cctv1", Arrays.asList(
                        new XmlTvChannelMappingPolicy.Mapping("cctv1", "CCTV-1|cctv"),
                        new XmlTvChannelMappingPolicy.Mapping("cctv1", "CCTV-10|cctv")));
        assertEquals(XmlTvChannelMappingPolicy.Status.AMBIGUOUS, result.status);
        assertNull(result.canonicalChannelIdentity);
        assertEquals("", result.canonicalChannelKey);
    }

    @Test public void repeatedIdenticalMappingsRemainMatched() {
        XmlTvChannelMappingPolicy.Resolution result = XmlTvChannelMappingPolicy.resolve(
                "cctv1", Arrays.asList(
                        new XmlTvChannelMappingPolicy.Mapping("cctv1", "CCTV-1|cctv"),
                        new XmlTvChannelMappingPolicy.Mapping("cctv1", "CCTV-1|cctv")));
        assertEquals(XmlTvChannelMappingPolicy.Status.MATCHED, result.status);
    }

    @Test public void rejectsBlankMappingValues() {
        try {
            new XmlTvChannelMappingPolicy.Mapping(" ", "CCTV-1|cctv");
            fail("blank provider IDs must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("providerChannelId"));
        }
    }
}
