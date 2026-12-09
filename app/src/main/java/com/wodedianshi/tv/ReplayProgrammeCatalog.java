package com.wodedianshi.tv;

import android.content.Context;
import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds replay choices from canonical Room EPG rows and exact source ownership.
 * It never infers ownership from channel labels or URL similarity.
 */
public final class ReplayProgrammeCatalog {
    public static final class SourceRoute {
        public final String url;
        public final Set<String> scopes;
        public final RoomCatalogueWriter.SourceReplayMetadata replay;
        /** Existing catalogue source rank; lower priority is tried first. */
        public final int priority;
        public SourceRoute(String url, Set<String> scopes,
                RoomCatalogueWriter.SourceReplayMetadata replay) {
            this(url,scopes,replay,Integer.MAX_VALUE);
        }
        public SourceRoute(String url, Set<String> scopes,
                RoomCatalogueWriter.SourceReplayMetadata replay,int priority) {
            this.url=url==null?"":url.trim();
            this.scopes=scopes==null?Collections.emptySet():
                    Collections.unmodifiableSet(new java.util.HashSet<>(scopes));
            this.replay=replay;
            this.priority=priority;
        }
    }

    public static final class Programme {
        public final String title, description, providerChannelId, catchupId;
        public final long startMillis, endMillis;
        public final List<ReplayProgrammeCandidatePolicy.Candidate> routes;
        private Programme(EpgProgrammeEntity row, String catchupId,
                List<ReplayProgrammeCandidatePolicy.Candidate> routes) {
            title=row.title;description=row.description;providerChannelId=row.providerChannelId;
            this.catchupId=catchupId==null?"":catchupId;
            startMillis=row.startMillis;endMillis=row.endMillis;
            this.routes=Collections.unmodifiableList(new ArrayList<>(routes));
        }
    }

    static Programme retryIdentity(ReplayPlaybackRequest request) {
        if(request==null)return null;
        EpgProgrammeEntity identity=new EpgProgrammeEntity(
                "replay-retry",request.canonicalChannelId,request.tvgId,
                request.programmeStartMillis,request.programmeEndMillis,
                request.title,"",0L);
        return new Programme(identity,identity.catchupId,Collections.emptyList());
    }

    /**
     * Per-query counters make an empty replay list diagnosable without weakening
     * exact source ownership or pretending that EPG rows are playable streams.
     */
    public static final class Diagnostics {
        public int epgRowsSeen;
        public int malformedRows;
        public int routesSeen;
        public int routesWithoutMetadata;
        public int candidatesChecked;
        public int readyCandidates;
        private final EnumMap<ReplayProgrammeCandidatePolicy.Status,Integer> failures =
                new EnumMap<>(ReplayProgrammeCandidatePolicy.Status.class);

        private void record(ReplayProgrammeCandidatePolicy.Candidate candidate) {
            if (candidate == null) return;
            candidatesChecked++;
            if (candidate.isReady()) {
                readyCandidates++;
            } else {
                ReplayProgrammeCandidatePolicy.Status status = candidate.status;
                Integer count = failures.get(status);
                failures.put(status, count == null ? 1 : count + 1);
            }
        }

        private void recordMissingMetadata() {
            routesWithoutMetadata++;
            Integer count=failures.get(ReplayProgrammeCandidatePolicy.Status.MISSING_SOURCE_METADATA);
            failures.put(ReplayProgrammeCandidatePolicy.Status.MISSING_SOURCE_METADATA,
                    count==null?1:count+1);
        }

        public int count(ReplayProgrammeCandidatePolicy.Status status) {
            Integer value=failures.get(status);
            return value==null?0:value;
        }

        public String summary() {
            StringBuilder out=new StringBuilder();
            out.append("epgRows=").append(epgRowsSeen)
               .append(", malformedRows=").append(malformedRows)
               .append(", routes=").append(routesSeen)
               .append(", routesWithoutMetadata=").append(routesWithoutMetadata)
               .append(", candidates=").append(candidatesChecked)
               .append(", ready=").append(readyCandidates);
            for (ReplayProgrammeCandidatePolicy.Status status:
                    ReplayProgrammeCandidatePolicy.Status.values()) {
                int count=count(status);
                if(count>0)out.append(", ").append(status.name()).append('=').append(count);
            }
            return out.toString();
        }
    }

    private ReplayProgrammeCatalog() {}

    /** Room read wrapper. Call only from a worker thread. */
    public static List<Programme> readPlayableWindow(Context context, String canonicalChannelId,
            long windowStart, long windowEnd, List<SourceRoute> exactRoutes, long nowMillis) {
        if(context==null||empty(canonicalChannelId)||windowEnd<=windowStart
                ||exactRoutes==null||exactRoutes.isEmpty()||nowMillis<=0L)
            return Collections.emptyList();
        List<EpgProgrammeEntity> rows=EpgProgrammeStore.readWindow(
                context.getApplicationContext(),canonicalChannelId,windowStart,windowEnd);
        return resolveRows(canonicalChannelId,rows,exactRoutes,nowMillis);
    }

