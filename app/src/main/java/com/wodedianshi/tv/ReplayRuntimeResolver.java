package com.wodedianshi.tv;

import android.content.Context;
import com.wodedianshi.tv.db.BackupSourceEntity;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * Room-backed adapter from the active channel/source snapshot to replay candidates.
 *
 * <p>This class only resolves user-owned EPG and M3U metadata. It does not own a
 * player or mutate playback state; MainActivity remains the sole playback owner.</p>
 */
public final class ReplayRuntimeResolver {
    private ReplayRuntimeResolver() {}

    /** Reads only programmes with at least one exact, China-scoped replay route. */
    public static List<ReplayProgrammeCatalog.Programme> readPlayableWindow(
            Context context, String canonicalChannelId,
            long windowStartMillis, long windowEndMillis, long nowMillis) {
        if (context == null || empty(canonicalChannelId) || windowEndMillis <= windowStartMillis
                || nowMillis <= 0L) return Collections.emptyList();
        try {
            ChannelEntity channel = RoomDatabaseProvider.get(context.getApplicationContext())
                    .channelDao().getChannelById(canonicalChannelId);
            if (channel == null) return Collections.emptyList();
            List<ReplayProgrammeCatalog.SourceRoute> routes =
                    readExactRoutes(context, canonicalChannelId);
            if (routes.isEmpty()) return Collections.emptyList();
            return ReplayProgrammeCatalog.readPlayableWindow(context, canonicalChannelId,
                    windowStartMillis, windowEndMillis, routes, nowMillis);
        } catch (RuntimeException failure) {
            android.util.Log.w("MyTVReplay", "programme window lookup failed", failure);
            return Collections.emptyList();
        }
    }

    /** One channel row in the China-first replay directory. */
    public static final class ReplayChannel {
        public final String canonicalChannelId;
        public final String name;
        public final String tvgId;
        public final int programmeCount;
        public ReplayChannel(String canonicalChannelId,String name,String tvgId,int programmeCount) {
            this.canonicalChannelId=canonicalChannelId;
            this.name=name;
            this.tvgId=tvgId;
            this.programmeCount=programmeCount;
        }
    }

