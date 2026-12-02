package com.wodedianshi.tv.db;

import android.content.Context;
import com.wodedianshi.tv.ChannelCatalogueScopePolicy;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reads the single validated Room catalogue for application startup. */
public final class RoomCatalogueReader {
    private static final int PAGE_SIZE = 200;


    /**
     * Hydrates source rows only for the persisted Room rows represented by one
     * logical channel. Reads are chunked to keep SQLite bind arguments bounded.
     * Results remain private until the catalogue version is revalidated.
     */
    public static Map<String, List<BackupSourceEntity>> hydrateBackupSources(
            Context context, List<String> roomChannelIds, long expectedCatalogueVersion,
            java.util.function.BooleanSupplier cancelled) {
        if (context == null) throw new IllegalArgumentException("context is null");
        if (expectedCatalogueVersion <= 0L) throw new IllegalArgumentException("invalid catalogue version");
        ChannelDao dao = RoomDatabaseProvider.get(context).channelDao();
        requireHydrationCurrent(dao, expectedCatalogueVersion, cancelled);

        LinkedHashMap<String, List<BackupSourceEntity>> staged = new LinkedHashMap<>();
        for (List<String> batch : RoomSourceHydrationPolicy.batches(roomChannelIds)) {
            appendHydratedSources(dao, batch, staged, expectedCatalogueVersion, cancelled);
        }
        requireHydrationCurrent(dao, expectedCatalogueVersion, cancelled);

        LinkedHashMap<String, List<BackupSourceEntity>> published = new LinkedHashMap<>();
        for (Map.Entry<String, List<BackupSourceEntity>> entry : staged.entrySet()) {
            published.put(entry.getKey(), Collections.unmodifiableList(
                    new ArrayList<>(entry.getValue())));
        }
        return Collections.unmodifiableMap(published);
    }

    /**
     * Hydrates a logical channel's constituent Room rows and resolves each row's
     * persisted active URL against its own ordered source list. Never applies one
     * row's active index to another row after logical-channel de-duplication.
     */
    public static Map<String, HydratedChannelSources> hydrateChannelSources(
            Context context, List<LightweightChannelRecord> records, long expectedCatalogueVersion,
            java.util.function.BooleanSupplier cancelled) {
        if (records == null) throw new IllegalArgumentException("records is null");
        ArrayList<String> ids = new ArrayList<>();
        for (LightweightChannelRecord record : records) {
            if (record != null && record.roomChannelId != null && !record.roomChannelId.isEmpty()) {
                ids.add(record.roomChannelId);
            }
        }
        Map<String, List<BackupSourceEntity>> rows =
                hydrateBackupSources(context, ids, expectedCatalogueVersion, cancelled);
        return resolveHydratedSources(records, rows);
    }

    /** Pure publication step, also used by tests to cover duplicate logical channels. */
    static Map<String, HydratedChannelSources> resolveHydratedSources(
            List<LightweightChannelRecord> records,
            Map<String, List<BackupSourceEntity>> rowsByRoomId) {
        LinkedHashMap<String, HydratedChannelSources> published = new LinkedHashMap<>();
        if (records == null) return Collections.unmodifiableMap(published);
        for (LightweightChannelRecord record : records) {
            if (record == null || record.roomChannelId == null || record.roomChannelId.isEmpty()) continue;
            ArrayList<BackupSourceEntity> ordered = new ArrayList<>();
            List<BackupSourceEntity> rows = rowsByRoomId == null
                    ? null : rowsByRoomId.get(record.roomChannelId);
            if (rows != null) {
                for (BackupSourceEntity row : rows) {
                    if (row != null && record.roomChannelId.equals(row.channelId)
                            && row.url != null && !row.url.trim().isEmpty()) {
                        // Room rows are normally normalized by the writer, but
                        // legacy/corrupt rows may contain whitespace-only URLs.
                        // Trim before ordering so they cannot poison contiguous
                        // priority validation or reach the decoder as a route.
                        ordered.add(new BackupSourceEntity(row.channelId, row.url.trim(),
                                row.priority, row.scopesJson == null ? "[]" : row.scopesJson));
                    }
                }
            }
            Collections.sort(ordered, (left, right) -> {
                int priority = Integer.compare(left.priority, right.priority);
                return priority != 0 ? priority : left.url.compareTo(right.url);
            });

            boolean contiguous = !ordered.isEmpty();
            for (int i = 0; i < ordered.size(); i++) {
                if (ordered.get(i).priority != i) {
                    contiguous = false;
                    break;
                }
            }
            String activeUrl = record.fallbackUrl;
            boolean resolved = false;
            if (contiguous) {
                if (record.persistedActiveSource < ordered.size()) {
                    activeUrl = ordered.get(record.persistedActiveSource).url;
                    resolved = true;
                } else {
                    // A stale index is not allowed to select a random backup.
                    activeUrl = ordered.get(0).url;
                }
            } else if (activeUrl == null || activeUrl.isEmpty()) {
                // If the persisted order is damaged and no known primary exists,
                // retain the deterministic first candidate but mark it unresolved.
                activeUrl = ordered.isEmpty() ? "" : ordered.get(0).url;
            }
            published.put(record.roomChannelId,
                    new HydratedChannelSources(ordered, activeUrl, resolved, contiguous));
        }
        return Collections.unmodifiableMap(published);
    }

