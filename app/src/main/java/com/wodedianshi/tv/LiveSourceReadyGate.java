package com.wodedianshi.tv;

/**
 * UI-owner gate for asynchronous live-source hydration.
 *
 * A Room result is publishable only while the exact request that produced it
 * still owns the gate and the selected channel, catalogue checkpoint, and
 * Activity lifecycle epoch have not changed.
 *
 * This class deliberately does not touch Room, Android views, or decoders.
 * The caller must validate the token before mutating Channel state or acquiring
 * decoder ownership.
 */
public final class LiveSourceReadyGate {
    private long nextGeneration;
    private Request active;

    /** Starts a new request and invalidates every older in-flight result. */
    public synchronized Request begin(String channelIdentity, long catalogueVersion,
            long lifecycleGeneration, String requestedSourceUrl) {
        if (channelIdentity == null || channelIdentity.isEmpty()
                || catalogueVersion <= 0L || lifecycleGeneration < 0L) {
            throw new IllegalArgumentException("invalid live source request identity");
        }
        Request request = new Request(++nextGeneration, channelIdentity,
                catalogueVersion, lifecycleGeneration,
                requestedSourceUrl == null ? "" : requestedSourceUrl);
        active = request;
        return request;
    }

    /**
     * Checks both request ownership and the caller's current UI/catalogue state.
     * Must be called immediately before publishing hydrated sources.
     */
    public synchronized boolean isCurrent(Request request, String currentChannelIdentity,
            long currentCatalogueVersion, long currentLifecycleGeneration,
            String currentRequestedSourceUrl) {
        String currentUrl = currentRequestedSourceUrl == null ? "" : currentRequestedSourceUrl;
        return request != null && request == active
                && request.generation == nextGeneration
                && request.channelIdentity.equals(currentChannelIdentity)
                && request.catalogueVersion == currentCatalogueVersion
                && request.lifecycleGeneration == currentLifecycleGeneration
                && request.requestedSourceUrl.equals(currentUrl);
    }

    /** Completes only the request that still owns the gate. */
    public synchronized boolean complete(Request request) {
        if (request == null || request != active) return false;
        active = null;
        return true;
    }

    /** Invalidates pending work on Activity stop, catalogue replacement, or cancellation. */
    public synchronized void invalidate() {
        ++nextGeneration;
        active = null;
    }

    public synchronized boolean hasPendingRequest() {
        return active != null;
    }

    public static final class Request {
        public final long generation;
        public final String channelIdentity;
        public final long catalogueVersion;
        public final long lifecycleGeneration;
        /** URL identity, not a positional backup-source index. */
        public final String requestedSourceUrl;

        private Request(long generation, String channelIdentity, long catalogueVersion,
                long lifecycleGeneration, String requestedSourceUrl) {
            this.generation = generation;
            this.channelIdentity = channelIdentity;
            this.catalogueVersion = catalogueVersion;
            this.lifecycleGeneration = lifecycleGeneration;
            this.requestedSourceUrl = requestedSourceUrl;
        }
    }
}
