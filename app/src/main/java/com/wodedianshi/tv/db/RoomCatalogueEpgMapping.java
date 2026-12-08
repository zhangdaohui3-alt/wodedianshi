package com.wodedianshi.tv.db;

import com.wodedianshi.domain.epg.XmlTvChannelMappingPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Bridges the authoritative Room catalogue's explicit tvgId values to the
 * XMLTV parser's provider-channel IDs. Channel display names are never used.
 */
public final class RoomCatalogueEpgMapping {
    private RoomCatalogueEpgMapping() {}

    public static XmlTvChannelMappingPolicy.Resolution resolve(
            RoomCatalogueReader.Snapshot snapshot, String providerChannelId) {
        return XmlTvChannelMappingPolicy.resolve(providerChannelId, mappings(snapshot));
    }

    /** A programme attached only to a proven canonical Room channel identity. */
    public static final class MappedProgramme {
        public final String canonicalChannelId;
        public final String providerChannelId;
        public final String catchupId;
        public final String title;
        public final String description;
        public final long startMillis;
        public final long endMillis;

        private MappedProgramme(String canonicalChannelId,
                com.wodedianshi.domain.epg.XmlTvProgrammeParser.Programme programme) {
            this.canonicalChannelId = canonicalChannelId;
            this.providerChannelId = programme.providerChannelId;
            this.catchupId = programme.catchupId;
            this.title = programme.title;
            this.description = programme.description;
            this.startMillis = programme.startMillis;
            this.endMillis = programme.endMillis;
        }
    }

    /** Unmapped and ambiguous programme rows are counted, never guessed onto a channel. */
    public static final class MappingBatch {
        public final List<MappedProgramme> matched;
        public final int unmappedCount;
        public final int ambiguousCount;

        private MappingBatch(List<MappedProgramme> matched, int unmappedCount, int ambiguousCount) {
            this.matched = Collections.unmodifiableList(new ArrayList<>(matched));
            this.unmappedCount = unmappedCount;
            this.ambiguousCount = ambiguousCount;
        }
    }

    public static MappingBatch mapProgrammes(RoomCatalogueReader.Snapshot snapshot,
            List<com.wodedianshi.domain.epg.XmlTvProgrammeParser.Programme> programmes) {
        List<XmlTvChannelMappingPolicy.Mapping> explicitMappings = mappings(snapshot);
        ArrayList<MappedProgramme> matched = new ArrayList<>();
        int unmapped = 0;
        int ambiguous = 0;
        if (programmes != null) {
            for (com.wodedianshi.domain.epg.XmlTvProgrammeParser.Programme programme : programmes) {
                if (programme == null) continue;
                XmlTvChannelMappingPolicy.Resolution resolution =
                        XmlTvChannelMappingPolicy.resolve(programme.providerChannelId, explicitMappings);
                if (resolution.status == XmlTvChannelMappingPolicy.Status.MATCHED) {
                    matched.add(new MappedProgramme(resolution.canonicalChannelIdentity, programme));
                } else if (resolution.status == XmlTvChannelMappingPolicy.Status.AMBIGUOUS) {
                    ambiguous++;
                } else {
                    unmapped++;
                }
            }
        }
        return new MappingBatch(matched, unmapped, ambiguous);
    }

    static List<XmlTvChannelMappingPolicy.Mapping> mappings(
            RoomCatalogueReader.Snapshot snapshot) {
        if (snapshot == null || snapshot.channels == null || snapshot.channels.isEmpty())
            return Collections.emptyList();

        ArrayList<XmlTvChannelMappingPolicy.Mapping> result = new ArrayList<>();
        for (RoomCatalogueReader.ChannelRecord channel : snapshot.channels) {
            if (channel == null || channel.channelId == null || channel.channelId.trim().isEmpty())
                continue;
            // Replay is China-only. Unknown, global and custom scope records
            // must not be silently admitted into the domestic EPG directory.
            // Channel-level legacy TVG identity is accepted only when the
            // actual primary URL itself is explicitly China-scoped. A union
            // of channel scopes is not enough to prove source ownership.
            java.util.Set<String> primaryScopes = channel.backupSourceScopes == null
                    ? null : channel.backupSourceScopes.get(channel.url);
            if (primaryScopes != null && primaryScopes.contains("china"))
                add(result, channel.tvgId, channel.channelId);
            if (channel.backupSourceReplay == null || channel.backupSourceScopes == null) continue;
            for (Map.Entry<String, RoomCatalogueWriter.SourceReplayMetadata> entry
                    : channel.backupSourceReplay.entrySet()) {
                java.util.Set<String> sourceScopes = channel.backupSourceScopes.get(entry.getKey());
                if (sourceScopes == null || !sourceScopes.contains("china")) continue;
                RoomCatalogueWriter.SourceReplayMetadata metadata = entry.getValue();
                if (metadata != null) add(result, metadata.tvgId, channel.channelId);
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static void add(List<XmlTvChannelMappingPolicy.Mapping> mappings,
            String providerId, String channelId) {
        if (providerId == null || providerId.trim().isEmpty()) return;
        mappings.add(new XmlTvChannelMappingPolicy.Mapping(providerId.trim(), channelId.trim()));
    }
}
