package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class SourceMaintenanceRetentionPolicyTest {
    private static final Comparator<String> BEST_FIRST =
        (a,b) -> Integer.compare(rank(b),rank(a));
    private static int rank(String s){
        return s.contains("new")?100:s.contains("weak")?1:50;
    }

    @Test public void repeatedFailuresNeedThreeIndependentProbesAndResetOnSuccess(){
        assertEquals(1,SourceMaintenanceRetentionPolicy.nextFailureStreak(0,false));
        assertEquals(2,SourceMaintenanceRetentionPolicy.nextFailureStreak(1,false));
        assertEquals(3,SourceMaintenanceRetentionPolicy.nextFailureStreak(2,false));
        assertEquals(3,SourceMaintenanceRetentionPolicy.nextFailureStreak(3,false));
        assertEquals(3,SourceMaintenanceRetentionPolicy.nextFailureStreak(
                Integer.MAX_VALUE,false));
        assertEquals(0,SourceMaintenanceRetentionPolicy.nextFailureStreak(2,true));
        assertEquals(1,SourceMaintenanceRetentionPolicy.nextFailureStreak(0,false));
    }

    @Test public void anUnverifiedReplacementUrlIsNeverAccepted(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        Set<String> eligible=Collections.singleton(SourceSelectionPolicy.endpointKey(old.get(1)));
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "new-invalid-source",2,BEST_FIRST,old.get(0),old.get(0),eligible));
    }

    @Test public void routineUpdateKeepsOldFallbackAfterOneBadProbe(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,BEST_FIRST,old.get(0),old.get(0),Collections.emptySet()));
    }

    @Test public void absentRetirementEvidenceNeedsNoQualityComparison(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        Comparator<String> unused=(a,b)->{throw new AssertionError("No eligible failed backup");};
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,unused,old.get(0),old.get(0),null));
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,unused,old.get(0),old.get(0),Collections.emptySet()));
        assertEquals(Arrays.asList(old.get(0),"https://new.test/live"),
            SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(
                Collections.singletonList(old.get(0)),"https://new.test/live",2,
                null,old.get(0),old.get(0),null));
    }

    @Test public void routineReplacementUsesOnlyEligibleEndpointsAndStableTieOrder(){
        String primary="https://primary.test/live",weak="https://weak.test/live";
        String first="https://eligible-first.test/live",second="https://eligible-second.test/live";
        String candidate="https://new.test/live";
        List<String> old=Arrays.asList(primary,weak,first,second);
        Set<String> eligible=new HashSet<>(Arrays.asList(
            SourceSelectionPolicy.endpointKey(first),SourceSelectionPolicy.endpointKey(second)));
        assertEquals(Arrays.asList(primary,weak,candidate,second),
            SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(
                old,candidate,4,BEST_FIRST,primary,primary,eligible));
        assertEquals(Arrays.asList(primary,weak,first,second),old);
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(
            old,candidate,4,(a,b)->0,primary,primary,eligible));
    }

    @Test public void successfulCandidateCanRetireBackupAfterThreeFailures(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        Set<String> eligible=Collections.singleton(SourceSelectionPolicy.endpointKey(old.get(1)));
        assertEquals(Arrays.asList(old.get(0),"https://new.test/live"),
            SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,BEST_FIRST,old.get(0),old.get(0),eligible));
    }

    @Test public void evenRepeatedFailuresNeverEvictCurrentOrPrimarySource(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        Set<String> eligible=Collections.singleton(SourceSelectionPolicy.endpointKey(old.get(1)));
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,BEST_FIRST,old.get(0),old.get(1),eligible));
    }

    @Test public void nonFullChannelMayGainVerifiedBackupWithoutLosingOld(){
        List<String> old=Collections.singletonList("https://primary.test/live");
        assertEquals(Arrays.asList(old.get(0),"https://new.test/live"),
            SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://new.test/live",2,BEST_FIRST,old.get(0),old.get(0),Collections.emptySet()));
    }
    @Test public void equivalentCandidateNeverTriggersRetirementScoring(){
        List<String> old=Arrays.asList("https://primary.test/live","https://weak.test/live");
        assertEquals(old,SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,
            "https://PRIMARY.test:443/live",2,
            (a,b)->{throw new AssertionError("Existing endpoint needs no retirement scoring");},
            old.get(0),old.get(0),Collections.singleton(SourceSelectionPolicy.endpointKey(old.get(1)))));
    }

    @Test public void appendAtCapacityPreservesSelectedAliasWithoutRetirement(){
        String active="https://PRIMARY.test:443/live";
        List<String> old=Arrays.asList("https://primary.test/live",active);
        assertEquals(Arrays.asList(active,"https://new.test/live"),
            SourceMaintenanceRetentionPolicy.retainDuringRoutineUpdate(old,"https://new.test/live",2,
                (a,b)->{throw new AssertionError("Appending needs no retirement scoring");},
                old.get(0),active,Collections.emptySet()));
    }

}
