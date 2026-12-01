package com.wodedianshi.tv;

/**
 * Explicit, provider-neutral replay capability contract.
 *
 * Capability is configuration/metadata, not proof that a replay endpoint works.
 * A resolver must still resolve and validate a concrete request before playback.
 */
public final class ReplayCapabilityPolicy {
    private ReplayCapabilityPolicy() {}

    public enum Status {
        ENABLED,
        UNKNOWN_OR_DISABLED,
        INVALID_PROVIDER,
        INVALID_CHANNEL,
        INVALID_RETENTION,
        INVALID_RESOLVER
    }

    public static final class Capability {
        public final Status status;
        public final String providerId;
        public final String channelId;
        public final String resolverId;
        public final long retentionMillis;

        private Capability(Status status, String providerId, String channelId,
                String resolverId, long retentionMillis) {
            this.status = status;
            this.providerId = providerId;
            this.channelId = channelId;
            this.resolverId = resolverId;
            this.retentionMillis = retentionMillis;
        }

        public boolean isEnabled() {
            return status == Status.ENABLED;
        }
    }

    /** Unknown/absent support fails closed. All identifiers are trimmed. */
    public static Capability resolve(String providerId, String channelId,
            String resolverId, long retentionMillis, boolean explicitlyEnabled) {
        String provider = clean(providerId);
        String channel = clean(channelId);
        String resolver = clean(resolverId);

        if (provider.isEmpty()) return unavailable(Status.INVALID_PROVIDER, provider, channel, resolver);
        if (channel.isEmpty()) return unavailable(Status.INVALID_CHANNEL, provider, channel, resolver);
        if (!explicitlyEnabled) return unavailable(Status.UNKNOWN_OR_DISABLED, provider, channel, resolver);
        if (retentionMillis <= 0L) return unavailable(Status.INVALID_RETENTION, provider, channel, resolver);
        if (resolver.isEmpty()) return unavailable(Status.INVALID_RESOLVER, provider, channel, resolver);

        return new Capability(Status.ENABLED, provider, channel, resolver, retentionMillis);
    }

    private static Capability unavailable(Status status, String provider, String channel, String resolver) {
        return new Capability(status, provider, channel, resolver, 0L);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
