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

    private ReplayProgrammeCatalog() {}

    /** Room read wrapper. Call only from a worker thread. */
    public static List<Programme> readPlayableWindow(Context context, String canonicalChannelId,
            long windowStart, long windowEnd, List<SourceRoute> exactRoutes, long nowMillis) {
        if(context==null||empty(canonicalChannelId)||windowEnd<=windowStart
                ||exactRoutes==null||nowMillis<=0L)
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
        if(empty(canonicalChannelId)||rows==null||rows.isEmpty()||nowMillis<=0L)
            return Collections.emptyList();
        // Super ITV keeps a ranked candidate pool rather than exposing every
        // discovered route. MyTV reuses its own source-ranker order and bounds
        // the pool to avoid slow, noisy source lists on TV hardware.
        ArrayList<SourceRoute> rankedRoutes=rankedRoutes(exactRoutes);
        LinkedHashMap<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> ready=
                new LinkedHashMap<>();
        LinkedHashMap<String,EpgProgrammeEntity> representatives=new LinkedHashMap<>();
        LinkedHashMap<String,String> providerCatchupIds=new LinkedHashMap<>();
        java.util.HashSet<String> conflictingCatchupIds=new java.util.HashSet<>();
        for(EpgProgrammeEntity row:rows) {
            if(row==null||!canonicalChannelId.equals(row.channelId)
                    ||row.endMillis<=row.startMillis||empty(row.providerChannelId)
                    ||empty(row.title))continue;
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
                if(route==null||empty(route.url)||route.replay==null)continue;
                ReplayProgrammeCandidatePolicy.Candidate candidate=
                        ReplayProgrammeCandidatePolicy.resolve(canonicalChannelId,route.url,
                                route.scopes,route.replay,row,nowMillis);
                if(!candidate.isReady())continue;
                boolean duplicate=false;
                for(ReplayProgrammeCandidatePolicy.Candidate existing:resolved) {
                    // An endpoint is not a complete route identity: independent
                    // playlist owners may publish the same URL. Keep both owners
                    // so click-time Room revalidation and retry can fall through
                    // to the still-owned route if one feed disappears.
                    if(existing.endpoint.equals(candidate.endpoint)
                            &&existing.request!=null&&candidate.request!=null
                            &&existing.request.providerId.equals(candidate.request.providerId)){
                        duplicate=true;break;
                    }
                }
                if(!duplicate)resolved.add(candidate);
            }
        }
        ArrayList<Programme> result=new ArrayList<>();
        for(Map.Entry<String,ArrayList<ReplayProgrammeCandidatePolicy.Candidate>> entry:ready.entrySet()) {
            String key=entry.getKey();
            ArrayList<ReplayProgrammeCandidatePolicy.Candidate> programmeRoutes=entry.getValue();
            // Conflicting provider catch-up IDs make route ownership ambiguous,
            // but must never erase the underlying EPG programme from the guide.
            if(conflictingCatchupIds.contains(key))programmeRoutes=new ArrayList<>();
            result.add(new Programme(representatives.get(key),providerCatchupIds.get(key),programmeRoutes));
        }
        return Collections.unmodifiableList(result);
    }

    /** True only when at least one programme has a concrete route candidate. */
    public static boolean hasAnyPlayableRoute(List<Programme> programmes) {
        if (programmes == null || programmes.isEmpty()) return false;
        for (Programme programme : programmes) {
            if (programme != null && programme.routes != null && !programme.routes.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bounds ordinary source fan-out without dropping the independent replay
     * providers. Their high synthetic priorities must not make them disappear
     * when a channel already has forty or more live backups.
     */
    static ArrayList<SourceRoute> rankedRoutes(List<SourceRoute> exactRoutes) {
        ArrayList<SourceRoute> ranked = new ArrayList<>();
        if (exactRoutes != null) ranked.addAll(exactRoutes);
        ranked.sort((left, right) -> Integer.compare(left.priority, right.priority));
        if (ranked.size() <= 40) return ranked;

        SourceRoute bestYangshipin = null;
        SourceRoute bestMigu = null;
        for (SourceRoute route : ranked) {
            if (route == null || route.replay == null) continue;
            if (bestYangshipin == null
                    && "yangshipin".equalsIgnoreCase(clean(route.replay.catchup))) {
                bestYangshipin = route;
            }
            if (bestMigu == null
                    && MiguReplayPolicy.isMiguReplayRoute(route.url, route.replay)) {
                bestMigu = route;
            }
            if (bestYangshipin != null && bestMigu != null) break;
        }

        ArrayList<SourceRoute> bounded = new ArrayList<>(ranked.subList(0, 40));
        if (bestYangshipin != null && !bounded.contains(bestYangshipin))
            bounded.add(bestYangshipin);
        if (bestMigu != null && !bounded.contains(bestMigu))
            bounded.add(bestMigu);
        bounded.sort((left, right) -> Integer.compare(left.priority, right.priority));
        return bounded;
    }

    private static String clean(String value){return value==null?"":value.trim();}
    private static boolean empty(String value){return clean(value).isEmpty();}
}