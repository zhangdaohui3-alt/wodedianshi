package com.wodedianshi.tv;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-process priority signal for an explicit refresh of the channel currently
 * visible to the user. It asks background discovery to yield at its existing
 * cancellation checkpoints; it never grants a second source-work owner.
 */
final class SourceWorkPriorityPolicy {
    private static final AtomicBoolean SINGLE_CHANNEL_REFRESH = new AtomicBoolean();

    private SourceWorkPriorityPolicy() {}

    static void requestSingleChannelRefresh() {
        SINGLE_CHANNEL_REFRESH.set(true);
    }

    static void clearSingleChannelRefresh() {
        SINGLE_CHANNEL_REFRESH.set(false);
    }

    static boolean shouldYieldBackgroundWork() {
        return SINGLE_CHANNEL_REFRESH.get();
    }
}
