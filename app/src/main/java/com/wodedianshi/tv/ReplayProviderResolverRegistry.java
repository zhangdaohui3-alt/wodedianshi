package com.wodedianshi.tv;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Resolver plug-in boundary for replay URL resolution.
 * Implementations return a URL rather than starting playback. Network, parsing
 * and player lifecycles stay outside policy.
 */
public final class ReplayProviderResolverRegistry {
    private static final int MAX_ENDPOINT_LENGTH = 8192;
    private final Map<String, ProviderResolver> resolvers;

    public enum Status {
        RESOLVED, INVALID_REQUEST, UNSUPPORTED_PROVIDER, EMPTY_ENDPOINT,
        INVALID_ENDPOINT, PROVIDER_FAILURE
    }

    public interface ProviderResolver {
        /** Upstream EPG/source identity used for programme IDs and failover. */
        String providerId();
        /** Internal resolver implementation key; defaults to providerId for legacy adapters. */
        default String resolverId() { return providerId(); }
        String resolve(ReplayRequestPolicy.Request request) throws Exception;
    }

    public static final class Result {
        public final Status status;
        public final String providerId;
        public final String endpoint;
        private Result(Status status, String providerId, String endpoint) {
            this.status = status;
            this.providerId = providerId;
            this.endpoint = endpoint;
        }
        public boolean isResolved() { return status == Status.RESOLVED; }
    }

    public ReplayProviderResolverRegistry(Iterable<ProviderResolver> providers) {
        Map<String, ProviderResolver> copy = new LinkedHashMap<String, ProviderResolver>();
        if (providers != null) {
            for (ProviderResolver resolver : providers) {
                if (resolver == null) continue;
                String id = clean(resolver.resolverId());
                if (id.isEmpty()) throw new IllegalArgumentException("Resolver id is empty");
                if (copy.containsKey(id)) throw new IllegalArgumentException("Duplicate replay resolver: " + id);
                copy.put(id, resolver);
            }
        }
        resolvers = Collections.unmodifiableMap(copy);
    }

    public Result resolve(ReplayRequestPolicy.Request request) {
        if (request == null || !request.isReady() || clean(request.resolverId).isEmpty()) {
            return result(Status.INVALID_REQUEST, request == null ? "" : request.providerId, "");
        }
        ProviderResolver resolver = resolvers.get(clean(request.resolverId));
        if (resolver == null) return result(Status.UNSUPPORTED_PROVIDER, request.providerId, "");
        final String raw;
        try {
            raw = resolver.resolve(request);
        } catch (Exception ignored) {
            return result(Status.PROVIDER_FAILURE, request.providerId, "");
        }
        String endpoint = clean(raw);
        if (endpoint.isEmpty()) return result(Status.EMPTY_ENDPOINT, request.providerId, "");
        if (!isSafeHttpEndpoint(endpoint)) return result(Status.INVALID_ENDPOINT, request.providerId, "");
        return result(Status.RESOLVED, request.providerId, endpoint);
    }

    private static boolean isSafeHttpEndpoint(String value) {
        if (value.length() > MAX_ENDPOINT_LENGTH) return false;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getRawUserInfo() == null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static Result result(Status status, String provider, String endpoint) {
        return new Result(status, clean(provider), endpoint);
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
