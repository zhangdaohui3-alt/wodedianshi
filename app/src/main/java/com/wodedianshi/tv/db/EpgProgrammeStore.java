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
                    programme.providerChannelId,programme.startMillis,programme.endMillis,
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

    /** Returns canonical channel IDs represented by EPG rows in this window. */
    public static List<String> readChannelIds(Context context,long windowStart,long windowEnd) {
        if(context==null||windowEnd<=windowStart)return Collections.emptyList();
        List<String> ids=RoomDatabaseProvider.get(context.getApplicationContext())
                .epgProgrammeDao().getChannelIdsForWindow(windowStart,windowEnd);
        return ids==null?Collections.emptyList():Collections.unmodifiableList(new ArrayList<>(ids));
    }

    public static int pruneExpired(Context context,long nowMillis,long retentionMillis) {
        if(context==null||nowMillis<=0L||retentionMillis<=0L)
            throw new IllegalArgumentException("Invalid EPG retention");
        return RoomDatabaseProvider.get(context.getApplicationContext()).epgProgrammeDao()
                .deleteExpired(nowMillis-retentionMillis);
    }

    private static boolean empty(String value){return value==null||value.trim().isEmpty();}
}
