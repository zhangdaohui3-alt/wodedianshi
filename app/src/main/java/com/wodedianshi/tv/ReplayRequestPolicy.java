package com.wodedianshi.tv;

/** Validates programme bounds and retention before a provider resolver is called. */
public final class ReplayRequestPolicy {
    private ReplayRequestPolicy() {}

    public enum Status {
        READY, INVALID_PROVIDER, INVALID_RESOLVER, INVALID_CHANNEL, INVALID_PROGRAMME,
        INVALID_TIME_RANGE, FUTURE_PROGRAMME, OUTSIDE_RETENTION, INVALID_RETENTION
    }

    public static final class Request {
        public final Status status;
        public final String providerId, resolverId, channelId, programmeId;
        public final long programmeStartMillis, programmeEndMillis;
        public final long requestStartMillis, requestEndMillis, retentionCutoffMillis, nowMillis;

        private Request(Status status, String providerId, String resolverId, String channelId,
                String programmeId, long programmeStartMillis, long programmeEndMillis,
                long requestStartMillis, long requestEndMillis, long retentionCutoffMillis,
                long nowMillis) {
            this.status = status;
            this.providerId = providerId;
            this.resolverId = resolverId;
            this.channelId = channelId;
            this.programmeId = programmeId;
            this.programmeStartMillis = programmeStartMillis;
            this.programmeEndMillis = programmeEndMillis;
            this.requestStartMillis = requestStartMillis;
            this.requestEndMillis = requestEndMillis;
            this.retentionCutoffMillis = retentionCutoffMillis;
            this.nowMillis = nowMillis;
        }

        public boolean isReady() { return status == Status.READY; }
    }

    /** Compatibility overload for callers whose provider and resolver IDs are identical/unknown. */
    public static Request create(String resolverId, String channelId, String programmeId,
            long programmeStartMillis, long programmeEndMillis, long nowMillis,
            long retentionMillis) {
        return create("", resolverId, channelId, programmeId, programmeStartMillis,
                programmeEndMillis, nowMillis, retentionMillis, false);
    }

    /** Provider-aware path keeps the EPG source identity separate from its URL resolver. */
    public static Request create(String providerId, String resolverId, String channelId,
            String programmeId, long programmeStartMillis, long programmeEndMillis,
            long nowMillis, long retentionMillis) {
        return create(providerId, resolverId, channelId, programmeId, programmeStartMillis,
                programmeEndMillis, nowMillis, retentionMillis, true);
    }

    private static Request create(String providerId, String resolverId, String channelId,
            String programmeId, long programmeStartMillis, long programmeEndMillis,
            long nowMillis, long retentionMillis, boolean requireProvider) {
        String p = clean(providerId), r = clean(resolverId), c = clean(channelId), g = clean(programmeId);
        if (requireProvider && p.isEmpty()) return failed(Status.INVALID_PROVIDER, p, r, c, g);
        if (r.isEmpty()) return failed(Status.INVALID_RESOLVER, p, r, c, g);
        if (c.isEmpty()) return failed(Status.INVALID_CHANNEL, p, r, c, g);
        if (g.isEmpty()) return failed(Status.INVALID_PROGRAMME, p, r, c, g);
        if (programmeStartMillis <= 0L || programmeEndMillis <= programmeStartMillis || nowMillis <= 0L)
            return failed(Status.INVALID_TIME_RANGE, p, r, c, g);
        if (retentionMillis <= 0L) return failed(Status.INVALID_RETENTION, p, r, c, g);
        if (programmeStartMillis > nowMillis) return failed(Status.FUTURE_PROGRAMME, p, r, c, g);
        long cutoff = nowMillis >= retentionMillis ? nowMillis - retentionMillis : 0L;
        if (programmeEndMillis <= cutoff) return failed(Status.OUTSIDE_RETENTION, p, r, c, g);
        long start = Math.max(programmeStartMillis, cutoff);
        long end = Math.min(programmeEndMillis, nowMillis);
        if (end <= start) return failed(Status.INVALID_TIME_RANGE, p, r, c, g);
        return new Request(Status.READY, p, r, c, g, programmeStartMillis,
                programmeEndMillis, start, end, cutoff, nowMillis);
    }

    /**
     * Whether this source can resolve an archive without an explicit URL template.
     * Plain default/append modes require a provider-owned catchup-source; accepting
     * them without one would make the directory advertise a guessed replay route.
     */
    public static boolean hasReplayWindow(String mode, String catchupSource) {
        String value = clean(mode).toLowerCase(java.util.Locale.ROOT);
        boolean generated = "shift".equals(value) || "timeshift".equals(value)
                || "xc".equals(value) || "xtream".equals(value) || "fs".equals(value)
                || value.startsWith("flussonic");
        boolean templated = "default".equals(value) || "append".equals(value);
        return generated || (templated && !clean(catchupSource).isEmpty());
    }

    /**
     * Returns the oldest programme window worth querying for this channel.
     * Invalid source retention values are ignored; the normal one-day guide
     * window remains the safe fallback when no usable provider metadata exists.
     */
    public static long windowStartMillis(long nowMillis, Iterable<String> retentionDays) {
        if (nowMillis <= 0L) return 0L;
        long days = 1L;
        if (retentionDays != null) {
            for (String value : retentionDays) {
                if (value == null) continue;
                try {
                    long candidate = Long.parseLong(value.trim());
                    if (candidate > days && candidate <= 365L) days = candidate;
                } catch (NumberFormatException ignored) {
                    // One malformed feed must not suppress other valid routes.
                }
            }
        }
        return nowMillis - days * 86400000L;
    }

    private static Request failed(Status status, String providerId, String resolverId,
            String channelId, String programmeId) {
        return new Request(status, providerId, resolverId, channelId, programmeId,
                0L, 0L, 0L, 0L, 0L, 0L);
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}