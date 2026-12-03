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
        ChannelSource find(String providerId, String channelId) throws Exception;
    }

    public static final class ChannelSource {
        public final String liveUrl;
        public final String catchupMode;
        public final String catchupSource;

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource) {
            this.liveUrl = clean(liveUrl);
            this.catchupMode = clean(catchupMode);
            this.catchupSource = clean(catchupSource);
        }
    }

    private final SourceLookup sourceLookup;

    public M3uCatchupProviderResolver(SourceLookup sourceLookup) {
        if (sourceLookup == null) throw new IllegalArgumentException("sourceLookup is required");
        this.sourceLookup = sourceLookup;
    }

    @Override public String resolverId() { return RESOLVER_ID; }

    @Override public String resolve(ReplayRequestPolicy.Request request) throws Exception {
        if (request == null || !request.isReady()) return "";
        ChannelSource source = sourceLookup.find(request.providerId, request.channelId);
        if (source == null) return "";
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                source.liveUrl, source.catchupMode, source.catchupSource, request);
        return result.isResolved() ? result.endpoint : "";
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}