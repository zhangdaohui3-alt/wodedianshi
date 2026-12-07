package com.wodedianshi.tv;

import android.content.Context;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the playable replay list from the canonical Room EPG window and the
 * exact source URLs owned by the selected channel. This class performs no
 * playback and never infers ownership from channel labels or URL similarity.
 */
public final class ReplayProgrammeCatalog {
    public static final class SourceRoute {
        public final String url;
        public final Set<String> scopes;
        public final RoomCatalogueWriter.SourceReplayMetadata replay;
        public SourceRoute(String url, Set<String> scopes,
                RoomCatalogueWriter.SourceReplayMetadata replay) {
            this.url=url==null?"":url.trim();
            this.scopes=scopes==null?Collections.emptySet():
                    Collections.unmodifiableSet(new java.util.HashSet<>(scopes));
            this.replay=replay;
        }
    }

    public static final class Programme {
        public final String title, description, providerChannelId;
        public final long startMillis, endMillis;
        public final List<ReplayProgrammeCandidatePolicy.Candidate> routes;
        private Programme(EpgProgrammeEntity row,
                List<ReplayProgrammeCandidatePolicy.Candidate> routes) {
            title=row.title;description=row.description;providerChannelId=row.providerChannelId;
            startMillis=row.startMillis;endMillis=row.endMillis;
            this.routes=Collections.unmodifiableList(new ArrayList<>(routes));
        }
    }

    private ReplayProgrammeCatalog() {}

    /**
     * Must be called from a worker thread: Room's synchronous DAO read is
     * intentionally kept off the UI thread. The returned list contains only
     * programmes with at least one independently validated exact replay route.
     */
    public static List<Programme> readPlayableWindow(Context context, String canonicalChannelId,
            long windowStart, long windowEnd, List<SourceRoute> exactRoutes, long nowMillis) {
        if(context==null||empty(canonicalChannelId)||windowEnd<=windowStart
                ||exactRoutes==null||exactRoutes.isEmpty()||nowMillis<=0L)
            return Collections.emptyList();
        List<EpgProgrammeEntity> rows=EpgProgrammeStore.readWindow(
                context.getApplicationContext(),canonicalChannelId,windowStart,windowEnd);
        if(rows==null||rows.isEmpty())return Collections.emptyList();

        // XMLTV feeds may repeat the same programme. Merge only identical
        // provider identity and time/title; different provider IDs stay separate.
        LinkedHashMap<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> ready=
                new LinkedHashMap<>();
        LinkedHashMap<String,EpgProgrammeEntity> representatives=new LinkedHashMap<>();
        for(EpgProgrammeEntity row:rows) {
            if(row==null||!canonicalChannelId.equals(row.channelId))continue;
            String key=row.startMillis+"|"+row.endMillis+"|"+clean(row.providerChannelId)
                    +"|"+clean(row.title);
            ArrayList<ReplayProgrammeCandidatePolicy.Candidate> resolved=ready.get(key);
            if(resolved==null){resolved=new ArrayList<>();ready.put(key,resolved);representatives.put(key,row);}
            for(SourceRoute route:exactRoutes) {
                if(route==null||empty(route.url)||route.replay==null)continue;
                ReplayProgrammeCandidatePolicy.Candidate candidate=
                        ReplayProgrammeCandidatePolicy.resolve(canonicalChannelId,route.url,
                                route.scopes,route.replay,row,nowMillis);
                if(!candidate.isReady())continue;
                boolean duplicate=false;
                for(ReplayProgrammeCandidatePolicy.Candidate existing:resolved)
                    if(existing.endpoint.equals(candidate.endpoint)){duplicate=true;break;}
                if(!duplicate)resolved.add(candidate);
            }
        }
        ArrayList<Programme> result=new ArrayList<>();
        for(Map.Entry<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> entry:ready.entrySet())
            if(!entry.getValue().isEmpty())
                result.add(new Programme(representatives.get(entry.getKey()),entry.getValue()));
        return Collections.unmodifiableList(result);
    }

    private static String clean(String value){return value==null?"":value.trim();}
    private static boolean empty(String value){return clean(value).isEmpty();}
}
