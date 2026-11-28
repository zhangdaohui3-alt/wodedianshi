package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Adds a shared endpoint to a channel without losing its required or better sources. */
public final class SourceChannelMergePolicy {
    private SourceChannelMergePolicy() {}

    /**
     * The comparator must order better sources before worse sources.
     * Existing URLs are kept unless the channel is full and the candidate is better
     * than its current worst source. Endpoint aliases are deduplicated.
     */
    public static List<String> attachSharedEndpoint(List<String> current, String candidate,
            int limit, Comparator<String> bestFirst) {
        return attachSharedEndpoint(current, candidate, limit, bestFirst, "", "");
    }

    public static List<String> attachSharedEndpoint(List<String> current, String candidate,
            int limit, Comparator<String> bestFirst, String primaryUrl, String activeUrl) {
        return attachSharedEndpoint(current,candidate,limit,bestFirst,primaryUrl,activeUrl,null);
    }

    /** Null eligibility permits initial discovery ranking; an explicit set
     * restricts replacement to independently failed maintenance endpoints. */
    static List<String> attachSharedEndpoint(List<String> current,String candidate,
            int limit,Comparator<String> bestFirst,String primaryUrl,String activeUrl,
            java.util.Set<String> eligibleReplacement) {
        ArrayList<String> result = new ArrayList<>();
        if (limit <= 0) return result;
        java.util.LinkedHashMap<String, Integer> endpointIndexes = new java.util.LinkedHashMap<>();
        if (current != null) {
            for (String url : current) {
                if (!isHttpUrl(url)) continue;
                String key = SourceSelectionPolicy.endpointKey(url);
                Integer existingIndex = endpointIndexes.get(key);
                if (existingIndex == null) {
                    endpointIndexes.put(key, result.size());
                    result.add(url);
                } else if (url.equals(activeUrl)
                        || (url.equals(primaryUrl) && !result.get(existingIndex).equals(activeUrl))) {
                    // Active spelling wins regardless of input order; otherwise
                    // retain the exact primary spelling for this endpoint.
                    result.set(existingIndex, url);
                }
            }
        }
        if (!isHttpUrl(candidate)) return result;
        String candidateKey = SourceSelectionPolicy.endpointKey(candidate);
        if (endpointIndexes.containsKey(candidateKey)) return result;
        if (result.size() < limit) {
            result.add(candidate);
            return result;
        }
        if (bestFirst == null || result.isEmpty()
                || (eligibleReplacement!=null&&eligibleReplacement.isEmpty())) return result;
        String primaryKey=SourceSelectionPolicy.endpointKey(primaryUrl);
        String activeKey=SourceSelectionPolicy.endpointKey(activeUrl);
        int worstIndex = -1;
        // Insertion order matches the normalized list, preserving stable ties.
        for (java.util.Map.Entry<String,Integer> entry:endpointIndexes.entrySet()) {
            String key=entry.getKey();
            if(key.equals(primaryKey)||key.equals(activeKey)
                    ||(eligibleReplacement!=null&&!eligibleReplacement.contains(key)))continue;
            int i=entry.getValue();
            if (worstIndex < 0
                    || bestFirst.compare(result.get(i), result.get(worstIndex)) > 0) {
                worstIndex = i;
            }
        }
        // Never evict the stable primary or the user's last selected route.
        if (worstIndex >= 0 && bestFirst.compare(candidate, result.get(worstIndex)) < 0) {
            result.set(worstIndex, candidate);
        }
        return result;
    }

    private static boolean isHttpUrl(String value) {
        return value != null && (value.startsWith("http://") || value.startsWith("https://"));
    }
}
