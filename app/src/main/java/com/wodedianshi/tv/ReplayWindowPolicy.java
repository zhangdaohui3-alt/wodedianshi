package com.wodedianshi.tv;

/** Resolves the portion of a programme still inside the channel's replay retention window. */
public final class ReplayWindowPolicy {
    private ReplayWindowPolicy() {}
    public enum Status { AVAILABLE, CHANNEL_REPLAY_DISABLED, INVALID_TIME_WINDOW, INVALID_RETENTION, PROGRAMME_NOT_STARTED, OUTSIDE_RETENTION }
    public static final class Window {
        public final Status status; public final long startMillis,endMillis;
        private Window(Status s,long start,long end){status=s;startMillis=start;endMillis=end;}
        public boolean isAvailable(){return status==Status.AVAILABLE&&endMillis>startMillis;}
    }
    public static Window resolve(long now,long start,long end,long retention,boolean enabled){
        if(!enabled)return unavailable(Status.CHANNEL_REPLAY_DISABLED);
        if(now<0||start<0||end<=start)return unavailable(Status.INVALID_TIME_WINDOW);
        if(retention<=0)return unavailable(Status.INVALID_RETENTION);
        if(start>=now)return unavailable(Status.PROGRAMME_NOT_STARTED);
        long cutoff=now>=retention?now-retention:0L;
        long replayStart=Math.max(start,cutoff),replayEnd=Math.min(end,now);
        return replayEnd<=replayStart?unavailable(Status.OUTSIDE_RETENTION):new Window(Status.AVAILABLE,replayStart,replayEnd);
    }
    private static Window unavailable(Status s){return new Window(s,0L,0L);}
}
