package com.wodedianshi.tv.db;

import com.wodedianshi.tv.M3uCatchupProviderResolver;
import com.wodedianshi.tv.PlaylistSourceIdentityPolicy;
import java.util.List;

/**
 * Resolves an EPG provider/channel capability to one exact M3U playlist route.
 * Missing, stale or ambiguous mappings fail closed; this class never picks
 * the first backup source and never starts playback.
 */
public final class RoomM3uCatchupSourceLookup
        implements M3uCatchupProviderResolver.SourceLookup {
    private final ReplayProviderCapabilityDao capabilities;
    private final ChannelDao channels;

    public RoomM3uCatchupSourceLookup(ReplayProviderCapabilityDao capabilities,
            ChannelDao channels) {
        if (capabilities == null || channels == null)
            throw new IllegalArgumentException("Room replay lookup dependencies are required");
        this.capabilities = capabilities;
        this.channels = channels;
    }

    @Override public M3uCatchupProviderResolver.ChannelSource find(
            String providerId, String channelId) {
        String provider = clean(providerId), channel = clean(channelId);
        if (provider.isEmpty() || channel.isEmpty()) return null;

        ReplayProviderCapabilityEntity capability = capabilities.get(provider, channel);
        if (capability == null || !capability.enabled
                || !M3uCatchupProviderResolver.RESOLVER_ID.equals(clean(capability.resolverId)))
            return null;
        String playlistSourceId = clean(capability.playlistSourceId);
        if (!PlaylistSourceIdentityPolicy.isUsable(playlistSourceId)) return null;

        List<BackupSourceEntity> rows = channels.getBackupSourcesForChannel(channel);
        if (rows == null || rows.isEmpty()) return null;
        BackupSourceEntity exact = null;
        for (BackupSourceEntity row : rows) {
            if (row == null || !playlistSourceId.equals(clean(row.playlistSourceId))) continue;
            // A feed can contain duplicate entries for one channel. Without a
            // unique route, choosing either template could replay the wrong stream.
            if (exact != null) return null;
            exact = row;
        }
        String catchupMode = clean(exact == null ? "" : exact.catchup);
        boolean generatedMode = "shift".equalsIgnoreCase(catchupMode)
                || "xc".equalsIgnoreCase(catchupMode)
                || "fs".equalsIgnoreCase(catchupMode)
                || "flussonic".equalsIgnoreCase(catchupMode)
                || "flussonic-hls".equalsIgnoreCase(catchupMode)
                || "flussonic-ts".equalsIgnoreCase(catchupMode);
        if (exact == null || clean(exact.url).isEmpty()
                || catchupMode.isEmpty() || (!generatedMode && clean(exact.catchupSource).isEmpty()))
            return null;
        return new M3uCatchupProviderResolver.ChannelSource(
                exact.url, exact.catchup, exact.catchupSource, exact.catchupCorrection);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
