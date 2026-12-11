package com.wodedianshi.tv;

import android.content.Context;
import com.wodedianshi.tv.db.BackupSourceEntity;
import com.wodedianshi.tv.db.ChannelEntity;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import com.wodedianshi.tv.db.ReplayRouteEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

    public enum Availability {
        AVAILABLE,
        INVALID_REQUEST,
        CHANNEL_NOT_FOUND,
        NO_PERSISTED_SOURCE_ROUTES,
        NO_CHINA_SCOPED_SOURCE,
        NO_CATCHUP_METADATA,
        NO_UNAMBIGUOUS_SOURCE_OWNER,
        NO_PROVIDER_TVG_MAPPING,
        NO_HISTORICAL_EPG_ROWS,
        NO_MATCHING_PROVIDER_ROUTE,
        LOOKUP_FAILED
    }

    /** One lookup result keeps EPG presence separate from actual replay capability. */
    public static final class WindowResult {
        public final List<ReplayProgrammeCatalog.Programme> programmes;
        public final Availability availability;
        public final int routeCount, chinaRouteCount, catchupRouteCount,
                ownedRouteCount, mappedTvgIdCount, epgRowCount;

        private WindowResult(List<ReplayProgrammeCatalog.Programme> programmes,
                Availability availability, int routeCount, int chinaRouteCount,
                int catchupRouteCount, int ownedRouteCount, int mappedTvgIdCount,
                int epgRowCount) {
            this.programmes = programmes == null ? Collections.emptyList() : programmes;
            this.availability = availability == null ? Availability.LOOKUP_FAILED : availability;
            this.routeCount = routeCount;
            this.chinaRouteCount = chinaRouteCount;
            this.catchupRouteCount = catchupRouteCount;
            this.ownedRouteCount = ownedRouteCount;
            this.mappedTvgIdCount = mappedTvgIdCount;
            this.epgRowCount = epgRowCount;
        }

        public boolean hasPlayableProgrammes() {
            if (availability != Availability.AVAILABLE) return false;
            for (ReplayProgrammeCatalog.Programme programme : programmes) {
                if (programme != null && programme.routes != null && !programme.routes.isEmpty()) {
                    return true;
                }
            }
            return false;
        }
    }

    public static WindowResult unavailable(Availability reason) {
        return new WindowResult(Collections.emptyList(), reason, 0, 0, 0, 0, 0, 0);
    }

    /** Compatibility adapter for callers that need only the playable rows. */
    public static List<ReplayProgrammeCatalog.Programme> readPlayableWindow(
            Context context, String canonicalChannelId,
            long windowStartMillis, long windowEndMillis, long nowMillis) {
        return inspectPlayableWindow(context, canonicalChannelId,
                windowStartMillis, windowEndMillis, nowMillis).programmes;
    }

    /**
     * Reads the exact persisted routes and returns a specific reason when a
     * channel has EPG metadata but no genuine historical media route.
     */
    public static WindowResult inspectPlayableWindow(
            Context context, String canonicalChannelId,
            long windowStartMillis, long windowEndMillis, long nowMillis) {
        if (context == null || empty(canonicalChannelId) || windowEndMillis <= windowStartMillis
                || nowMillis <= 0L) return unavailable(Availability.INVALID_REQUEST);
        try {
            ChannelEntity channel = RoomDatabaseProvider.get(context.getApplicationContext())
                    .channelDao().getChannelById(canonicalChannelId);
            if (channel == null) return unavailable(Availability.CHANNEL_NOT_FOUND);
            boolean chinaScopedForReplay = parseScopes(channel.channelScopesJson).contains("china");
            if (!chinaScopedForReplay) {
                List<BackupSourceEntity> scopedSources = RoomDatabaseProvider
                        .get(context.getApplicationContext()).channelDao()
                        .getBackupSourcesForChannel(canonicalChannelId);
                if (scopedSources != null) {
                    for (BackupSourceEntity source : scopedSources) {
                        if (source != null && parseScopes(source.scopesJson).contains("china")) {
                            chinaScopedForReplay = true;
                            break;
                        }
                    }
                }
            }
            List<ReplayProgrammeCatalog.SourceRoute> routes =
                    readExactRoutes(context, canonicalChannelId);
            boolean hasMiguReplayRoute = false;
            for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                if (route != null && route.replay != null
                        && MiguReplayPolicy.isMiguReplayRoute(route.url, route.replay)) {
                    hasMiguReplayRoute = true;
                    break;
                }
            }
            // Existing Migu live routes already supply ProgramID. Only fetch the
            // catalogue when this China channel has no Migu replay route yet.
            if (chinaScopedForReplay && !hasMiguReplayRoute) {
                try {
                    MiguReplayCatalogProvider.RefreshResult catalog =
                            MiguReplayCatalogProvider.refreshIfNeeded(
                                    context.getApplicationContext(), nowMillis);
                    android.util.Log.i("MyTVReplay", "Migu catalogue refreshed="
                            + catalog.refreshed + " imported=" + catalog.imported
                            + " unmatched=" + catalog.unmatched + " reason=" + catalog.reason);
                    routes = readExactRoutes(context, canonicalChannelId);
                } catch (RuntimeException catalogFailure) {
                    android.util.Log.w("MyTVReplay", "Migu replay catalogue refresh failed", catalogFailure);
                }
            }
            if (routes.isEmpty()) {
                android.util.Log.i("MyTVReplay",
                        "guide-only lookup: no persisted replay routes; channel=" + canonicalChannelId);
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
            // The UI's initial window is derived from live-source catch-up metadata.
            // Independent replay feeds are deliberately not live backups, so their
            // retention would otherwise be invisible here (often collapsing the
            // requested history to "now"). Widen the query from every exact China
            // replay route's declared retention before applying clock correction.
            long routeWindowStart = windowStartMillis;
            for (ReplayProgrammeCatalog.SourceRoute route : routes) {
                if (route == null || route.replay == null || route.scopes == null
                        || !route.scopes.contains("china")
                        || empty(route.replay.catchup)
                        || empty(route.replay.catchupDays)) continue;
                try {
                    long days = Long.parseLong(route.replay.catchupDays.trim());
                    if (days <= 0L || days > 30L) continue;
                    long retentionStart = Math.subtractExact(nowMillis,
                            Math.multiplyExact(days, 86400000L));
                    routeWindowStart = Math.min(routeWindowStart, retentionStart);
                } catch (NumberFormatException | ArithmeticException invalidRetention) {
                    // Invalid retention must not widen the historical query.
                }
            }
            // Provider correction can move EPG wall-clock rows by up to +14h
            // or -12h. Widen the raw XMLTV lookup; the candidate policy applies
            // the exact per-source correction and rejects out-of-window entries.
            long queryStart=ReplayEpgWindowPolicy.queryStart(routeWindowStart);
            long queryEnd=ReplayEpgWindowPolicy.queryEnd(windowEndMillis);
            // CNTV/Yangshipin EPG is independent of persisted live-source routes.
            // Always refresh the guide for mapped China channels; the Migu provider
            // safely no-ops when there is no exact Migu route to query.
            refreshProviderEpgInParallel(context.getApplicationContext(),
                    canonicalChannelId, routes, queryStart, queryEnd, nowMillis);
            List<EpgProgrammeEntity> rows = EpgProgrammeStore.readWindow(
                    context.getApplicationContext(), canonicalChannelId, queryStart, queryEnd);
            int rowCount = rows == null ? 0 : rows.size();
            List<ReplayProgrammeCatalog.Programme> playable =
                    ReplayProgrammeCatalog.resolveRows(canonicalChannelId, rows, routes, nowMillis);
            Availability status = Availability.AVAILABLE;
            if (playable.isEmpty()) {
                if (chinaRoutes == 0) status = Availability.NO_CHINA_SCOPED_SOURCE;
                else if (catchupRoutes == 0) status = Availability.NO_CATCHUP_METADATA;
                else if (ownedRoutes == 0) status = Availability.NO_UNAMBIGUOUS_SOURCE_OWNER;
                else if (mappedIds == 0) status = Availability.NO_PROVIDER_TVG_MAPPING;
                else if (rowCount == 0) status = Availability.NO_HISTORICAL_EPG_ROWS;
                else status = Availability.NO_MATCHING_PROVIDER_ROUTE;
            }
            android.util.Log.i("MyTVReplay", "capability channel=" + canonicalChannelId
                    + " status=" + status
                    + " routes=" + routes.size() + " china=" + chinaRoutes
                    + " catchup=" + catchupRoutes + " owned=" + ownedRoutes
                    + " tvgIds=" + mappedIds + " epgRows=" + rowCount
                    + " playableProgrammes=" + playable.size());
            return new WindowResult(playable, status, routes.size(), chinaRoutes,
                    catchupRoutes, ownedRoutes, mappedIds, rowCount);
        } catch (RuntimeException failure) {
            android.util.Log.w("MyTVReplay", "programme window lookup failed", failure);
            return unavailable(Availability.LOOKUP_FAILED);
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
                    || !originLiveTvgId.equals(clean(originChannel.tvgId))) {
                android.util.Log.w("MyTVReplay", "click validation rejected: origin_channel_identity_changed");
                return null;
            }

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
            if (!originLiveSourceStillOwned) {
                android.util.Log.w("MyTVReplay", "click validation rejected: origin_live_source_no_longer_owned");
                return null;
            }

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
            android.util.Log.i("MyTVReplay", "click revalidation channel=" + canonicalChannelId
                    + " provider=" + selectedReplayProviderId + " freshRoutes=" + freshRoutes.size()
                    + " freshProgrammes=" + freshProgrammes.size());
            boolean matchedProgramme = false;
            boolean matchedSelectedRoute = false;
            for (ReplayProgrammeCatalog.Programme fresh : freshProgrammes) {
                if (fresh == null || fresh.startMillis != programme.startMillis
                        || fresh.endMillis != programme.endMillis
                        || !activeTvgId.equals(clean(fresh.providerChannelId))
                        || !clean(fresh.title).equals(clean(programme.title))) continue;
                matchedProgramme = true;
                for (ReplayProgrammeCandidatePolicy.Candidate route : fresh.routes) {
                    if (!ReplayProgrammeCandidatePolicy.matchesSelectedRoute(
                            route, selectedReplayProviderId, selectedReplayEndpoint)) continue;
                    matchedSelectedRoute = true;
                    // Migu CDN playlist URLs are expiring live resolutions. Resolve the
                    // ProgramID again for this exact selected route before adding the
                    // historical window; never fall back to the stale URL on failure.
                    ReplayProgrammeCandidatePolicy.Candidate playbackRoute = route;
                    if ("yangshipin".equalsIgnoreCase(route.request.resolverId)) {
                        // Resolve the selected CCTV route at click time. The list endpoint
                        // is only an internal marker; it is never sent to the media player.
                        String channelKey = YangshipinReplayChannelPolicy.channelKeyFromProviderId(
                                route.request.providerId);
                        if (channelKey.isEmpty()
                                || !YangshipinReplayChannelPolicy.isRouteMarker(
                                        route.endpoint, route.request.providerId)) {
                            android.util.Log.w("MyTVReplay", "click route rejected: yangshipin_marker_or_channel_mapping_invalid");
                            return null;
                        }
                        String freshEndpoint = YangshipinReplayUrlResolver.resolveReplayUrlForChannel(
                                channelKey, route.request.requestStartMillis,
                                route.request.requestEndMillis);
                        if (empty(freshEndpoint)) {
                            android.util.Log.w("MyTVReplay", "click route resolution failed: provider=yangshipin stage=timeshift_url");
                            return null;
                        }
                        playbackRoute = ReplayProgrammeCandidatePolicy.withResolvedEndpoint(
                                route, freshEndpoint);
                    } else {
                        boolean miguRouteMatched = false;
                        for (ReplayProgrammeCatalog.SourceRoute sourceRoute : freshRoutes) {
                            if (sourceRoute == null || sourceRoute.replay == null
                                    || !MiguReplayPolicy.isMiguReplayRoute(sourceRoute.url, sourceRoute.replay)
                                    || !selectedReplayProviderId.equals(clean(sourceRoute.replay.playlistSourceId))
                                    || !activeTvgId.equals(clean(sourceRoute.replay.tvgId))) continue;
                            M3uCatchupTemplatePolicy.Result expected = M3uCatchupTemplatePolicy.resolve(
                                    sourceRoute.url, sourceRoute.replay.catchup,
                                    sourceRoute.replay.catchupSource, route.request);
                            if (!expected.isResolved() || !route.endpoint.equals(expected.endpoint)) continue;
                            miguRouteMatched = true;
                            String freshEndpoint = MiguReplayUrlResolver.resolveReplayEndpoint(
                                    sourceRoute.url, route.request, nowMillis);
                            if (empty(freshEndpoint)) {
                                android.util.Log.w("MyTVReplay", "click route resolution failed: provider=migu stage=guest_playurl_or_cdn");
                                return null;
                            }
                            playbackRoute = ReplayProgrammeCandidatePolicy.withResolvedEndpoint(
                                    route, freshEndpoint);
                            break;
                        }
                        if (!miguRouteMatched
                                && !MiguReplayPolicy.programIdFromUrl(route.endpoint).isEmpty()) {
                            // A Migu endpoint that no longer maps to its exact Room route
                            // must not be started with an old signed CDN URL.
                            android.util.Log.w("MyTVReplay", "click route rejected: provider=migu stage=room_owner_or_catchup_template");
                            return null;
                        }
                    }
                    ReplayPlaybackRequest request = ReplayPlaybackRequest.create(
                            fresh, playbackRoute, canonicalChannelId, originLiveCanonicalChannelId,
                            activeTvgId, originLiveTvgId, originLiveMediaId, originLiveSourceUrl,
                            route.request.providerId, originPlaylistSourceId,
                            originLiveGeneration);
                    if (request != null) return request;
                    android.util.Log.w("MyTVReplay", "click route rejected: provider="
                            + route.request.providerId + " stage=request_invariant");
                }
            }
            if (!matchedProgramme) {
                android.util.Log.w("MyTVReplay", "click validation rejected: programme_not_found_in_fresh_epg");
            } else if (!matchedSelectedRoute) {
                android.util.Log.w("MyTVReplay", "click validation rejected: selected_route_not_in_fresh_room_catalogue");
            }
        } catch (RuntimeException failure) {
            android.util.Log.w("MyTVReplay", "selected programme route validation failed", failure);
        }
        return null;
    }

    /**
     * Refresh independent provider catalogues concurrently. CNTV/Yangshipin must
     * not wait for a Migu ProgramID, while the two feeds must not serialize and
     * add their worst-case network budgets to the replay-list latency.
     */
    private static void refreshProviderEpgInParallel(Context context,
            String canonicalChannelId, List<ReplayProgrammeCatalog.SourceRoute> routes,
            long queryStart, long queryEnd, long nowMillis) {
        // CNTV EPG is a channel-identity provider, not a persisted replay-route
        // provider. Always ask it to refresh; it performs its own exact CCTV
        // identity check and no-ops for unsupported channels. This avoids losing
        // programme data merely because China scope/route metadata is incomplete.
        ExecutorService providers = Executors.newFixedThreadPool(2);
        CountDownLatch providerCompletion = new CountDownLatch(2);
        Future<?> yangshipin = providers.submit(() -> {
            try {
                YangshipinReplayEpgProvider.refreshWindow(context, canonicalChannelId,
                        queryStart, queryEnd, nowMillis);
            } finally {
                providerCompletion.countDown();
            }
        });
        Future<?> migu = providers.submit(() -> {
            try {
                MiguReplayEpgProvider.refreshWindow(context, canonicalChannelId,
                        routes, queryStart, queryEnd, nowMillis);
            } finally {
                providerCompletion.countDown();
            }
        });
        try {
            // Both providers receive the same full wall-clock budget. Waiting on
            // Yangshipin first and then Migu with one shared deadline would starve
            // Migu whenever CNTV consumed most of that budget.
            boolean bothCompleted = providerCompletion.await(
                    MiguReplayEpgProvider.LOOKUP_TIMEOUT_MS + 2000L,
                    TimeUnit.MILLISECONDS);
            if (!bothCompleted) {
                // Cancel only work that is still running; completed provider rows
                // remain committed even when its sibling reaches the deadline.
                if (!yangshipin.isDone()) {
                    yangshipin.cancel(true);
                    android.util.Log.w("MyTVReplay", "Yangshipin replay EPG refresh timed out");
                }
                if (!migu.isDone()) {
                    migu.cancel(true);
                    android.util.Log.w("MyTVReplay", "Migu replay EPG refresh timed out");
                }
            }
            logProviderFailure(yangshipin, "Yangshipin");
            logProviderFailure(migu, "Migu");
        } catch (InterruptedException interrupted) {
            yangshipin.cancel(true);
            migu.cancel(true);
            Thread.currentThread().interrupt();
        } finally {
            providers.shutdownNow();
        }
    }

    private static List<ReplayProgrammeCatalog.SourceRoute> readExactRoutes(
            Context context, String canonicalChannelId) {
        com.wodedianshi.tv.db.AppDatabase database =
                RoomDatabaseProvider.get(context.getApplicationContext());
        ChannelEntity channel = database.channelDao().getChannelById(canonicalChannelId);
        if (channel == null) return Collections.emptyList();
        List<BackupSourceEntity> sources =
                database.channelDao().getBackupSourcesForChannel(canonicalChannelId);
        ArrayList<ReplayProgrammeCatalog.SourceRoute> routes = new ArrayList<>();
        boolean chinaScoped = parseScopes(channel.channelScopesJson).contains("china");
        if (sources != null) {
            for (BackupSourceEntity source : sources) {
                if (source == null || empty(source.url)) continue;
                Set<String> scopes = parseScopes(source.scopesJson);
                chinaScoped |= scopes.contains("china");
                RoomCatalogueWriter.SourceReplayMetadata replay =
                        replayMetadataForExactSource(source, scopes);
                routes.add(new ReplayProgrammeCatalog.SourceRoute(
                        source.url, scopes, replay, source.priority));
            }
        }

        // Independent replay feeds are not live backups. Join them only through
        // an explicit channel alias AND an exact provider EPG channel ID. Generic
        // archives need a complete time-templated endpoint; the Migu catalogue
        // exception carries an exact ProgramID and uses Migu's own resolver.
        // Legacy "timeshift" flags are never interpreted as a URL template.
        if (chinaScoped) {
            List<ReplayRouteEntity> replayRoutes = ReplayRouteFeedStore.routesForChannelAliases(
                    context.getApplicationContext(), channel.tvgId, channel.tvgName, channel.name);
            for (ReplayRouteEntity replayRoute : replayRoutes) {
                RoomCatalogueWriter.SourceReplayMetadata metadata =
                        replayMetadataForIndependentRoute(replayRoute);
                if (metadata == null) continue;
                routes.add(new ReplayProgrammeCatalog.SourceRoute(
                        replayRoute.sourceUrl, Collections.singleton("china"),
                        metadata, 100000 + Math.max(0, 100 - replayRoute.score)));
            }
        }

        // Yangshipin is an independent provider resolver, not a live backup URL.
        // Add it only for explicitly mapped CCTV channels with an exact EPG TVG ID.
        ReplayProgrammeCatalog.SourceRoute yangshipinRoute =
                yangshipinRouteForChannel(channel);
        if (yangshipinRoute != null) routes.add(yangshipinRoute);
        return Collections.unmodifiableList(routes);
    }

    /** Independent CCTV replay admission depends on verified channel identity, not live-source scope tags. */
    static ReplayProgrammeCatalog.SourceRoute yangshipinRouteForChannel(ChannelEntity channel) {
        RoomCatalogueWriter.SourceReplayMetadata metadata =
                replayMetadataForYangshipinChannel(channel);
        if (metadata == null) return null;
        return new ReplayProgrammeCatalog.SourceRoute(
                "https://www.yangshipin.cn/", Collections.singleton("china"),
                metadata, 90000);
    }

    static RoomCatalogueWriter.SourceReplayMetadata replayMetadataForYangshipinChannel(
            ChannelEntity channel) {
        if (channel == null || empty(channel.tvgId)) return null;
        YangshipinReplayChannelPolicy.Identity identity =
                YangshipinReplayChannelPolicy.forChannelLabel(channel.name, channel.tvgName);
        if (identity == null) return null;
        String providerId = YangshipinReplayChannelPolicy.providerIdForChannelKey(
                identity.channelKey);
        if (empty(providerId)) return null;
        return new RoomCatalogueWriter.SourceReplayMetadata(
                "yangshipin", "", "7", "", providerId, channel.tvgId, channel.tvgName);
    }

    /**
     * Upgrade legacy saved Migu rows in memory as well as during the periodic
     * source refresh. This makes the exact China-scoped ProgramID route usable
     * immediately after an app upgrade, without waiting for a worker cycle.
     */
    static RoomCatalogueWriter.SourceReplayMetadata replayMetadataForExactSource(
            BackupSourceEntity source, Set<String> scopes) {
        if (source == null) {
            return new RoomCatalogueWriter.SourceReplayMetadata("", "", "", "", "", "", "");
        }
        String scope = scopes != null && scopes.contains("china") ? "china" : "";
        MiguReplayPolicy.Attributes resolved = MiguReplayPolicy.withDefaults(
                source.url, scope, source.catchup, source.catchupSource, source.catchupDays,
                source.catchupCorrection, source.tvgId, source.tvgName);
        String owner = clean(source.playlistSourceId);
        if (empty(owner) && resolved.autoEnabled) {
            owner = MiguReplayPolicy.replayOwnerId(source.url);
        }
        return new RoomCatalogueWriter.SourceReplayMetadata(
                resolved.catchup, resolved.catchupSource, resolved.catchupDays,
                resolved.catchupCorrection, owner, resolved.replayTvgId, resolved.tvgName);
    }

    static RoomCatalogueWriter.SourceReplayMetadata replayMetadataForIndependentRoute(
            ReplayRouteEntity replayRoute) {
        if (replayRoute == null || empty(replayRoute.feedId)
                || empty(replayRoute.providerChannelId) || empty(replayRoute.catchupDays))
            return null;
        long days;
        try { days = Long.parseLong(replayRoute.catchupDays.trim()); }
        catch (NumberFormatException invalid) { return null; }
        if (days <= 0L || days > 30L) return null;

        boolean miguCatalogRoute = MiguReplayCatalogProvider.FEED_ID.equals(replayRoute.feedId)
                && !MiguReplayPolicy.programIdFromUrl(replayRoute.sourceUrl).isEmpty();
        if (miguCatalogRoute) {
            MiguReplayPolicy.Attributes migu = MiguReplayPolicy.withDefaults(
                    replayRoute.sourceUrl, "china", "", "", replayRoute.catchupDays,
                    "", replayRoute.providerChannelId, replayRoute.channelKey);
            return new RoomCatalogueWriter.SourceReplayMetadata(
                    migu.catchup, migu.catchupSource, migu.catchupDays,
                    migu.catchupCorrection, replayRoute.feedId,
                    migu.replayTvgId, replayRoute.channelKey);
        }
        if (!hasReplayTimePlaceholder(replayRoute.sourceUrl)) return null;
        return new RoomCatalogueWriter.SourceReplayMetadata(
                "default", replayRoute.sourceUrl, replayRoute.catchupDays,
                "", replayRoute.feedId, replayRoute.providerChannelId,
                replayRoute.channelKey);
    }

    private static boolean hasReplayTimePlaceholder(String value) {
        if (empty(value)) return false;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        // Match ReplayRouteFeedParser admission and M3uCatchupTemplatePolicy:
        // every template accepted into Room must remain eligible at runtime.
        return lower.contains("${utc:") || lower.contains("${utcend:")
                || lower.contains("${lutc:") || lower.contains("${start:")
                || lower.contains("${end:") || lower.contains("${now:")
                || lower.contains("${timestamp:") || lower.contains("${(b)")
                || lower.contains("${(e)") || lower.contains("{utc:")
                || lower.contains("{utcend:") || lower.contains("{lutc:")
                || lower.contains("{utc}") || lower.contains("{utcend}")
                || lower.contains("{lutc}") || lower.contains("${start}")
                || lower.contains("${end}") || lower.contains("${now}")
                || lower.contains("${timestamp}");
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

    private static void logProviderFailure(Future<?> provider, String providerName) {
        if (provider == null || provider.isCancelled() || !provider.isDone()) return;
        try {
            provider.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException providerFailure) {
            android.util.Log.w("MyTVReplay", providerName + " replay EPG refresh failed",
                    providerFailure.getCause());
        }
    }
}
