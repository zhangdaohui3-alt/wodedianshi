package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import com.wodedianshi.tv.db.RoomCatalogueWriter;
import java.util.Set;

/**
 * Joins one EPG row to the exact live source's catch-up ownership metadata.
 * No channel-name, URL similarity, or cross-source fallback is permitted.
 */
public final class ReplayProgrammeCandidatePolicy {
    // Kodi IPTV Simple documents five days as its default catch-up window.
    // Apply only when a source explicitly declares catch-up but omits retention.
    public static final long DEFAULT_RETENTION_DAYS = 5L;

    public enum Status {
        READY, NOT_CHINA_SOURCE, MISSING_LIVE_ROUTE, MISSING_SOURCE_METADATA,
        AMBIGUOUS_SOURCE_OWNER, MISSING_PROVIDER_CHANNEL_ID, EPG_ID_MISMATCH,
        INVALID_RETENTION, INVALID_CATCHUP_CORRECTION, PROGRAMME_OUTSIDE_RETENTION, INVALID_PROGRAMME_WINDOW, INVALID_CATCHUP_ENDPOINT
    }

    public static final class Candidate {
        public final Status status;
        public final String endpoint;
        /** Provider-side channel identity associated with this exact source route. */
        public final String providerChannelId;
        public final ReplayRequestPolicy.Request request;
        private Candidate(Status status, String endpoint, String providerChannelId,
                ReplayRequestPolicy.Request request) {
            this.status=status; this.endpoint=endpoint;
            this.providerChannelId=providerChannelId==null?"":providerChannelId;
            this.request=request;
        }
        public boolean isReady(){return status==Status.READY;}
    }

    private ReplayProgrammeCandidatePolicy(){}

    public static Candidate resolve(String canonicalChannelId, String liveUrl,
            Set<String> exactSourceScopes, RoomCatalogueWriter.SourceReplayMetadata metadata,
            EpgProgrammeEntity programme, long nowMillis) {
        if(exactSourceScopes==null||!exactSourceScopes.contains("china"))
            return failed(Status.NOT_CHINA_SOURCE);
        if(empty(canonicalChannelId)||empty(liveUrl))return failed(Status.MISSING_LIVE_ROUTE);
        if(metadata==null||empty(metadata.catchup)
                ||empty(metadata.playlistSourceId))
            return failed(Status.MISSING_SOURCE_METADATA);
        boolean automaticMode=M3uCatchupTemplatePolicy.supportsAutomaticMode(metadata.catchup);
        if(!automaticMode&&empty(metadata.catchupSource))return failed(Status.MISSING_SOURCE_METADATA);
        if(ReplaySourceOwnershipPolicy.AMBIGUOUS_SOURCE_ID.equals(metadata.playlistSourceId))
            return failed(Status.AMBIGUOUS_SOURCE_OWNER);
        if(empty(metadata.tvgId))return failed(Status.MISSING_PROVIDER_CHANNEL_ID);
        if(programme==null||empty(programme.providerChannelId)
                ||!metadata.tvgId.equals(programme.providerChannelId))
            return failed(Status.EPG_ID_MISMATCH);
        long days;
        try{
            days=empty(metadata.catchupDays)?DEFAULT_RETENTION_DAYS
                    :Long.parseLong(metadata.catchupDays.trim());
        }catch(NumberFormatException invalid){return failed(Status.INVALID_RETENTION);}
        if(days<=0L||days>365L)return failed(Status.INVALID_RETENTION);
        long retentionMillis;
        try{retentionMillis=Math.multiplyExact(days,86400000L);}
        catch(ArithmeticException overflow){return failed(Status.INVALID_RETENTION);}
        long correctionMillis;
        try {
            String raw=metadata.catchupCorrection==null?"":metadata.catchupCorrection.trim();
            double hours=raw.isEmpty()?0.0d:Double.parseDouble(raw);
            if(Double.isNaN(hours)||Double.isInfinite(hours)||hours < -12.0d||hours > 14.0d)
                return failed(Status.INVALID_CATCHUP_CORRECTION);
            correctionMillis=Math.round(hours*3600000.0d);
        } catch(NumberFormatException invalid) {
            return failed(Status.INVALID_CATCHUP_CORRECTION);
        }
        final long correctedStart,correctedEnd,correctedNow;
        try {
            correctedStart=Math.addExact(programme.startMillis,correctionMillis);
            correctedEnd=Math.addExact(programme.endMillis,correctionMillis);
            correctedNow=Math.addExact(nowMillis,correctionMillis);
        } catch(ArithmeticException overflow) {
            return failed(Status.INVALID_CATCHUP_CORRECTION);
        }
        // XMLTV programme rows have no provider-owned catchup-id. Mark the
        // internal key synthetic so {catchup-id} templates are rejected.
        // Only the explicit XMLTV catchup-id can satisfy {catchup-id}.
        // Keep the synthetic identity for timestamp-based templates, where
        // the ID is not consumed, but never expose it as a provider identifier.
        String programmeKey=empty(programme.catchupId)
                ?"xmltv:"+programme.channelId+"|"+programme.startMillis
                :programme.catchupId.trim();
        ReplayRequestPolicy.Request request=ReplayRequestPolicy.create(
                metadata.playlistSourceId,metadata.catchup,canonicalChannelId,programmeKey,
                correctedStart,correctedEnd,correctedNow,retentionMillis);
        if(!request.isReady())return new Candidate(
                request.status==ReplayRequestPolicy.Status.OUTSIDE_RETENTION
                        ?Status.PROGRAMME_OUTSIDE_RETENTION:Status.INVALID_PROGRAMME_WINDOW,"",metadata.tvgId,request);
        M3uCatchupTemplatePolicy.Result resolved=M3uCatchupTemplatePolicy.resolve(
                liveUrl,metadata.catchup,metadata.catchupSource,request);
        if(!resolved.isResolved())return new Candidate(Status.INVALID_CATCHUP_ENDPOINT,"",metadata.tvgId,request);
        return new Candidate(Status.READY,resolved.endpoint,metadata.tvgId,request);
    }

