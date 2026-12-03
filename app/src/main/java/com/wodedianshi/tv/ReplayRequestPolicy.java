package com.wodedianshi.tv;
public final class ReplayRequestPolicy {
    private ReplayRequestPolicy() {}
    public enum Status { READY, INVALID_RESOLVER, INVALID_CHANNEL, INVALID_PROGRAMME, INVALID_TIME_RANGE, FUTURE_PROGRAMME, OUTSIDE_RETENTION, INVALID_RETENTION }
    public static final class Request {
        public final Status status; public final String resolverId, channelId, programmeId;
        public final long programmeStartMillis, programmeEndMillis, requestStartMillis, requestEndMillis, retentionCutoffMillis, nowMillis;
        private Request(Status s,String p,String c,String g,long ps,long pe,long rs,long re,long cutoff,long now) {
            status=s; resolverId=p; channelId=c; programmeId=g; programmeStartMillis=ps; programmeEndMillis=pe; requestStartMillis=rs; requestEndMillis=re; retentionCutoffMillis=cutoff; nowMillis=now;
        }
        public boolean isReady(){ return status==Status.READY; }
    }
    public static Request create(String resolverId,String channelId,String programmeId,long programmeStartMillis,long programmeEndMillis,long nowMillis,long retentionMillis) {
        String p=clean(resolverId), c=clean(channelId), g=clean(programmeId);
        if(p.isEmpty()) return failed(Status.INVALID_RESOLVER,p,c,g);
        if(c.isEmpty()) return failed(Status.INVALID_CHANNEL,p,c,g);
        if(g.isEmpty()) return failed(Status.INVALID_PROGRAMME,p,c,g);
        if(programmeStartMillis<=0L || programmeEndMillis<=programmeStartMillis || nowMillis<=0L) return failed(Status.INVALID_TIME_RANGE,p,c,g);
        if(retentionMillis<=0L) return failed(Status.INVALID_RETENTION,p,c,g);
        if(programmeStartMillis>nowMillis) return failed(Status.FUTURE_PROGRAMME,p,c,g);
        long cutoff=nowMillis>=retentionMillis?nowMillis-retentionMillis:0L;
        if(programmeEndMillis<=cutoff) return failed(Status.OUTSIDE_RETENTION,p,c,g);
        long start=Math.max(programmeStartMillis,cutoff), end=Math.min(programmeEndMillis,nowMillis);
        if(end<=start) return failed(Status.INVALID_TIME_RANGE,p,c,g);
        return new Request(Status.READY,p,c,g,programmeStartMillis,programmeEndMillis,start,end,cutoff,nowMillis);
    }
    private static Request failed(Status s,String p,String c,String g){return new Request(s,p,c,g,0L,0L,0L,0L,0L,0L);}
    private static String clean(String s){return s==null?"":s.trim();}
}