    public static final class HydratedChannelSources {
        public final List<BackupSourceEntity> sources;
        public final String activeSourceUrl;
        public final boolean persistedSelectionResolved;
        public final boolean sourceOrderValid;

        HydratedChannelSources(List<BackupSourceEntity> sources, String activeSourceUrl,
                boolean persistedSelectionResolved, boolean sourceOrderValid) {
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            this.activeSourceUrl = activeSourceUrl == null ? "" : activeSourceUrl;
            this.persistedSelectionResolved = persistedSelectionResolved;
            this.sourceOrderValid = sourceOrderValid;
        }
    }

    private static void appendHydratedSources(ChannelDao dao, List<String> ids,
            Map<String, List<BackupSourceEntity>> staged, long expectedCatalogueVersion,
            java.util.function.BooleanSupplier cancelled) {
        requireHydrationCurrent(dao, expectedCatalogueVersion, cancelled);
        List<BackupSourceEntity> rows = dao.getBackupSourcesForChannels(ids);
        if (rows == null) return;
        for (BackupSourceEntity row : rows) {
            if (row == null || row.channelId == null || row.url == null || row.url.isEmpty()) continue;
            List<BackupSourceEntity> channelRows = staged.get(row.channelId);
            if (channelRows == null) {
                channelRows = new ArrayList<>();
                staged.put(row.channelId, channelRows);
            }
            channelRows.add(row);
        }
    }

