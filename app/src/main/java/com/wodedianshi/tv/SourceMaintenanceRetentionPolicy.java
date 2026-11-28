package com.wodedianshi.tv;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * The routine catalogue updater must never silently evict a saved source due
 * merely to one bad preflight. A verified new route replaces a full channel's
 * existing backup only after repeated independent probe failures.
 */
public final class SourceMaintenanceRetentionPolicy {
    private SourceMaintenanceRetentionPolicy() {}
    public static final int FAILURES_BEFORE_RETIREMENT = 3;

    /** Count independent failed saved-route probes; a success resets the streak. */
    public static int nextFailureStreak(int previous, boolean probeSucceeded) {
        if (probeSucceeded) return 0;
        if (previous >= FAILURES_BEFORE_RETIREMENT) return FAILURES_BEFORE_RETIREMENT;
        return Math.max(0, previous) + 1;
    }

    public static List<String> retainDuringRoutineUpdate(List<String> existing,
            String verifiedCandidate, int maxSources, Comparator<String> bestFirst,
            String primary, String active, Set<String> repeatedlyFailed) {
        return SourceChannelMergePolicy.attachSharedEndpoint(existing,verifiedCandidate,
                maxSources,bestFirst,primary,active,
                repeatedlyFailed==null?java.util.Collections.emptySet():repeatedlyFailed);
    }
    /** Shared selection of the worst eligible backup; callers own the commit
     * and can preserve additional protected endpoints by excluding them. */
    public static int retirementIndex(List<String> old, Comparator<String> bestFirst,
            String primary,String active,Set<String> permittedToEvict){
        if(permittedToEvict.isEmpty())return -1;
        String primaryKey=SourceSelectionPolicy.endpointKey(primary);
        String activeKey=SourceSelectionPolicy.endpointKey(active);
        int retireIndex=-1;
        for (int i=0;i<old.size();i++) {
            String url=old.get(i), key=SourceSelectionPolicy.endpointKey(url);
            if (!permittedToEvict.contains(key)
                    || key.equals(primaryKey) || key.equals(activeKey)) continue;
            if (retireIndex<0 || bestFirst!=null
                    && bestFirst.compare(url,old.get(retireIndex))>0) retireIndex=i;
        }
        return retireIndex;
    }

}
