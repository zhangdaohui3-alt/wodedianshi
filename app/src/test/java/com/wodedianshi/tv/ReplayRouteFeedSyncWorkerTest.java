package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class ReplayRouteFeedSyncWorkerTest {
    @Test public void acceptsOnlyStableFeedIds() {
        assertTrue(ReplayRouteFeedSyncWorker.isValidFeedId("superitv-reference"));
        assertTrue(ReplayRouteFeedSyncWorker.isValidFeedId("provider_01.v2"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedId(""));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedId("../other-feed"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedId("feed id"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedId("-starts-with-dash"));
    }

    @Test public void feedUrlMustBeHttpsWithoutEmbeddedCredentialsOrFragment() {
        assertTrue(ReplayRouteFeedSyncWorker.isValidFeedUrl(
                "https://provider.example/replay/routes.json"));
        assertTrue(ReplayRouteFeedSyncWorker.isValidFeedUrl(
                "https://provider.example/api?token=public-feed-token"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedUrl(
                "http://provider.example/replay/routes.json"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedUrl(
                "https://user:password@provider.example/routes.json"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedUrl(
                "https://provider.example/routes.json#fragment"));
        assertFalse(ReplayRouteFeedSyncWorker.isValidFeedUrl("not a url"));
    }

    @Test public void transientHttpStatusesRetryButPermanentClientErrorsDoNot() {
        assertTrue(ReplayRouteFeedSyncWorker.isRetryableStatus(408));
        assertTrue(ReplayRouteFeedSyncWorker.isRetryableStatus(429));
        assertTrue(ReplayRouteFeedSyncWorker.isRetryableStatus(503));
        assertFalse(ReplayRouteFeedSyncWorker.isRetryableStatus(400));
        assertFalse(ReplayRouteFeedSyncWorker.isRetryableStatus(404));
        assertFalse(ReplayRouteFeedSyncWorker.isRetryableStatus(200));
    }
}
