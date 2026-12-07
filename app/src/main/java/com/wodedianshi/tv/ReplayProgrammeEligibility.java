package com.wodedianshi.tv;

/**
 * Joins normalized EPG programme identity, explicit per-provider capability,
 * and the replay retention window. It never guesses support or resolves a URL.
 */
public final class ReplayProgrammeEligibility {
    private ReplayProgrammeEligibility() {}
    public enum Status {
        ELIGIBLE, MISSING_PROGRAMME, MISSING_CAPABILITY, CAPABILITY_DISABLED,
        CHANNEL_MISMATCH, MISSING_PROVIDER_PROGRAMME_ID, WINDOW_UNAVAILABLE
    }
    public static final class Eligible {
        public final String providerId,resolverId,channelId,programmeId,programmeIdentity;
        public final long programmeStartMillis,programmeEndMillis,replayStartMillis,replayEndMillis,retentionMillis;
        private Eligible(ReplayCapabilityPolicy.Capability c,EpgProgrammePolicy.Programme p,ReplayWindowPolicy.Window w){
            providerId=c.providerId;resolverId=c.resolverId;channelId=p.channelId;
            programmeIdentity=clean(p.channelId)+"|"+p.startMillis+"|"+clean(p.title).toLowerCase(java.util.Locale.ROOT);
            String providerProgrammeId=p.providerProgrammeIdFor(c.providerId);
            // Time-template M3U catch-up is keyed by channel + programme window;
            // it does not require a provider-owned episode ID. Keep a namespaced
            // canonical identity for request validation without inventing one.
            programmeId=providerProgrammeId.isEmpty()
                    ? "xmltv:"+programmeIdentity : providerProgrammeId;
            programmeStartMillis=p.startMillis;programmeEndMillis=p.endMillis;
            replayStartMillis=w.startMillis;replayEndMillis=w.endMillis;retentionMillis=c.retentionMillis;
        }
    }
    public static final class Result {
        public final Status status; public final Eligible eligible;
        private Result(Status s,Eligible e){status=s;eligible=e;}
        public boolean isEligible(){return status==Status.ELIGIBLE&&eligible!=null;}
    }
    public static Result evaluate(EpgProgrammePolicy.Programme programme,
            ReplayCapabilityPolicy.Capability capability,long nowMillis){
        if(programme==null)return result(Status.MISSING_PROGRAMME,null);
        if(capability==null)return result(Status.MISSING_CAPABILITY,null);
        if(!capability.isEnabled())return result(Status.CAPABILITY_DISABLED,null);
        if(!clean(programme.channelId).equals(capability.channelId))return result(Status.CHANNEL_MISMATCH,null);
        String providerProgrammeId=programme.providerProgrammeIdFor(capability.providerId);
        if(providerProgrammeId.isEmpty()
                &&!M3uCatchupProviderResolver.RESOLVER_ID.equals(capability.resolverId))
            return result(Status.MISSING_PROVIDER_PROGRAMME_ID,null);
        ReplayWindowPolicy.Window window=ReplayWindowPolicy.resolve(nowMillis,programme.startMillis,
                programme.endMillis,capability.retentionMillis,true);
        if(!window.isAvailable())return result(Status.WINDOW_UNAVAILABLE,null);
        return result(Status.ELIGIBLE,new Eligible(capability,programme,window));
    }
    private static Result result(Status s,Eligible e){return new Result(s,e);}
    private static String clean(String s){return s==null?"":s.trim();}
}
