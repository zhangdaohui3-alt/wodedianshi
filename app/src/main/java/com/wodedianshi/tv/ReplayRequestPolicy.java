package com.wodedianshi.tv;
public final class ReplayRequestPolicy {
    private ReplayRequestPolicy() {}
    public enum Status { READY, INVALID_PROVIDER, INVALID_RESOLVER, INVALID_CHANNEL, INVALID_PROGRAMME, INVALID_TIME_RANGE, FUTURE_PROGRAMME, OUTSIDE_RETENTION, INVALID_RETENTION }
    public static final class Request {
        public final Status status;
        public final String providerId, resolverId, channelId, programmeId;
        public final long programmeStartMillis, programmeEndMillis, requestStartMillis, requestEndMillis, retentionCutoffMillis;
        private Request(Status s,String p,String r,String c,String g,long ps,long pe,long rs,long re,long cutoff) {
            status=s; providerId=p; resolverId=r; channelId=c; programmeId=g;
            programmeStartMillis=ps; programmeEndMillis=pe; requestStartMillis=rs; requestEndMillis=re; retentionCutoffMillis=cutoff;
        }
        public boolean isReady(){ return status==Status.READY; }
    }
    /** Backward-compatible path: provider ID is also the resolver key. */
    public static Request create(String providerId,String channelId,String programmeId,long programmeStartMillis,long programmeEndMillis,long nowMillis,long retentionMillis) {
        return create(providerId,providerId,channelId,programmeId,programmeStartMillis,programmeEndMillis,nowMillis,retentionMillis);
    }
    /** Creates a request with independent upstream provider and resolver identities. */
    public static Request create(String providerId,String resolverId,String channelId,String programmeId,long programmeStartMillis,long programmeEndMillis,long nowMillis,long retentionMillis) {
        String p=clean(providerId), r=clean(resolverId), c=clean(channelId), g=clean(programmeId);
        if(p.isEmpty()) return failed(Status.INVALID_PROVIDER,p,r,c,g);
        if(r.isEmpty()) return failed(Status.INVALID_RESOLVER,p,r,c,g);
        if(c.isEmpty()) return failed(Status.INVALID_CHANNEL,p,r,c,g);
        if(g.isEmpty()) return failed(Status.INVALID_PROGRAMME,p,r,c,g);
        if(programmeStartMillis<=0L || programmeEndMillis<=programmeStartMillis || nowMillis<=0L) return failed(Status.INVALID_TIME_RANGE,p,r,c,g);
        if(retentionMillis<=0L) return failed(Status.INVALID_RETENTION,p,r,c,g);
        if(programmeStartMillis>nowMillis) return failed(Status.FUTURE_PROGRAMME,p,r,c,g);
        long cutoff=nowMillis>=retentionMillis?nowMillis-retentionMillis:0L;
        if(programmeEndMillis<=cutoff) return failed(Status.OUTSIDE_RETENTION,p,r,c,g);
        long start=Math.max(programmeStartMillis,cutoff), end=Math.min(programmeEndMillis,nowMillis);
        if(end<=start) return failed(Status.INVALID_TIME_RANGE,p,r,c,g);
        return new Request(Status.READY,p,r,c,g,programmeStartMillis,programmeEndMillis,start,end,cutoff);
    }
    private static Request failed(Status s,String p,String r,String c,String g){return new Request(s,p,r,c,g,0L,0L,0L,0L,0L);}
    private static String clean(String s){return s==null?"":s.trim();}
}
