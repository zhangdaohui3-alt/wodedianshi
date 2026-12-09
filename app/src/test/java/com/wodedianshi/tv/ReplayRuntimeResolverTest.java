package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

/** Guards the distinction between channel-level and exact source-level EPG identities. */
public class ReplayRuntimeResolverTest {
    @Test public void exactLiveRouteTvgIdWinsOverChannelAggregateId() {
        assertEquals("provider-route-cctv1",
                ReplayRuntimeResolver.liveRouteTvgId("provider-route-cctv1", "channel-default"));
    }

    @Test public void channelTvgIdIsFallbackWhenRouteMetadataHasNoId() {
        assertEquals("channel-default",
                ReplayRuntimeResolver.liveRouteTvgId("", "channel-default"));
    }

    @Test public void missingIdsRemainMissingRatherThanBeingGuessedFromDisplayName() {
        assertEquals("", ReplayRuntimeResolver.liveRouteTvgId("", ""));
    }
}
