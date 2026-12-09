package com.wodedianshi.tv;

import android.content.Context;
import com.wodedianshi.tv.db.BackupSourceEntity;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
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
            if (routes.isEmpty()) {
                android.util.Log.w("MyTVReplay",
                        "unavailable: channel has no persisted source routes; channel=" + canonicalChannelId);
                return Collections.emptyList();
            }
            int chinaRoutes=0, catchupRoutes=0, ownedRoutes=0, mappedIds=0;
            for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                if (route == null || route.replay == null) continue;
                if (route.scopes.contains("china")) chinaRoutes++;
                if (route.replay.catchup != null && !route.replay.catchup.trim().isEmpty()) catchupRoutes++;
                if (route.replay.playlistSourceId != null && !route.replay.playlistSourceId.trim().isEmpty()
                        && !ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID.equals(route.replay.playlistSourceId)) ownedRoutes++;
                if (route.replay.tvgId != null && !route.replay.tvgId.trim().isEmpty()) mappedIds++;
            }
            // Provider correction can move EPG wall-clock rows by up to +14h
            // or -12h. Widen the raw XMLTV lookup; the candidate policy applies
            // the exact per-source correction and rejects out-of-window entries.
            long queryStart=ReplayEpgWindowPolicy.queryStart(windowStartMillis);
            long queryEnd=ReplayEpgWindowPolicy.queryEnd(windowEndMillis);
            // Migu catch-up URLs expose a provider ProgramID in their already-resolved
            // CDN URL. Fetch the corresponding historical programme days on demand
            // before reading Room; never infer replay for a non-Migu source.
            try {
                MiguReplayEpgProvider.refreshWindow(context.getApplicationContext(),
                        canonicalChannelId, routes, queryStart, queryEnd, nowMillis);
            } catch (RuntimeException providerFailure) {
                android.util.Log.w("MyTVReplay", "Migu historical EPG refresh failed", providerFailure);
            }
            List<EpgProgrammeEntity> rows = EpgProgrammeStore.readWindow(
                    context.getApplicationContext(), canonicalChannelId, queryStart, queryEnd);
            List<ReplayProgrammeCatalog.Programme> playable =
                    ReplayProgrammeCatalog.resolveRows(canonicalChannelId, rows, routes, nowMillis);
            android.util.Log.i("MyTVReplay", "capability channel=" + canonicalChannelId
                    + " routes=" + routes.size() + " china=" + chinaRoutes
                    + " catchup=" + catchupRoutes + " owned=" + ownedRoutes
                    + " tvgIds=" + mappedIds + " epgRows=" + (rows == null ? 0 : rows.size())
                    + " playableProgrammes=" + playable.size());
            if (playable.isEmpty()) {
                String reason = rows == null || rows.isEmpty() ? "NO_MAPPED_EPG_ROWS"
                        : (chinaRoutes == 0 ? "NO_CHINA_SCOPED_SOURCE"
                        : (catchupRoutes == 0 ? "NO_CATCHUP_METADATA"
                        : (ownedRoutes == 0 ? "NO_UNAMBIGUOUS_SOURCE_OWNER"
                        : "NO_MATCHING_PROVIDER_ROUTE")));
                android.util.Log.w("MyTVReplay", "unavailable reason=" + reason
                        + " channel=" + canonicalChannelId);
            }
            return playable;
        } catch (RuntimeException failure) {
            android.util.Log.w("MyTVReplay", "programme window lookup failed", failure);
            return Collections.emptyList();
        }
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
        return prepareRequest(context, canonicalChannelId, activeTvgId, canonicalChannelId,
                activeTvgId, originLiveMediaId, originLiveSourceUrl, originLiveGeneration,
                programme, selectedReplayProviderId, selectedReplayEndpoint, nowMillis);
    }

    /** Retry path preserves the EPG provider ID separately from the captured live identity. */
    /** Backward-compatible path when the replay target is the live origin. */
    public static ReplayPlaybackRequest prepareRequest(
            Context context, String canonicalChannelId, String activeTvgId,
            String originLiveTvgId, String originLiveMediaId, String originLiveSourceUrl,
            long originLiveGeneration, ReplayProgrammeCatalog.Programme programme,
            String selectedReplayProviderId, String selectedReplayEndpoint,
            long nowMillis) {
        return prepareRequest(context,canonicalChannelId,activeTvgId,canonicalChannelId,
                originLiveTvgId,originLiveMediaId,originLiveSourceUrl,originLiveGeneration,
                programme,selectedReplayProviderId,selectedReplayEndpoint,nowMillis);
    }

    /** Validates replay against the target channel while retaining the live-origin identity. */
    public static ReplayPlaybackRequest prepareRequest(
            Context context, String canonicalChannelId, String activeTvgId,
            String originLiveCanonicalChannelId, String originLiveTvgId,
            String originLiveMediaId, String originLiveSourceUrl,
            long originLiveGeneration, ReplayProgrammeCatalog.Programme programme,
            String selectedReplayProviderId, String selectedReplayEndpoint,
            long nowMillis) {
        if (context == null || empty(canonicalChannelId) || empty(activeTvgId)
                || empty(originLiveCanonicalChannelId) || empty(originLiveMediaId) || empty(originLiveSourceUrl)
                || originLiveGeneration < 0L || programme == null || nowMillis <= 0L
                || empty(selectedReplayProviderId) || empty(selectedReplayEndpoint)
                || !activeTvgId.equals(clean(programme.providerChannelId))) return null;
        try {
            ChannelEntity channel = RoomDatabaseProvider.get(context.getApplicationContext())
                    .channelDao().getChannelById(canonicalChannelId);
            // Replay target identity and original live identity may belong to
            // different channels when the user opens replay from a focused row.
            if (channel == null) return null;
            // activeTvgId belongs to the selected backup source, not necessarily
            // to the canonical channel row; the fresh route join below validates it.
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
            // Use the same correction-aware raw EPG window as the initial list query.
            // Otherwise a valid corrected programme disappears during click-time validation.
            List<ReplayProgrammeCatalog.Programme> freshProgrammes =
                    ReplayProgrammeCatalog.readPlayableWindow(context, canonicalChannelId,
                            ReplayEpgWindowPolicy.queryStart(programme.startMillis),
                            ReplayEpgWindowPolicy.queryEnd(programme.endMillis),
                            freshRoutes, nowMillis);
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
        if (sources == null || sources.isEmpty()) return Collections.emptyList();
        ArrayList<ReplayProgrammeCatalog.SourceRoute> routes = new ArrayList<>();
        for (BackupSourceEntity source : sources) {
            if (source == null || empty(source.url)) continue;
            Set<String> scopes = parseScopes(source.scopesJson);
            RoomCatalogueWriter.SourceReplayMetadata replay =
                    new RoomCatalogueWriter.SourceReplayMetadata(
                            source.catchup, source.catchupSource, source.catchupDays,
                            source.catchupCorrection, source.playlistSourceId, source.tvgId, source.tvgName);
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
