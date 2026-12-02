package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;

public class ReplayProviderResolverRegistryTest {
    private ReplayRequestPolicy.Request request() {
        return ReplayRequestPolicy.create("demo", "cctv1", "p1", 1000L, 5000L, 3000L, 86400000L);
    }
    private ReplayProviderResolverRegistry.ProviderResolver resolver(final String value) {
        return new ReplayProviderResolverRegistry.ProviderResolver() {
            public String providerId() { return "demo"; }
            public String resolve(ReplayRequestPolicy.Request request) { return value; }
        };
    }
    @Test public void resolvesHttpEndpoint() {
        ReplayProviderResolverRegistry registry = new ReplayProviderResolverRegistry(
                Collections.singletonList(resolver("https://replay.example/live.m3u8?token=x")));
        assertTrue(registry.resolve(request()).isResolved());
    }
    @Test public void rejectsUnsupportedProvider() {
        assertEquals(ReplayProviderResolverRegistry.Status.UNSUPPORTED_PROVIDER,
                new ReplayProviderResolverRegistry(Collections.<ReplayProviderResolverRegistry.ProviderResolver>emptyList())
                        .resolve(request()).status);
    }
    @Test public void rejectsNonReadyRequest() {
        ReplayRequestPolicy.Request invalid = ReplayRequestPolicy.create("", "c", "p", 1000L, 5000L, 3000L, 10000L);
        assertEquals(ReplayProviderResolverRegistry.Status.INVALID_REQUEST,
                new ReplayProviderResolverRegistry(Collections.singletonList(resolver("https://a.example/x")))
                        .resolve(invalid).status);
    }
    @Test public void rejectsCredentialsAndNonHttpSchemes() {
        assertEquals(ReplayProviderResolverRegistry.Status.INVALID_ENDPOINT,
                new ReplayProviderResolverRegistry(Collections.singletonList(resolver("https://user:pass@a.example/x")))
                        .resolve(request()).status);
        assertEquals(ReplayProviderResolverRegistry.Status.INVALID_ENDPOINT,
                new ReplayProviderResolverRegistry(Collections.singletonList(resolver("file:///tmp/a")))
                        .resolve(request()).status);
    }
    @Test public void isolatesProviderException() {
        ReplayProviderResolverRegistry.ProviderResolver broken = new ReplayProviderResolverRegistry.ProviderResolver() {
            public String providerId() { return "demo"; }
            public String resolve(ReplayRequestPolicy.Request request) throws Exception { throw new Exception("offline"); }
        };
        assertEquals(ReplayProviderResolverRegistry.Status.PROVIDER_FAILURE,
                new ReplayProviderResolverRegistry(Collections.singletonList(broken)).resolve(request()).status);
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsDuplicateProviders() {
        new ReplayProviderResolverRegistry(Arrays.asList(resolver("https://a.example/x"), resolver("https://b.example/x")));
    }
    @Test public void distinguishesEmptyEndpoint() {
        assertEquals(ReplayProviderResolverRegistry.Status.EMPTY_ENDPOINT,
                new ReplayProviderResolverRegistry(Collections.singletonList(resolver(" "))).resolve(request()).status);
    }

    @Test public void dispatchesByResolverIdWhenItDiffersFromProviderId() {
        final java.util.List<String> seen = new java.util.ArrayList<String>();
        ReplayProviderResolverRegistry.ProviderResolver resolver =
                new ReplayProviderResolverRegistry.ProviderResolver() {
                    @Override public String providerId() { return "migu-epg"; }
                    @Override public String resolverId() { return "migu-catchup-v1"; }
                    @Override public String resolve(ReplayRequestPolicy.Request request) {
                        seen.add(request.providerId + "|" + request.resolverId);
                        return "https://replay.example/migu.m3u8";
                    }
                };
        ReplayRequestPolicy.Request request = ReplayRequestPolicy.create(
                "migu-epg", "migu-catchup-v1", "cctv1", "programme-7",
                1000L, 5000L, 3000L, 86400000L);
        ReplayProviderResolverRegistry.Result result =
                new ReplayProviderResolverRegistry(Collections.singletonList(resolver)).resolve(request);
        assertTrue(result.isResolved());
        assertEquals("migu-epg", result.providerId);
        assertEquals(Collections.singletonList("migu-epg|migu-catchup-v1"), seen);
    }
}
