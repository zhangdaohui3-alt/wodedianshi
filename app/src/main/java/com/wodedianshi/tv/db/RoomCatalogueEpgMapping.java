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

    static List<XmlTvChannelMappingPolicy.Mapping> mappings(
            RoomCatalogueReader.Snapshot snapshot) {
        if (snapshot == null || snapshot.channels == null || snapshot.channels.isEmpty())
            return Collections.emptyList();

        ArrayList<XmlTvChannelMappingPolicy.Mapping> result = new ArrayList<>();
        for (RoomCatalogueReader.ChannelRecord channel : snapshot.channels) {
            if (channel == null || channel.channelId == null || channel.channelId.trim().isEmpty())
                continue;
            add(result, channel.tvgId, channel.channelId);
            if (channel.backupSourceReplay == null) continue;
            for (Map.Entry<String, RoomCatalogueWriter.SourceReplayMetadata> entry
                    : channel.backupSourceReplay.entrySet()) {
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
