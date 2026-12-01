package com.wodedianshi.tv;

/** Explicit replay capability metadata; EPG presence never implies replay support. */
public final class ReplayCapabilityPolicy {
    private ReplayCapabilityPolicy() {}
    public enum Status { ENABLED, UNKNOWN_OR_DISABLED, INVALID_PROVIDER, INVALID_CHANNEL, INVALID_RETENTION, INVALID_RESOLVER }
    public static final class Capability {
        public final Status status; public final String providerId,channelId,resolverId; public final long retentionMillis;
        private Capability(Status s,String p,String c,String r,long retention){status=s;providerId=p;channelId=c;resolverId=r;retentionMillis=retention;}
        public boolean isEnabled(){return status==Status.ENABLED;}
    }
    public static Capability resolve(String providerId,String channelId,String resolverId,long retentionMillis,boolean explicitlyEnabled){
        String p=clean(providerId),c=clean(channelId),r=clean(resolverId);
        if(p.isEmpty())return unavailable(Status.INVALID_PROVIDER,p,c,r);
        if(c.isEmpty())return unavailable(Status.INVALID_CHANNEL,p,c,r);
        if(!explicitlyEnabled)return unavailable(Status.UNKNOWN_OR_DISABLED,p,c,r);
        if(retentionMillis<=0L)return unavailable(Status.INVALID_RETENTION,p,c,r);
        if(r.isEmpty())return unavailable(Status.INVALID_RESOLVER,p,c,r);
        return new Capability(Status.ENABLED,p,c,r,retentionMillis);
    }
    private static Capability unavailable(Status s,String p,String c,String r){return new Capability(s,p,c,r,0L);}
    private static String clean(String s){return s==null?"":s.trim();}
}
