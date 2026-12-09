package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayLineEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/** Reproduces Super iTV's preferred-ISP pool plus its bounded fallback pool. */
public final class SuperItvReplayLineSelectionPolicy {
    private static final int PREFERRED_LIMIT = 10;
    private static final int FALLBACK_LIMIT = 40;

    private SuperItvReplayLineSelectionPolicy() {}

    public static List<ReplayLineEntity> merge(List<ReplayLineEntity> preferred,
            List<ReplayLineEntity> fallback) {
        LinkedHashMap<String, ReplayLineEntity> selected = new LinkedHashMap<>();
        append(selected, preferred, PREFERRED_LIMIT);
        append(selected, fallback, FALLBACK_LIMIT);
        return Collections.unmodifiableList(new ArrayList<>(selected.values()));
    }

    private static void append(LinkedHashMap<String, ReplayLineEntity> selected,
            List<ReplayLineEntity> candidates, int limit) {
        if (candidates == null) return;
        int accepted = 0;
        for (ReplayLineEntity line : candidates) {
            if (line == null || empty(line.ename) || empty(line.src)) continue;
            String key = key(line);
            if (selected.containsKey(key)) continue;
            selected.put(key, line);
            if (++accepted >= limit) break;
        }
    }

    private static String key(ReplayLineEntity line) {
        return part(line.ename) + part(line.src) + part(line.isp) + line.bt + "|"
                + part(line.psize) + part(line.vfmt) + part(line.afmt)
                + part(line.timeshift) + line.score + "|" + part(line.work);
    }

    private static String part(String value) {
        String clean = value == null ? "" : value;
        return clean.length() + ":" + clean + "|";
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
