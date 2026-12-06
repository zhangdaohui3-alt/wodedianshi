package com.wodedianshi.domain.epg;

import com.wodedianshi.domain.channel.StableKey;

import java.util.HashSet;
import java.util.Set;

/**
 * Resolves opaque XMLTV provider channel IDs only through explicit mappings.
 *
 * <p>EPG display names are deliberately not considered. A provider ID mapped
 * to more than one canonical identity is ambiguous and must not be attached
 * to either channel. Canonical keys use the same persistent key function as
 * the channel catalogue.</p>
 */
public final class XmlTvChannelMappingPolicy {
    public enum Status {
        MATCHED,
        UNMAPPED,
        AMBIGUOUS
    }

    public static final class Mapping {
        public final String providerChannelId;
        public final String canonicalChannelIdentity;

        public Mapping(String providerChannelId, String canonicalChannelIdentity) {
            this.providerChannelId = requireText(providerChannelId, "providerChannelId");
            this.canonicalChannelIdentity = requireText(
                    canonicalChannelIdentity, "canonicalChannelIdentity");
        }
    }

    public static final class Resolution {
        public final Status status;
        public final String canonicalChannelIdentity;
        public final String canonicalChannelKey;

        private Resolution(Status status, String identity) {
            this.status = status;
            this.canonicalChannelIdentity = identity;
            this.canonicalChannelKey = identity == null ? "" : StableKey.channelIdentity(identity);
        }
    }

    private XmlTvChannelMappingPolicy() {}

    /**
     * Uses exact provider-ID equality. No fuzzy matching or display-name fallback.
     * Repeated identical mappings are harmless; conflicting targets fail closed.
     */
    public static Resolution resolve(String providerChannelId, Iterable<Mapping> mappings) {
        String providerId = clean(providerChannelId);
        if (providerId.isEmpty() || mappings == null) {
            return new Resolution(Status.UNMAPPED, null);
        }

        Set<String> identities = new HashSet<>();
        for (Mapping mapping : mappings) {
            if (mapping == null || !providerId.equals(mapping.providerChannelId)) continue;
            identities.add(mapping.canonicalChannelIdentity);
            if (identities.size() > 1) {
                return new Resolution(Status.AMBIGUOUS, null);
            }
        }
        if (identities.isEmpty()) return new Resolution(Status.UNMAPPED, null);
        return new Resolution(Status.MATCHED, identities.iterator().next());
    }

    private static String requireText(String value, String name) {
        String cleaned = clean(value);
        if (cleaned.isEmpty()) throw new IllegalArgumentException(name + " is required");
        return cleaned;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
