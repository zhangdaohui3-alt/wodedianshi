package com.wodedianshi.tv;

/** Distinguishes a real source timeout from cancellation caused by foreground work. */
public final class VodSourceFailurePolicy {
    private VodSourceFailurePolicy() {}

    public static boolean shouldRecordFailure(boolean workerStopped,
                                              boolean threadInterrupted,
                                              boolean playbackActive) {
        return !workerStopped && !threadInterrupted && !playbackActive;
    }
}