    private static void requireHydrationCurrent(ChannelDao dao, long expectedCatalogueVersion,
            java.util.function.BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new CancellationException("Room source hydration cancelled");
        }
        CatalogueMigrationEntity checkpoint =
                dao.getMigration(MasterCatalogueRepository.MIGRATION_KEY);
        if (checkpoint == null || !RoomSourceHydrationPolicy.isCurrent(
                expectedCatalogueVersion, checkpoint.completedAt)) {
            throw new StaleSnapshotException();
        }
    }

    /** A concurrent Room write invalidated a paged read, not a broken database.
     * The caller may retry after outstanding user mutations finish, but must
     * never render the partial snapshot. */
    public static final class StaleSnapshotException extends IllegalStateException {
        public StaleSnapshotException() {
            super("Room catalogue changed while its snapshot was being read");
        }
    }

    public static final class ChannelRecord {
        public final String roomChannelId;
        public final String name;
        public final String url;
        public final String group;
        public final String tvgId;
        public final String tvgName;
        public final ArrayList<String> sources;
        public final HashSet<String> sourceScopes;
        public final HashMap<String, HashSet<String>> backupSourceScopes;
        public final int activeSource;

        ChannelRecord(ChannelEntity channel, List<BackupSourceEntity> sourceRows) {
            roomChannelId = channel.id == null ? "" : channel.id;
            name = channel.name == null ? "" : channel.name;
            url = legacyRoute(channel);
            group = channel.groupName == null ? "" : channel.groupName;
            tvgId = channel.tvgId == null ? "" : channel.tvgId;
            tvgName = channel.tvgName == null ? "" : channel.tvgName;
            sources = new ArrayList<>();
            sourceScopes = parseScopes(channel.channelScopesJson);
            backupSourceScopes = new HashMap<>();
            if (sourceRows != null) {
                for (BackupSourceEntity row : sourceRows) {
                    if (row == null || row.url == null || row.url.isEmpty()) continue;
                    sources.add(row.url);
                    HashSet<String> scopes = parseScopes(row.scopesJson);
                    if (!scopes.isEmpty()) backupSourceScopes.put(row.url, scopes);
                }
            }
            if (sources.isEmpty() && channel.primaryUrl != null && !channel.primaryUrl.isEmpty()) {
                sources.add(channel.primaryUrl);
            }
            activeSource = Math.max(0, Math.min(channel.activeSource, Math.max(0, sources.size() - 1)));
        }

        private static HashSet<String> parseScopes(String json) {
            HashSet<String> result = new HashSet<>();
            if (json == null || json.isEmpty()) return result;
            try {
                JSONArray values = new JSONArray(json);
                for (int i = 0; i < values.length(); i++) {
                    String scope = values.optString(i, "");
                    // Preserve the exact country/state/city provenance that
                    // RoomCatalogueWriter already persisted with each backup.
                    // The earlier whitelist silently discarded all geo:* tags
                    // on every Room restart/reload.
                    if (ChannelCatalogueScopePolicy.isRetainableScope(scope)) {
                        result.add(scope);
                    }
                }
            } catch (Exception ignored) {
                // A malformed optional scope must not make playable channels disappear.
            }
            return result;
        }
    }


    /** Lightweight channel identity for fast startup; source relations are intentionally omitted. */
    public static final class LightweightChannelRecord {
        public final String roomChannelId;
        public final String name;
        public final String url;
        /** Persisted ranked primary route used as a safe fallback if source rows are absent or corrupt. */
        public final String fallbackUrl;
        public final String group;
        public final String tvgId;
        public final String tvgName;
        public final Set<String> sourceScopes;
        public final int persistedActiveSource;
        public final boolean requiresSourceHydration = true;

        LightweightChannelRecord(ChannelListRow row) {
            roomChannelId = row.id == null ? "" : row.id;
            name = row.name == null ? "" : row.name;
            url = row.legacyPrimaryUrl();
            fallbackUrl = row.primaryUrl == null ? "" : row.primaryUrl;
            group = row.groupName == null ? "" : row.groupName;
            tvgId = row.tvgId == null ? "" : row.tvgId;
            tvgName = row.tvgName == null ? "" : row.tvgName;
            sourceScopes = java.util.Collections.unmodifiableSet(ChannelRecord.parseScopes(row.channelScopesJson));
            persistedActiveSource = Math.max(0, row.activeSource);
        }
    }

    public static final class LightweightSnapshot {
        public final List<LightweightChannelRecord> channels;
        public final Set<String> favorites;
        public final int channelCount;
        public final long catalogueVersion;

        LightweightSnapshot(List<LightweightChannelRecord> channels, Set<String> favorites,
                int channelCount, long catalogueVersion) {
            this.channels = Collections.unmodifiableList(new ArrayList<>(channels));
            this.favorites = Collections.unmodifiableSet(new HashSet<>(favorites));
            this.channelCount = channelCount;
            this.catalogueVersion = catalogueVersion;
        }
    }

    /**
     * Reads a complete lightweight catalogue into a private staging list.
     * Nothing is exposed to the caller until every page, favorites and the
     * catalogue checkpoint have been validated. The caller can then publish
     * the returned immutable snapshot atomically on its UI/state owner.
     */
    public static LightweightSnapshot readLightweight(Context context,
            java.util.function.BooleanSupplier cancelled) {
        if (context == null) throw new IllegalArgumentException("context is null");
        ChannelDao dao = RoomDatabaseProvider.get(context).channelDao();
        CatalogueMigrationEntity initial = dao.getValidatedCheckpoint(MasterCatalogueRepository.MIGRATION_KEY);
        if (initial == null) return null;
        long version = initial.completedAt;
        int total = initial.channelsCount;
        ArrayList<LightweightChannelRecord> staged = new ArrayList<>(Math.max(0, total));
        for (int offset = 0; offset < total; offset += PAGE_SIZE) {
            checkLightweightReadCurrent(dao, version, cancelled);
            List<ChannelListRow> rows = dao.getAllChannelListPage(PAGE_SIZE, offset);
            if (rows == null || rows.isEmpty()) break;
            for (ChannelListRow row : rows) {
                if (row != null) staged.add(new LightweightChannelRecord(row));
            }
        }
        checkLightweightReadCurrent(dao, version, cancelled);
        HashSet<String> favorites = new HashSet<>(dao.getFavoriteLegacyKeys());
        checkLightweightReadCurrent(dao, version, cancelled);
        CatalogueReadCompletenessPolicy.requireComplete(total, staged.size());
        return new LightweightSnapshot(staged, favorites, staged.size(), version);
    }

    private static void checkLightweightReadCurrent(ChannelDao dao, long version,
            java.util.function.BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new CancellationException("lightweight Room read cancelled");
        }
        CatalogueMigrationEntity current = dao.getMigration(MasterCatalogueRepository.MIGRATION_KEY);
        if (current == null || current.completedAt != version) throw new StaleSnapshotException();
    }

    public interface PageConsumer {
        void accept(List<ChannelRecord> page);
    }

    public static final class Snapshot {
        public final List<ChannelRecord> channels;
        public final Set<String> favorites;
        public final int channelCount;
        public final long catalogueVersion;
        Snapshot(List<ChannelRecord> channels, Set<String> favorites, int channelCount,
                long catalogueVersion) {
            this.channels = channels;
            this.favorites = favorites;
            this.channelCount = channelCount;
            this.catalogueVersion = catalogueVersion;
        }
    }

    private RoomCatalogueReader() {}

    private static String legacyRoute(ChannelEntity channel) {
        return legacyRoute(channel.name,channel.legacyKey,channel.primaryUrl);
    }

    static String legacyRoute(String name,String key,String primary){
        String prefix=(name==null?"":name)+"|";
        return key!=null&&key.startsWith(prefix)?key.substring(prefix.length()):
                (primary==null?"":primary);
    }

    /** Route membership only: no scope parsing, source sorting or favorites.
     * Visitor returns true only when every requested route has been found.
     * A missing route requires a complete scan; both paths verify the version. */
    public static Long visitRouteUrls(Context context,java.util.function.Predicate<String> visitor,
            java.util.function.BooleanSupplier paused){
        com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        ChannelDao dao=RoomDatabaseProvider.get(context).channelDao();
        CatalogueMigrationEntity checkpoint=dao.getValidatedCheckpoint(MasterCatalogueRepository.MIGRATION_KEY);
        if(checkpoint==null)return null;
        long version=checkpoint.completedAt;
        int total=checkpoint.channelsCount,loaded=0;
        boolean matched=false;
        for(int offset=0;offset<total&&!matched;offset+=PAGE_SIZE){
            com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
            List<ChannelDao.RouteMembership> page=dao.getRouteMembershipPage(PAGE_SIZE,offset);
            if(page==null||page.isEmpty())break;
            for(ChannelDao.RouteMembership row:page){
                com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
                if(row==null)continue;
                loaded++;
                if(visitRowRoutes(row,visitor,paused)){matched=true;break;}
            }
        }
        com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        CatalogueMigrationEntity end=dao.getMigration(MasterCatalogueRepository.MIGRATION_KEY);
        if(end==null||end.completedAt!=version)throw new StaleSnapshotException();
        if(!matched)CatalogueReadCompletenessPolicy.requireComplete(total,loaded);
        com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        return version;
    }

    static boolean visitRowRoutes(ChannelDao.RouteMembership row,java.util.function.Predicate<String> visitor){
        return visitRowRoutes(row,visitor,null);
    }

    static boolean visitRowRoutes(ChannelDao.RouteMembership row,java.util.function.Predicate<String> visitor,
            java.util.function.BooleanSupplier paused){
        com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        String legacy=legacyRoute(row.name,row.legacyKey,row.primaryUrl);
        if(visitor.test(legacy))return true;
        boolean hasSources=false;
        if(row.urls!=null)for(String source:row.urls){
            // A channel may have many backup routes; yield before hashing the
            // next address, not just at channel/page boundaries.
            com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
            if(source==null||source.isEmpty())continue;
            hasSources=true;
            if(!source.equals(legacy)&&visitor.test(source))return true;
        }
        com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        String primary=row.primaryUrl;
        return !hasSources&&primary!=null&&!primary.isEmpty()&&!primary.equals(legacy)&&visitor.test(primary);
    }


    /** Readiness only: no channel/source objects, no paged catalogue read.
     * A publication must still read a complete current snapshot and check its version. */
    public static boolean hasValidatedCatalogue(Context context) {
        if(context==null)throw new IllegalArgumentException("context is null");
        return RoomDatabaseProvider.get(context).channelDao()
                .getValidatedCheckpoint(MasterCatalogueRepository.MIGRATION_KEY)!=null;
    }

    /** Returns null when the one-time seed/checkpoint is absent or inconsistent. */
    public static Snapshot read(Context context) {
        return read(context, null);
    }

    /**
     * Paged startup variant. A consumer can convert each page directly into the
     * Activity model, avoiding a second full in-memory copy of a large catalogue.
     */
    public static Snapshot read(Context context, PageConsumer consumer) {
        return read(context, consumer, null);
    }

    /** Worker reads can yield between bounded pages; never publish an incomplete result. */
    public static Snapshot read(Context context, PageConsumer consumer, java.util.function.BooleanSupplier paused) {
        if (paused != null) com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        if (context == null) throw new IllegalArgumentException("context is null");
        ChannelDao dao = RoomDatabaseProvider.get(context).channelDao();
        CatalogueMigrationEntity initialCheckpoint =
                dao.getValidatedCheckpoint(MasterCatalogueRepository.MIGRATION_KEY);
        if (initialCheckpoint == null) return null;
        final long catalogueVersion = initialCheckpoint.completedAt;
        ArrayList<ChannelRecord> allRows = consumer == null ? new ArrayList<>() : null;
        int total = initialCheckpoint.channelsCount;
        int loaded = 0;
        for (int offset = 0; offset < total; offset += PAGE_SIZE) {
            if (paused != null) com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
            List<ChannelWithSources> page = dao.getAllChannelsPage(PAGE_SIZE, offset);
            if (page == null || page.isEmpty()) break;
            ArrayList<ChannelRecord> records = new ArrayList<>(page.size());
            for (ChannelWithSources item : page) {
                if (paused != null) com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
                if (item == null || item.channel == null) continue;
                records.add(new ChannelRecord(item.channel, item.getSourcesInPriorityOrder()));
            }
            loaded += records.size();
            if (consumer == null) allRows.addAll(records);
            else consumer.accept(records);
        }
        if (paused != null) com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        HashSet<String> favorites = new HashSet<>(dao.getFavoriteLegacyKeys());
        CatalogueMigrationEntity finalCheckpoint =
                dao.getMigration(MasterCatalogueRepository.MIGRATION_KEY);
        // Check the optimistic checkpoint BEFORE classifying a page-count
        // mismatch. A full snapshot committed between pages can legitimately
        // change the row count: that is a retryable conflict, not data damage.
        if (finalCheckpoint == null || finalCheckpoint.completedAt != catalogueVersion) {
            throw new StaleSnapshotException();
        }
        // A truncated read without any intervening write is a real structural
        // failure. Do not retry it endlessly or publish a partial directory.
        CatalogueReadCompletenessPolicy.requireComplete(total, loaded);
        if (paused != null) com.wodedianshi.tv.SourceProbeTimePolicy.checkPublicationPaused(paused);
        return new Snapshot(consumer == null ? allRows : java.util.Collections.emptyList(),
                favorites, loaded, catalogueVersion);
    }
}
