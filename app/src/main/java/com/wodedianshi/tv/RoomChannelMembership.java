package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Keeps every persisted Room channel row represented by a de-duplicated
 * in-memory channel. This is the ownership bridge for later lazy source
 * hydration; display identity must not erase source-row identity.
 */
final class RoomChannelMembership {
    private final LinkedHashSet<String> channelIds = new LinkedHashSet<>();

    void add(String channelId) {
        if (channelId != null && !channelId.isEmpty()) channelIds.add(channelId);
    }

    void addAll(Iterable<String> channelIds) {
        if (channelIds == null) return;
        for (String channelId : channelIds) add(channelId);
    }

    List<String> snapshot() {
        return new ArrayList<>(channelIds);
    }

    int size() {
        return channelIds.size();
    }
}
