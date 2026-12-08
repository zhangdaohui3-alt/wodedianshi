package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class M3uCatchupProviderResolverTest {
    private static ReplayRequestPolicy.Request request() {
        return ReplayRequestPolicy.create("epg-provider-A", "m3u-catchup-template", "cctv1", "programme-1",
                90000L, 120000L, 100000L, 60000L);
    }

    @Test public void resolvesOnlyTheExactProviderChannelSource() throws Exception {
        final String[] lookedUp = new String[2];
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) -> {
            lookedUp[0] = provider;
            lookedUp[1] = channel;
            return new M3uCatchupProviderResolver.ChannelSource(
                    "https://example.test/live.m3u8", "append", "utc={utc}&duration={duration}");
        });
        String endpoint = resolver.resolve(request());
        assertEquals("epg-provider-A", lookedUp[0]);
        assertEquals("cctv1", lookedUp[1]);
        assertEquals("https://example.test/live.m3u8?utc=90&duration=10", endpoint);
    }

    @Test public void appliesKodiCatchupCorrectionToProgrammeAndCurrentTimeTokens() throws Exception {
        ReplayRequestPolicy.Request dated = ReplayRequestPolicy.create(
                "provider", M3uCatchupProviderResolver.RESOLVER_ID, "c1", "p1",
                1700000000000L, 1700003600000L, 1700004000000L, 86400000L);
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) ->
                new M3uCatchupProviderResolver.ChannelSource(
                        "https://example.test/live.m3u8", "append",
                        "?utc={utc}&lutc={lutc}", "-4.0"));
        assertEquals("https://example.test/live.m3u8?utc=1699985600&lutc=1699989600",
                resolver.resolve(dated));
    }

    @Test public void invalidCatchupCorrectionFailsClosed() throws Exception {
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) ->
                new M3uCatchupProviderResolver.ChannelSource(
                        "https://example.test/live.m3u8", "append", "?utc={utc}", "14.01"));
        assertEquals("", resolver.resolve(request()));
    }

    @Test public void missingSourceDoesNotInventAnEndpoint() throws Exception {
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) -> null);
        assertEquals("", resolver.resolve(request()));
    }

    @Test public void unsupportedModeDoesNotFallBackToGuessedUrl() throws Exception {
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) ->
                new M3uCatchupProviderResolver.ChannelSource(
                        "https://example.test/live.m3u8", "shift", "{utc}"));
        assertEquals("", resolver.resolve(request()));
    }

    @Test public void registryRejectsUnsafeResolvedEndpoint() {
        ReplayProviderResolverRegistry registry = new ReplayProviderResolverRegistry(
                java.util.Collections.singletonList(new M3uCatchupProviderResolver(
                        (provider, channel) -> new M3uCatchupProviderResolver.ChannelSource(
                                "https://example.test/live.m3u8", "default", "javascript:alert(1)"))));
        ReplayProviderResolverRegistry.Result result = registry.resolve(request());
        assertEquals(ReplayProviderResolverRegistry.Status.EMPTY_ENDPOINT, result.status);
    }
    @Test public void missingProviderIdentityFailsClosedWithoutLookup() throws Exception {
        final boolean[] called = {false};
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) -> {
            called[0] = true;
            return new M3uCatchupProviderResolver.ChannelSource(
                    "https://example.test/live.m3u8", "append", "utc={utc}");
        });
        ReplayRequestPolicy.Request legacy = ReplayRequestPolicy.create(
                "m3u-catchup-template", "cctv1", "programme-1", 90000L, 120000L, 100000L, 60000L);
        assertTrue(legacy.isReady());
        assertEquals("", resolver.resolve(legacy));
        assertFalse(called[0]);
    }

    @Test public void ambiguousProviderChannelLookupMustReturnNoSource() throws Exception {
        // SourceLookup's contract represents zero OR multiple route matches as null.
        M3uCatchupProviderResolver resolver = new M3uCatchupProviderResolver((provider, channel) -> null);
        assertEquals("", resolver.resolve(request()));
    }

}