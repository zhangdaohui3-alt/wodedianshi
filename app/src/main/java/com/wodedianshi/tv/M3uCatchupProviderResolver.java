package com.wodedianshi.tv;

/**
 * Explicit adapter for M3U catch-up metadata. The lookup must return the exact
 * provider/channel source variant; this class never guesses a URL or source.
 * It resolves an endpoint only and never creates or controls a player.
 */
public final class M3uCatchupProviderResolver
        implements ReplayProviderResolverRegistry.ProviderResolver {
    public static final String RESOLVER_ID = "m3u-catchup-template";
    private static final long DAY_MILLIS = 24L * 60L * 60L * 1000L;
    private static final long MAX_CATCHUP_DAYS = 36500L;

    public interface SourceLookup {
        /** Return a source only when providerId + channelId identifies exactly one route.
         * Return null for unknown or ambiguous matches; never select the first candidate. */
        ChannelSource find(String providerId, String channelId) throws Exception;
    }

    public static final class ChannelSource {
        public final String liveUrl;
        public final String catchupMode;
        public final String catchupSource;
        /** Optional M3U catchup-days limit; empty means no additional playlist limit. */
        public final String catchupDays;

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource) {
            this(liveUrl, catchupMode, catchupSource, "");
        }

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource,
                String catchupDays) {
            this.liveUrl = clean(liveUrl);
            this.catchupMode = clean(catchupMode);
            this.catchupSource = clean(catchupSource);
            this.catchupDays = clean(catchupDays);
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
        if (source == null || !withinPlaylistRetention(source.catchupDays, request)) return "";
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                source.liveUrl, source.catchupMode, source.catchupSource, request);
        return result.isResolved() ? result.endpoint : "";
    }

    /**
     * A playlist's catchup-days is an upper bound, not a replacement for the
     * explicitly configured provider retention. Never advertise a programme
     * whose requested start predates the actual M3U window.
     */
    private static boolean withinPlaylistRetention(String catchupDays,
            ReplayRequestPolicy.Request request) {
        String value = clean(catchupDays);
        if (value.isEmpty()) return true;
        final long days;
        try {
            days = Long.parseLong(value);
        } catch (NumberFormatException invalid) {
            return false;
        }
        if (days <= 0L || days > MAX_CATCHUP_DAYS) return false;
        long retentionMillis = days * DAY_MILLIS;
        long cutoff = request.nowMillis > retentionMillis
                ? request.nowMillis - retentionMillis : 0L;
        return request.requestStartMillis >= cutoff;
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