    /** Creates a bounded candidate for an independent provider resolver. */
    public static Candidate externalProvider(String providerId, String resolverId,
            String canonicalChannelId, EpgProgrammeEntity programme,
            long nowMillis, long retentionMillis, String endpointIdentity) {
        if (programme == null || empty(programme.providerChannelId)
                || empty(endpointIdentity)) return failed(Status.INVALID_CATCHUP_ENDPOINT);
        String programmeId = programme.startMillis + "|" + programme.endMillis + "|"
                + programme.providerChannelId + "|" + programme.title;
        ReplayRequestPolicy.Request request = ReplayRequestPolicy.create(
                providerId, resolverId, canonicalChannelId, programmeId,
                programme.startMillis, programme.endMillis, nowMillis, retentionMillis);
        if (!request.isReady()) return failed(Status.PROGRAMME_OUTSIDE_RETENTION);
        return new Candidate(Status.READY, endpointIdentity, programme.providerChannelId, request);
    }

    /** Copies a freshly resolved provider endpoint without changing route ownership. */
    public static Candidate withResolvedEndpoint(Candidate candidate, String endpoint) {
        if (candidate == null || !candidate.isReady() || candidate.request == null
                || empty(endpoint)) return failed(Status.INVALID_CATCHUP_ENDPOINT);
        return new Candidate(Status.READY, endpoint.trim(), candidate.providerChannelId,
                candidate.request);
    }

    /** Fresh catalogue validation must retain the route explicitly selected by the viewer. */
    public static boolean matchesSelectedRoute(Candidate candidate,
            String providerId,String endpoint) {
        return candidate!=null&&candidate.isReady()&&candidate.request!=null
                &&!empty(providerId)&&!empty(endpoint)
                &&providerId.trim().equals(candidate.request.providerId)
                &&endpoint.trim().equals(candidate.endpoint);
    }

    private static Candidate failed(Status status){return new Candidate(status,"","",null);}
    private static boolean empty(String value){return value==null||value.trim().isEmpty();}
}