    /**
     * Builds the all-channel replay directory from EPG coverage intersected with
     * exact, China-scoped catch-up source ownership. EPG presence alone never
     * advertises a channel as playable.
     */
    public static List<ReplayChannel> readPlayableChannels(
            Context context,long windowStartMillis,long windowEndMillis,long nowMillis) {
        if(context==null||windowEndMillis<=windowStartMillis||nowMillis<=0L)
            return Collections.emptyList();
        ArrayList<ReplayChannel> result=new ArrayList<>();
        try {
            Context app=context.getApplicationContext();
            List<String> channelIds=com.wodedianshi.tv.db.EpgProgrammeStore.readChannelIds(
                    app,windowStartMillis,windowEndMillis);
            com.wodedianshi.tv.db.ChannelDao dao =
                    RoomDatabaseProvider.get(app).channelDao();
            // SQLite bind limits are deliberately avoided by keeping each
            // directory batch small. Channel rows and source ownership are
            // fetched together instead of issuing two queries per EPG channel.
            for (int offset = 0; offset < channelIds.size();) {
                int start = offset;
                int end = ReplayDirectoryBatchPolicy.endIndex(channelIds.size(), start);
                // Advance before any empty-page continue so malformed EPG IDs
                // cannot leave the directory worker spinning on the same page.
                offset = end;
                ArrayList<String> batchIds = new ArrayList<>(channelIds.subList(start, end));
                batchIds.removeIf(ReplayRuntimeResolver::empty);
                if (batchIds.isEmpty()) continue;

                java.util.HashMap<String, ChannelEntity> channelsById = new java.util.HashMap<>();
                List<ChannelEntity> batchChannels = dao.getChannelsByIds(batchIds);
                if (batchChannels != null) {
                    for (ChannelEntity channel : batchChannels) {
                        if (channel != null && !empty(channel.id)) channelsById.put(channel.id, channel);
                    }
                }
                java.util.HashMap<String, ArrayList<BackupSourceEntity>> sourcesByChannel =
                        new java.util.HashMap<>();
                List<BackupSourceEntity> batchSources = dao.getBackupSourcesForChannels(batchIds);
                if (batchSources != null) {
                    for (BackupSourceEntity source : batchSources) {
                        if (source == null || empty(source.channelId)) continue;
                        sourcesByChannel.computeIfAbsent(source.channelId, ignored -> new ArrayList<>())
                                .add(source);
                    }
                }

                // Iterate the original EPG ID order, not SQLite's unspecified IN-query order.
                // A corrupt row/provider-specific read must not erase every other
                // channel already resolved in this directory batch.
                for (String channelId : batchIds) {
                    try {
                        ChannelEntity channel = channelsById.get(channelId);
                        if (channel == null) continue;
                        List<ReplayProgrammeCatalog.SourceRoute> routes =
                                readExactRoutes(sourcesByChannel.get(channelId));
                        boolean chinaReplayRoute = false;
                        for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                            if (route != null && route.scopes.contains("china") && route.replay != null) {
                                chinaReplayRoute = true;
                                break;
                            }
                        }
                        if (!chinaReplayRoute) continue;
                        List<ReplayProgrammeCatalog.Programme> programmes =
                                ReplayProgrammeCatalog.readPlayableWindow(app, channelId,
                                        windowStartMillis, windowEndMillis, routes, nowMillis);
                        if (programmes.isEmpty()) continue;
                        result.add(new ReplayChannel(channelId, clean(channel.name),
                                clean(channel.tvgId), programmes.size()));
                    } catch (RuntimeException channelFailure) {
                        android.util.Log.w("MyTVReplay",
                                "skip one replay directory channel after isolated lookup failure", channelFailure);
                    }
                }
            }
        } catch(RuntimeException failure) {
            android.util.Log.w("MyTVReplay","playable channel directory lookup failed",failure);
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Revalidates one selected programme and its exact selected China-scoped
     * replay route against fresh Room metadata. The original live channel and
     * URL remain mandatory; playlist provenance is optional and never inferred.
     */
    public static ReplayPlaybackRequest prepareRequest(
            Context context, String canonicalChannelId, String activeTvgId,
            String originLiveMediaId, String originLiveSourceUrl,
            long originLiveGeneration, ReplayProgrammeCatalog.Programme programme,
            String selectedReplayProviderId, String selectedReplayEndpoint,
            long nowMillis) {
        return prepareRequest(context, canonicalChannelId, activeTvgId,
                canonicalChannelId, activeTvgId, originLiveMediaId, originLiveSourceUrl,
                originLiveGeneration, programme, selectedReplayProviderId,
                selectedReplayEndpoint, nowMillis);
    }

    /** Retry path preserves the EPG provider ID separately from the captured live identity. */
    public static ReplayPlaybackRequest prepareRequest(
            Context context, String canonicalChannelId, String activeTvgId,
            String originLiveTvgId, String originLiveMediaId, String originLiveSourceUrl,
            long originLiveGeneration, ReplayProgrammeCatalog.Programme programme,
            String selectedReplayProviderId, String selectedReplayEndpoint,
            long nowMillis) {
        return prepareRequest(context, canonicalChannelId, activeTvgId,
                canonicalChannelId, originLiveTvgId, originLiveMediaId,
                originLiveSourceUrl, originLiveGeneration, programme,
                selectedReplayProviderId, selectedReplayEndpoint, nowMillis);
    }

    /** Replay target metadata and the live restore owner are validated independently. */
    public static ReplayPlaybackRequest prepareRequest(
            Context context, String canonicalChannelId, String activeTvgId,
            String originLiveCanonicalChannelId, String originLiveTvgId,
            String originLiveMediaId, String originLiveSourceUrl,
            long originLiveGeneration, ReplayProgrammeCatalog.Programme programme,
            String selectedReplayProviderId, String selectedReplayEndpoint,
            long nowMillis) {
        if (context == null || empty(canonicalChannelId) || empty(activeTvgId)
                || empty(originLiveCanonicalChannelId) || empty(originLiveTvgId)
                || empty(originLiveMediaId) || empty(originLiveSourceUrl)
                || originLiveGeneration < 0L || programme == null || nowMillis <= 0L
                || empty(selectedReplayProviderId) || empty(selectedReplayEndpoint)
                || !activeTvgId.equals(clean(programme.providerChannelId))) return null;
        try {
            ChannelEntity channel = RoomDatabaseProvider.get(context.getApplicationContext())
                    .channelDao().getChannelById(canonicalChannelId);
            if (channel == null || !activeTvgId.equals(clean(channel.tvgId))) return null;
            ChannelEntity originChannel = RoomDatabaseProvider.get(context.getApplicationContext())
                    .channelDao().getChannelById(originLiveCanonicalChannelId);
            if (originChannel == null
                    || !originLiveTvgId.equals(clean(originChannel.tvgId))) return null;

            String originPlaylistSourceId = "";
            boolean originLiveSourceStillOwned = false;
            for (BackupSourceEntity source : RoomDatabaseProvider.get(
                    context.getApplicationContext()).channelDao()
                    .getBackupSourcesForChannel(originLiveCanonicalChannelId)) {
                if (source != null && originLiveSourceUrl.equals(clean(source.url))) {
                    originLiveSourceStillOwned = true;
                    originPlaylistSourceId = clean(source.playlistSourceId);
                    break;
                }
            }
            // Playlist provenance is optional, but the exact live URL must still
            // belong to this channel in the fresh Room snapshot. Otherwise the
            // handoff could strand the user on replay with no valid live restore.
            if (!originLiveSourceStillOwned) return null;

            // Re-read both EPG rows and source ownership immediately before
            // preparing the handoff. A programme list can remain on screen while
            // the catalogue refreshes; never start from a stale route snapshot.
            List<ReplayProgrammeCatalog.SourceRoute> freshRoutes =
                    readExactRoutes(context, canonicalChannelId);
            List<ReplayProgrammeCatalog.Programme> freshProgrammes =
                    ReplayProgrammeCatalog.readPlayableWindow(context, canonicalChannelId,
                            programme.startMillis, programme.endMillis, freshRoutes, nowMillis);
            for (ReplayProgrammeCatalog.Programme fresh : freshProgrammes) {
                if (fresh == null || fresh.startMillis != programme.startMillis
                        || fresh.endMillis != programme.endMillis
                        || !activeTvgId.equals(clean(fresh.providerChannelId))
                        || !clean(fresh.title).equals(clean(programme.title))) continue;
                for (ReplayProgrammeCandidatePolicy.Candidate route : fresh.routes) {
                    if (!ReplayProgrammeCandidatePolicy.matchesSelectedRoute(
                            route, selectedReplayProviderId, selectedReplayEndpoint)) continue;
                    ReplayPlaybackRequest request = ReplayPlaybackRequest.create(
                            fresh, route, canonicalChannelId, originLiveCanonicalChannelId,
                            activeTvgId, originLiveTvgId, originLiveMediaId, originLiveSourceUrl,
                            route.request.providerId, originPlaylistSourceId,
                            originLiveGeneration);
                    if (request != null) return request;
                }
            }
        } catch (RuntimeException failure) {
            android.util.Log.w("MyTVReplay", "selected programme route validation failed", failure);
        }
        return null;
    }

    private static List<ReplayProgrammeCatalog.SourceRoute> readExactRoutes(
            Context context, String canonicalChannelId) {
        List<BackupSourceEntity> sources = RoomDatabaseProvider.get(
                context.getApplicationContext()).channelDao()
                .getBackupSourcesForChannel(canonicalChannelId);
        return readExactRoutes(sources);
    }

    private static List<ReplayProgrammeCatalog.SourceRoute> readExactRoutes(
            List<BackupSourceEntity> sources) {
        if (sources == null || sources.isEmpty()) return Collections.emptyList();
        ArrayList<ReplayProgrammeCatalog.SourceRoute> routes = new ArrayList<>();
        for (BackupSourceEntity source : sources) {
            if (source == null || empty(source.url)) continue;
            Set<String> scopes = parseScopes(source.scopesJson);
            RoomCatalogueWriter.SourceReplayMetadata replay =
                    new RoomCatalogueWriter.SourceReplayMetadata(
                            source.catchup, source.catchupSource, source.catchupDays,
                            source.playlistSourceId, source.tvgId, source.tvgName);
            routes.add(new ReplayProgrammeCatalog.SourceRoute(source.url, scopes, replay, source.priority));
        }
        return Collections.unmodifiableList(routes);
    }

    private static Set<String> parseScopes(String json) {
        if (empty(json)) return Collections.emptySet();
        try {
            JSONArray values = new JSONArray(json);
            HashSet<String> scopes = new HashSet<>();
            for (int i = 0; i < values.length(); i++) {
                String value = clean(values.optString(i, ""));
                if (!value.isEmpty()) scopes.add(value);
            }
            return scopes;
        } catch (JSONException malformed) {
            // Malformed scope metadata must never be promoted into China scope.
            return Collections.emptySet();
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean empty(String value) {
        return clean(value).isEmpty();
    }
}
