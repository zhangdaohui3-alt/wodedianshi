package com.wodedianshi.tv;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Merges provider and playerContent request headers using HTTP's
 * case-insensitive field-name semantics. Values from the resolved play
 * response take precedence over source defaults without emitting duplicate
 * fields such as Referer and referer.
 */
public final class VodRequestHeaders {
    private VodRequestHeaders() { }

    public static Map<String, String> merge(Map<String, String> defaults,
                                             Map<String, String> resolved) {
        LinkedHashMap<String, String> merged = new LinkedHashMap<>();
        putAllCaseInsensitive(merged, defaults);
        putAllCaseInsensitive(merged, resolved);
        return Collections.unmodifiableMap(merged);
    }

    private static void putAllCaseInsensitive(LinkedHashMap<String, String> target,
                                               Map<String, String> source) {
        if (source == null || source.isEmpty()) return;
        for (Map.Entry<String, String> entry : source.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            String name = entry.getKey().trim();
            if (name.isEmpty()) continue;
            String previous = null;
            for (String existing : target.keySet()) {
                if (existing.equalsIgnoreCase(name)) {
                    previous = existing;
                    break;
                }
            }
            if (previous != null) target.remove(previous);
            target.put(name, entry.getValue());
        }
    }
}
