package com.wodedianshi.tv.db;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Validates a complete mapped batch before atomically replacing one feed's cache. */
public final class EpgProgrammeStore {
    private static final int MAX_PROGRAMMES_PER_FEED=50000;
    private EpgProgrammeStore() {}

    public static int publishCompleteFeed(Context context,String feedId,
            List<RoomCatalogueEpgMapping.MappedProgramme> mapped,long fetchedAt) {
        if(context==null||feedId==null||feedId.trim().isEmpty()||mapped==null
                ||mapped.isEmpty()||mapped.size()>MAX_PROGRAMMES_PER_FEED||fetchedAt<=0L)
            throw new IllegalArgumentException("Invalid or empty EPG feed publication");
        ArrayList<EpgProgrammeEntity> rows=new ArrayList<>(mapped.size());
        for(RoomCatalogueEpgMapping.MappedProgramme programme:mapped) {
            if(programme==null||empty(programme.canonicalChannelId)
                    ||empty(programme.providerChannelId)||programme.startMillis<=0L
                    ||programme.endMillis<=programme.startMillis||empty(programme.title))
                throw new IllegalArgumentException("Invalid mapped EPG programme");
            rows.add(new EpgProgrammeEntity(feedId.trim(),programme.canonicalChannelId,
                    programme.providerChannelId,programme.catchupId,programme.startMillis,programme.endMillis,
                    programme.title,programme.description==null?"":programme.description,fetchedAt));
        }
        EpgProgrammeDao dao=RoomDatabaseProvider.get(context.getApplicationContext()).epgProgrammeDao();
        dao.replaceFeed(feedId.trim(),Collections.unmodifiableList(rows));
        return rows.size();
    }

    public static List<EpgProgrammeEntity> readWindow(Context context,String channelId,
            long windowStart,long windowEnd) {
        if(context==null||empty(channelId)||windowEnd<=windowStart)
            return Collections.emptyList();
        return RoomDatabaseProvider.get(context.getApplicationContext()).epgProgrammeDao()
                .getForChannelWindow(channelId,windowStart,windowEnd);
    }

    /**
     * Incrementally publish provider-owned programme rows without replacing
     * other feeds or deleting dates whose request temporarily failed. Migu
     * historical EPG is fetched day-by-day, so successful days are retained.
     */
    public static int upsertProviderProgrammes(Context context,
            List<EpgProgrammeEntity> programmes) {
        if (context == null || programmes == null || programmes.isEmpty()
                || programmes.size() > MAX_PROGRAMMES_PER_FEED)
            throw new IllegalArgumentException("Invalid provider EPG batch");
        ArrayList<EpgProgrammeEntity> rows = new ArrayList<>(programmes.size());
        String feedId = null;
        for (EpgProgrammeEntity programme : programmes) {
            if (programme == null || empty(programme.feedId)
                    || empty(programme.channelId) || empty(programme.providerChannelId)
                    || programme.startMillis <= 0L || programme.endMillis <= programme.startMillis
                    || empty(programme.title) || programme.fetchedAt <= 0L)
                throw new IllegalArgumentException("Invalid provider EPG programme");
            if (feedId == null) feedId = programme.feedId;
            else if (!feedId.equals(programme.feedId))
                throw new IllegalArgumentException("Provider EPG batch mixes feed identities");
            rows.add(programme);
        }
        RoomDatabaseProvider.get(context.getApplicationContext())
                .epgProgrammeDao().insertAll(Collections.unmodifiableList(rows));
        return rows.size();
    }

    /**
     * Remove historical rows belonging to superseded Migu ProgramIDs after a
     * successful catalogue refresh. Keep every currently advertised Migu feed
     * and all non-Migu EPG providers (including CNTV) untouched.
     */
    public static int pruneObsoleteMiguFeeds(Context context, String channelId,
            List<String> activeFeedIds) {
        if (context == null || empty(channelId) || activeFeedIds == null
                || activeFeedIds.isEmpty()) return 0;
        ArrayList<String> active = new ArrayList<>();
        for (String feedId : activeFeedIds) {
            if (feedId != null && feedId.startsWith("migu-") && !active.contains(feedId))
                active.add(feedId);
        }
        if (active.isEmpty()) return 0;
        return RoomDatabaseProvider.get(context.getApplicationContext())
                .epgProgrammeDao().deleteObsoleteMiguFeeds(channelId.trim(),
                        Collections.unmodifiableList(active));
    }

    public static int pruneExpired(Context context,long nowMillis,long retentionMillis) {
        if(context==null||nowMillis<=0L||retentionMillis<=0L)
            throw new IllegalArgumentException("Invalid EPG retention");
        return RoomDatabaseProvider.get(context.getApplicationContext()).epgProgrammeDao()
                .deleteExpired(nowMillis-retentionMillis);
    }

    private static boolean empty(String value){return value==null||value.trim().isEmpty();}
}
