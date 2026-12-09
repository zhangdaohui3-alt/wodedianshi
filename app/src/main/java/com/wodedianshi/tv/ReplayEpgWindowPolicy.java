package com.wodedianshi.tv;

/** Shared raw XMLTV lookup bounds for replay sources with provider time correction. */
public final class ReplayEpgWindowPolicy {
    private static final long MAX_CORRECTION_BEFORE_MILLIS=14L*60L*60L*1000L;
    private static final long MAX_CORRECTION_AFTER_MILLIS=12L*60L*60L*1000L;

    private ReplayEpgWindowPolicy() {}

    public static long queryStart(long requestedStartMillis) {
        try { return Math.max(0L,Math.subtractExact(requestedStartMillis,MAX_CORRECTION_BEFORE_MILLIS)); }
        catch(ArithmeticException underflow) { return 0L; }
    }

    public static long queryEnd(long requestedEndMillis) {
        try { return Math.addExact(requestedEndMillis,MAX_CORRECTION_AFTER_MILLIS); }
        catch(ArithmeticException overflow) { return Long.MAX_VALUE; }
    }
}