    /**
     * Pure resolver separated from Room I/O so exact ownership, duplicate-feed
     * merging and fail-closed filtering can be unit-tested without Android.
     */
    public static List<Programme> resolveRows(String canonicalChannelId,
            List<EpgProgrammeEntity> rows,List<SourceRoute> exactRoutes,long nowMillis) {
        return resolveRows(canonicalChannelId,rows,exactRoutes,nowMillis,null);
    }

    public static List<Programme> resolveRows(String canonicalChannelId,
            List<EpgProgrammeEntity> rows,List<SourceRoute> exactRoutes,long nowMillis,
            Diagnostics diagnostics) {
        if(diagnostics!=null) {
            diagnostics.epgRowsSeen=rows==null?0:rows.size();
            diagnostics.routesSeen=exactRoutes==null?0:exactRoutes.size();
        }
        if(empty(canonicalChannelId)||rows==null||rows.isEmpty()||exactRoutes==null
                ||exactRoutes.isEmpty()||nowMillis<=0L)return Collections.emptyList();
        // Super ITV keeps a ranked candidate pool rather than exposing every
        // discovered route. MyTV reuses its own source-ranker order and bounds
        // the pool to avoid slow, noisy source lists on TV hardware.
        ArrayList<SourceRoute> rankedRoutes=new ArrayList<>(exactRoutes);
        rankedRoutes.sort((left,right)->Integer.compare(left.priority,right.priority));
        if(rankedRoutes.size()>40)rankedRoutes.subList(40,rankedRoutes.size()).clear();
        LinkedHashMap<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> ready=
                new LinkedHashMap<>();
        LinkedHashMap<String,EpgProgrammeEntity> representatives=new LinkedHashMap<>();
        LinkedHashMap<String,String> providerCatchupIds=new LinkedHashMap<>();
        java.util.HashSet<String> conflictingCatchupIds=new java.util.HashSet<>();
        for(EpgProgrammeEntity row:rows) {
            if(row==null||!canonicalChannelId.equals(row.channelId)
                    ||row.endMillis<=row.startMillis||empty(row.providerChannelId)
                    ||empty(row.title)) {
                if(diagnostics!=null)diagnostics.malformedRows++;
                continue;
            }
            String key=row.startMillis+"|"+row.endMillis+"|"+clean(row.providerChannelId)
                    +"|"+clean(row.title);
            ArrayList<ReplayProgrammeCandidatePolicy.Candidate> resolved=ready.get(key);
            if(resolved==null){
                resolved=new ArrayList<>();ready.put(key,resolved);representatives.put(key,row);
                providerCatchupIds.put(key,clean(row.catchupId));
            } else {
                String previousId=providerCatchupIds.get(key),incomingId=clean(row.catchupId);
                if(!previousId.isEmpty()&&!incomingId.isEmpty()&&!previousId.equals(incomingId))
                    conflictingCatchupIds.add(key);
                else if(previousId.isEmpty()&&!incomingId.isEmpty())
                    providerCatchupIds.put(key,incomingId);
            }
            for(SourceRoute route:rankedRoutes) {
                if(route==null||empty(route.url)||route.replay==null) {
                    if(diagnostics!=null)diagnostics.recordMissingMetadata();
                    continue;
                }
                ReplayProgrammeCandidatePolicy.Candidate candidate=
                        ReplayProgrammeCandidatePolicy.resolve(canonicalChannelId,route.url,
                                route.scopes,route.replay,row,nowMillis);
                if(diagnostics!=null)diagnostics.record(candidate);
                if(!candidate.isReady())continue;
                boolean duplicate=false;
                for(ReplayProgrammeCandidatePolicy.Candidate existing:resolved)
                    if(existing.endpoint.equals(candidate.endpoint)){duplicate=true;break;}
                if(!duplicate)resolved.add(candidate);
            }
        }
        ArrayList<Programme> result=new ArrayList<>();
        for(Map.Entry<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> entry:ready.entrySet())
            if(!entry.getValue().isEmpty()&&!conflictingCatchupIds.contains(entry.getKey())) {
                String key=entry.getKey();
                result.add(new Programme(representatives.get(key),providerCatchupIds.get(key),entry.getValue()));
            }
        return Collections.unmodifiableList(result);
    }

    private static String clean(String value){return value==null?"":value.trim();}
    private static boolean empty(String value){return clean(value).isEmpty();}
}