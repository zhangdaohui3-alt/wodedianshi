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
        public final String catchupDays;

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource) {
            this(liveUrl,catchupMode,catchupSource,"");
        }

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource,
                String catchupCorrection) {
            this(liveUrl, catchupMode, catchupSource, catchupCorrection, "");
        }

        public ChannelSource(String liveUrl, String catchupMode, String catchupSource,
                String catchupCorrection, String catchupDays) {
            this.liveUrl = clean(liveUrl);
            this.catchupMode = clean(catchupMode);
            this.catchupSource = clean(catchupSource);
            this.catchupCorrection = clean(catchupCorrection);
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
        if (source == null) return "";
        Long correctionMillis = CatchupCorrectionPolicy.parseMillis(source.catchupCorrection);
        if (correctionMillis == null) return "";
        ReplayRequestPolicy.Request corrected =
                ReplayRequestPolicy.withTimeCorrection(request, -correctionMillis);
        if (corrected == null || !corrected.isReady()) return "";
        Long playlistRetention = playlistRetentionMillis(source.catchupDays);
        if (playlistRetention == null) return "";
        if (playlistRetention > 0L) {
            corrected = ReplayRequestPolicy.withAdditionalRetention(corrected, playlistRetention);
            if (corrected == null || !corrected.isReady()) return "";
        }
        M3uCatchupTemplatePolicy.Result result = M3uCatchupTemplatePolicy.resolve(
                source.liveUrl, source.catchupMode, source.catchupSource, corrected);
        return result.isResolved() ? result.endpoint : "";
    }

    /** Returns 0 when the playlist does not declare a window, null when malformed. */
    private static Long playlistRetentionMillis(String catchupDays) {
        String value = clean(catchupDays);
        if (value.isEmpty()) return 0L;
        if (!value.matches("[0-9]{1,5}")) return false;
        try {
            long days = Long.parseLong(value);
            if (days < 1L || days > 36500L) return false;
            return Math.multiplyExact(days, 86_400_000L);
        } catch (NumberFormatException | ArithmeticException invalid) {
            return null;
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}