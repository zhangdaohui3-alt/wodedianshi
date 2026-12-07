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

    /** Clip the request to an additional provider retention window without discarding its available tail. */
    static Request withAdditionalRetention(Request request, long retentionMillis) {
        if (request == null || !request.isReady() || retentionMillis <= 0L) return null;
        long cutoff = request.nowMillis >= retentionMillis
                ? request.nowMillis - retentionMillis : 0L;
        long start = Math.max(request.requestStartMillis, cutoff);
        if (request.requestEndMillis <= start) return null;
        return new Request(Status.READY, request.providerId, request.resolverId,
                request.channelId, request.programmeId, request.programmeStartMillis,
                request.programmeEndMillis, start, request.requestEndMillis,
                Math.max(request.retentionCutoffMillis, cutoff), request.nowMillis);
    }

    /** Shift all request timestamps together so programme duration and offsets remain stable. */
    static Request withTimeCorrection(Request request, long correctionMillis) {
        if (request == null || !request.isReady()) return null;
        if (correctionMillis == 0L) return request;
        try {
            return new Request(Status.READY, request.providerId, request.resolverId,
                    request.channelId, request.programmeId,
                    Math.addExact(request.programmeStartMillis, correctionMillis),
                    Math.addExact(request.programmeEndMillis, correctionMillis),
                    Math.addExact(request.requestStartMillis, correctionMillis),
                    Math.addExact(request.requestEndMillis, correctionMillis),
                    Math.addExact(request.retentionCutoffMillis, correctionMillis),
                    Math.addExact(request.nowMillis, correctionMillis));
        } catch (ArithmeticException overflow) {
            return failed(Status.INVALID_TIME_RANGE, request.providerId, request.resolverId,
                    request.channelId, request.programmeId);
        }
    }

    private static Request failed(Status status, String providerId, String resolverId,
            String channelId, String programmeId) {
        return new Request(status, providerId, resolverId, channelId, programmeId,
                0L, 0L, 0L, 0L, 0L, 0L);
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}