package com.wodedianshi.tv;

/**
 * Explicit adapter for M3U catch-up metadata. The lookup must return the exact
 * provider/channel source variant; this class never guesses a URL or source.
 * It resolves an endpoint only and never creates or controls a player.
 */
public final class M3uCatchupProviderResolver
        implements ReplayProviderResolverRegistry.ProviderResolver {
    public static final String RESOLVER_ID = "m3u-catchup-template";

    public interface SourceLookup {
        /** Return a source only when providerId + channelId identifies exactly one route.
         * Return null for unknown or ambiguous matches; never select the first candidate. */
        ChannelSource find(String providerId, String channelId) throws Exception;
    }

    public static final class ChannelSource {
        public final String liveUrl;
        public final String catchupMode;
        public final String catchupSource;
        public final String catchupCorrection;

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource) {
            this(liveUrl,catchupMode,catchupSource,"");
        }

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource,
                String catchupCorrection) {
            this.liveUrl = clean(liveUrl);
            this.catchupMode = clean(catchupMode);
            this.catchupSource = clean(catchupSource);
            this.catchupCorrection = clean(catchupCorrection);
        }
    }

    private final SourceLookup sourceLookup;

    public M3uCatchupProviderResolver(SourceLookup sourceLookup) {
        if (sourceLookup == null) throw new IllegalArgumentException("sourceLookup is required");
        this.sourceLookup = sourceLookup;
    }

    @Override public String resolverId() { return RESOLVER_ID; }

    @Override public String resolve(ReplayRequestPolicy.Request request) throws Exception {
        // The legacy resolver-only request overload can be READY without an EPG
        // provider identity. It must never trigger a best-effort source lookup.
        if (request == null || !request.isReady() || clean(request.providerId).isEmpty()) return "";
        ChannelSource source = sourceLookup.find(request.providerId, request.channelId);
        if (source == null) return "";
        Long correctionMillis = CatchupCorrectionPolicy.parseMillis(source.catchupCorrection);
        if (correctionMillis == null) return "";
        ReplayRequestPolicy.Request corrected =
                ReplayRequestPolicy.withTimeCorrection(request, -correctionMillis);
        if (corrected == null || !corrected.isReady()) return "";
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                source.liveUrl, source.catchupMode, source.catchupSource, corrected);
        return result.isResolved() ? result.endpoint : "";
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}