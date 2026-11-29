package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceUpdateSchedulePolicyTest {
    @org.junit.Test public void healthyTailAdmitsOnlyOneShortenedFullProbeWithCommitMargin(){
        long end=90000L;
        assertEquals(90000L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,75000L,false,false,0,0,0,0));
        assertEquals(88000L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,true,8,6,16,10000));
        assertEquals(88000L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,82000L,false,true,4,4,4,1000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,82001L,false,true,4,4,4,1000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,true,true,8,6,16,10000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,false,8,8,16,10000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,true,8,5,16,10000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,true,3,3,3,1000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,true,8,8,384,1000));
        assertEquals(0L,SourceUpdateSchedulePolicy.qualityRecheckDeadline(end,76000L,false,true,8,8,16,4194304));
    }

    @Test public void expiredRecentCacheEntryDoesNotEvictReusableOlderResult() {
        java.util.LinkedHashMap<String,Long> cache=new java.util.LinkedHashMap<>(8,0.75f,true);
        cache.put("older-success",290000L);
        cache.put("expired-failure",10000L);
        cache.put("new-success",300000L);
        long expiry=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,2,
            310000L,320000L,at->SourceUpdateSchedulePolicy.initialProbeExpiry(true,false,at));
        assertEquals(java.util.Arrays.asList("older-success","new-success"),new java.util.ArrayList<>(cache.keySet()));
        cache.put("another-success",310000L);
        cache.get("older-success");
        expiry=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,2,
            expiry,320000L,at->SourceUpdateSchedulePolicy.initialProbeExpiry(true,false,at));
        assertEquals(java.util.Arrays.asList("another-success","older-success"),new java.util.ArrayList<>(cache.keySet()));
        SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,0,
            expiry,320000L,at->SourceUpdateSchedulePolicy.initialProbeExpiry(true,false,at));
        assertTrue(cache.isEmpty());
    }

    @org.junit.Test public void onlyTimelyCompletedPositiveObservationsSurviveCancellation() {
        org.junit.Assert.assertTrue(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,false,100,101,200));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(false,false,100,101,200));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,true,100,101,200));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,false,101,101,200));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,false,100,200,100));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,false,-1,101,200));
    }

    @Test public void failedDirectoryIsNotEofEvenIfParsedCountLooksComplete() {
        assertFalse(SourceUpdateSchedulePolicy.initialFeedInspected(false,false,19952,48,20000,48));
        assertFalse(SourceUpdateSchedulePolicy.initialFeedInspected(false,false,0,0,-1,48));
        assertFalse(SourceUpdateSchedulePolicy.initialFeedInspected(false,true,0,0,-1,48));
        assertTrue(SourceUpdateSchedulePolicy.shouldProcessInitialFeedBatch(true,false));
        assertFalse(SourceUpdateSchedulePolicy.shouldProcessInitialFeedBatch(false,false));
        assertTrue(SourceUpdateSchedulePolicy.shouldProcessInitialFeedBatch(false,true));
        assertTrue(SourceUpdateSchedulePolicy.shouldKeepInitialFeedPending(true,false));
        assertFalse(SourceUpdateSchedulePolicy.shouldKeepInitialFeedPending(true,true));
        assertFalse(SourceUpdateSchedulePolicy.shouldKeepInitialFeedPending(false,false));
        assertFalse(SourceUpdateSchedulePolicy.initialFeedInspected(true,false,19904,48,20000,48));
        assertTrue(SourceUpdateSchedulePolicy.initialFeedInspected(true,false,19952,48,20000,48));
        assertTrue(SourceUpdateSchedulePolicy.initialFeedInspected(true,true,19904,48,20000,48));
        assertTrue(SourceUpdateSchedulePolicy.initialFeedInspected(true,true,19904,0,-1,48));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,true,19952,48,20000));
    }

    @Test public void recoveryWarningRequiresSuccessfulNonemptyIndexedEof() {
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,0,4,20000));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,true,19996,4,20000));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(false,false,19996,4,20000));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,0,0,0));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,0,3,-1));
        assertFalse(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,20001,0,20000));
        assertTrue(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,19996,4,20000));
        assertTrue(SourceUpdateSchedulePolicy.recoveredDirectoryScanned(true,false,20000,0,20000));
    }

    @Test public void retriedPredecessorReusesExistingUnfinishedSuccessor() {
        java.util.UUID current=java.util.UUID.randomUUID(),next=java.util.UUID.randomUUID();
        assertFalse(SourceUpdateSchedulePolicy.isOtherUnfinishedWork(current,current,false));
        assertTrue(SourceUpdateSchedulePolicy.isOtherUnfinishedWork(current,next,false));
        assertFalse(SourceUpdateSchedulePolicy.isOtherUnfinishedWork(current,next,true));
        assertFalse(SourceUpdateSchedulePolicy.isOtherUnfinishedWork(current,null,false));
    }

    @Test public void manualCompletionRequiresBothDirectoryAndSavedPoolCoverage() {
        assertFalse(SourceUpdateSchedulePolicy.manualRoundComplete(false,25,26,100,100));
        // Last directory can introduce routes absent from the pre-merge pool.
        assertFalse(SourceUpdateSchedulePolicy.manualRoundComplete(false,26,26,100,100));
        assertFalse(SourceUpdateSchedulePolicy.manualRoundComplete(true,26,26,99,100));
        assertTrue(SourceUpdateSchedulePolicy.manualRoundComplete(true,26,26,100,100));
        assertTrue(SourceUpdateSchedulePolicy.manualRoundComplete(true,26,26,0,0));
        assertEquals(12,SourceUpdateSchedulePolicy.manualSavedWindow(100,0,false));
        assertEquals(48,SourceUpdateSchedulePolicy.manualSavedWindow(100,0,true));
        assertEquals(5,SourceUpdateSchedulePolicy.manualSavedWindow(100,95,true));
        assertEquals(0,SourceUpdateSchedulePolicy.manualSavedWindow(100,100,true));
        assertEquals(0,DiscoveryBatchPolicy.scannedForBatch("changed","old",90,100));
    }

    @Test public void manualRefreshChecksSavedRoutesEvenWhileBrowsing() {
        assertTrue(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(false,true,true));
        assertTrue(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(false,true,false));
        assertFalse(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(false,false,true));
        assertTrue(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(false,false,false));
        assertFalse(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(true,true,true));
        assertFalse(SourceUpdateSchedulePolicy.shouldBuildSavedProbePool(true,true,false));
    }

    @Test public void initialCacheReusesOnlyEquivalentEndpoints() {
        String base=SourceUpdateSchedulePolicy.initialProbeCacheKey("https://EXAMPLE.test:443/live?a=1");
        assertEquals(base,SourceUpdateSchedulePolicy.initialProbeCacheKey("https://example.test/live?a=1"));
        assertNotEquals(base,SourceUpdateSchedulePolicy.initialProbeCacheKey("https://example.test/live?a=2"));
        assertNotEquals(base,SourceUpdateSchedulePolicy.initialProbeCacheKey("https://example.test:8443/live?a=1"));
        assertNotEquals(base,SourceUpdateSchedulePolicy.initialProbeCacheKey("https://example.test/Live?a=1"));
    }

    @Test public void idleFailureDoesNotDelayDifferentUnfailedDirectory() {
        assertEquals(0L,SourceUpdateSchedulePolicy.initialContinuationDelaySeconds(false,false,true));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialContinuationDelaySeconds(false,false,false));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialContinuationDelaySeconds(true,false,true));
        assertEquals(0L,SourceUpdateSchedulePolicy.initialContinuationDelaySeconds(false,true,false));
        assertEquals(5L,SourceUpdateSchedulePolicy.initialContinuationDelaySeconds(true,true,true));
    }

    @Test public void committedInitialContinuationAvoidsEmptyProgressSpin() {
        assertEquals(30L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,true,false,false,0,true));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,true,false,false,0,false));
        assertEquals(0L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,true,false,false,5,true));
        assertEquals(0L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,true,false,true,0,false));
        assertEquals(0L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,false,true,true,0,false));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(false,false,false,true,0,false));
        assertEquals(5L,SourceUpdateSchedulePolicy.initialCommittedContinuationDelay(true,true,false,false,0,false));
    }

    @Test public void idleSliceDeadlineIsMonotonicAndDoesNotInterruptPacedViewing() {
        assertFalse(SourceUpdateSchedulePolicy.initialIdleSliceExpired(true,false,1000,240999));
        assertTrue(SourceUpdateSchedulePolicy.initialIdleSliceExpired(true,false,1000,241000));
        assertFalse(SourceUpdateSchedulePolicy.initialIdleSliceExpired(true,true,1000,301000));
        assertFalse(SourceUpdateSchedulePolicy.initialIdleSliceExpired(false,false,1000,301000));
        assertFalse(SourceUpdateSchedulePolicy.initialIdleSliceExpired(true,false,1000,999));
        assertFalse(SourceUpdateSchedulePolicy.initialIdleSliceExpired(true,false,-1,300000));
    }

    @Test public void missingInitialChainRecoveryOnlyForStaleActiveIdleBuild() {
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(179999,true,false,false,false,true,true,false));
        assertTrue(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,false,false,true,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,false,false,false,false,true,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,true,false,false,true,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,true,false,true,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,false,true,true,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,false,false,false,true,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,false,false,true,false,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRecoverMissingInitialChain(180000,true,false,false,false,true,true,true));
    }

    @Test public void inlineInitialWorkRequiresCommittedProgressAndIdleBudget() {
        assertTrue(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,false,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(0,1000,false,false,false,true,0));
        assertTrue(SourceUpdateSchedulePolicy.canContinueInitialInline(2,60000,false,false,false,true,0));
        assertTrue(SourceUpdateSchedulePolicy.canContinueInitialInline(3,119999,false,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(4,1000,false,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,120000,false,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(3,-1,false,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(3,119999,false,true,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(3,119999,false,false,true,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,true,false,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,false,true,false,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,false,false,true,true,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,false,false,false,false,0));
        assertFalse(SourceUpdateSchedulePolicy.canContinueInitialInline(1,1000,false,false,false,true,5));
    }

    @Test public void idleInputYieldUsesShortDelayWithoutRelaxingPlaybackGate() {
        assertEquals(5L,SourceUpdateSchedulePolicy.initialPressureDelaySeconds(false,true));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialPressureDelaySeconds(true,true));
        assertEquals(10L,SourceUpdateSchedulePolicy.initialPressureDelaySeconds(false,false));
        assertEquals(30L,SourceUpdateSchedulePolicy.initialPressureDelaySeconds(true,false));
    }

    @Test public void normalInitialViewingDeferralUsesFixedDelay() {
        assertEquals(30L,SourceUpdateSchedulePolicy.initialViewingDelaySeconds(false));
        assertEquals(60L,SourceUpdateSchedulePolicy.initialViewingDelaySeconds(true));
        assertTrue(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(true,false));
        assertFalse(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(false,false));
    }

    @Test public void firstDiscoveryProbeReuseIsShortLivedAndClockSafe() {
        assertTrue(SourceUpdateSchedulePolicy.canReuseInitialProbe(true, 1000, 301000));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(true, 1000, 301001));
        assertTrue(SourceUpdateSchedulePolicy.canReuseInitialProbe(false, 1000, 16000));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(false, 1000, 16001));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(true, 1000, 999));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(true, -1, 999));
    }

    @Test public void manualRefreshLargerPageAndContinuationDelay() {
        assertEquals(DiscoveryBatchPolicy.INITIAL_PAGE_SIZE,DiscoveryBatchPolicy.MANUAL_PAGE_SIZE);
        assertFalse(SourceUpdateSchedulePolicy.manualFeedFinished(0,48,49,48));
        assertTrue(SourceUpdateSchedulePolicy.manualFeedFinished(48,1,49,48));
        assertFalse(SourceUpdateSchedulePolicy.manualFeedFinished(0,48,-1,48));
        assertTrue(DiscoveryBatchPolicy.manualRevalidateDirectory(0,""));
        assertFalse(DiscoveryBatchPolicy.manualRevalidateDirectory(0,"partial-page"));
        assertFalse(DiscoveryBatchPolicy.manualRevalidateDirectory(48,""));
        assertEquals(0L,SourceUpdateSchedulePolicy.manualContinuationDelaySeconds(true,1,false));
        assertEquals(0L,SourceUpdateSchedulePolicy.manualContinuationDelaySeconds(true,0,true));
        assertEquals(10L,SourceUpdateSchedulePolicy.manualContinuationDelaySeconds(true,0,false));
        assertEquals(10L,SourceUpdateSchedulePolicy.manualContinuationDelaySeconds(false,5,true));
    }

    @org.junit.Test public void manualRefreshProcessesAllPagesBeforeAdvancing() {
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.manualFeedFinished(0,12,25,12));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.manualFeedFinished(12,12,25,12));
        org.junit.Assert.assertTrue(SourceUpdateSchedulePolicy.manualFeedFinished(24,1,25,12));
        org.junit.Assert.assertTrue(SourceUpdateSchedulePolicy.manualFeedFinished(0,12,12,12));
        org.junit.Assert.assertFalse(SourceUpdateSchedulePolicy.manualFeedFinished(0,12,-1,12));
        org.junit.Assert.assertTrue(SourceUpdateSchedulePolicy.manualFeedFinished(12,0,-1,12));
    }

    @Test public void routineRotationCoversEveryFeedWithoutWrappingMidSlice() {
        int start=0, visited=0;
        do {
            int end=SourceUpdateSchedulePolicy.routineSliceEnd(start,26);
            assertTrue(end>start && end-start<=3);
            visited+=end-start;
            assertEquals(start,SourceUpdateSchedulePolicy.routineNextFeed(start,26,false));
            start=SourceUpdateSchedulePolicy.routineNextFeed(start,26,true);
        } while(start!=0);
        assertEquals(26,visited);
        assertEquals(26,SourceUpdateSchedulePolicy.routineSliceEnd(24,26));
    }

    @Test public void defersAutomaticUpdatesWhileAppIsForegrounded() {
        assertTrue(SourceUpdateSchedulePolicy.shouldDeferForegroundAutoUpdate(true, false));
    }

    @Test public void allowsAutomaticUpdatesWhenAppIsInBackground() {
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundAutoUpdate(false, false));
    }

    @Test public void explicitManualUpdateIsNotDeferredByForegroundPolicy() {
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundAutoUpdate(true, true));
    }

    @Test public void firstInstallMayDiscoverWithEmptyOrSeededCatalogueInForeground() {
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, false, true, false));
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, false, true, true));
        assertTrue(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, false, false, false));
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                false, false, true, false));
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, true, true, false));
    }

    @Test public void schedulesDiscoveryForNewInstall() {
        assertTrue(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(true, 0L));
    }

    @Test public void doesNotScheduleWhenAutomaticUpdatesAreDisabled() {
        assertFalse(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(false, 0L));
        assertFalse(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(false, 1_700_000_000_000L));
    }

    @Test public void doesNotRepeatDiscoveryAfterAValidatedInitialDiscovery() {
        assertFalse(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(true, 1_700_000_000_000L));
    }

    @Test public void failedAttemptsRemainEligibleForAnotherInitialDiscovery() {
        // A failed attempt must not write source_update_last_success_at.
        assertTrue(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(true, 0L));
    }

    @Test public void negativeTimestampIsTreatedAsMissing() {
        assertTrue(SourceUpdateSchedulePolicy.shouldRunInitialDiscovery(true, -1L));
    }

    @Test public void emptyOrUnvalidatedDiscoveryDoesNotCountAsSuccessful() {
        assertFalse(SourceUpdateSchedulePolicy.hasValidatedDiscoverySources(0));
        assertFalse(SourceUpdateSchedulePolicy.hasValidatedDiscoverySources(-1));
    }

    @Test public void initialDiscoveryRequiresEveryCandidateAndEveryFeed() {
        assertFalse(SourceUpdateSchedulePolicy.isInitialDiscoveryComplete(144, 24, 0));
        assertFalse(SourceUpdateSchedulePolicy.isInitialDiscoveryComplete(144, 144, 1));
        assertFalse(SourceUpdateSchedulePolicy.isInitialDiscoveryComplete(0, 0, 0));
        assertTrue(SourceUpdateSchedulePolicy.isInitialDiscoveryComplete(144, 144, 0));
    }

    @Test public void routineMaintenanceOnlyFollowsCompleteFirstCatalogue() {
        assertFalse(SourceUpdateSchedulePolicy.shouldScheduleRoutineMaintenance(true, 0L));
        assertFalse(SourceUpdateSchedulePolicy.shouldScheduleRoutineMaintenance(false, 1234L));
        assertTrue(SourceUpdateSchedulePolicy.shouldScheduleRoutineMaintenance(true, 1234L));
        assertEquals(30L, SourceUpdateSchedulePolicy.ROUTINE_REFRESH_DAYS);
    }

    @Test public void monthlyDeadlineSurvivesBusyDailyChecks() {
        long start=1_700_000_000_000L;
        long day=24L*60L*60L*1000L;
        assertEquals(1L, SourceUpdateSchedulePolicy.ROUTINE_ELIGIBILITY_CHECK_DAYS);
        assertFalse(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(start,0,start+29*day));
        assertTrue(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(start,0,start+30*day));
        assertTrue(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(start,0,start+31*day));
        assertFalse(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(start,start+31*day,start+32*day));
        assertTrue(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(start,start+31*day,start+61*day));
        assertFalse(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(0,0,start));
    }

    @Test public void busyRoutineUpdateSkipsRatherThanRetryingEveryFewMinutes() {
        assertFalse(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(false, false));
        assertTrue(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(true, false));
        assertTrue(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(false, true));
        assertTrue(SourceUpdateSchedulePolicy.shouldRetryWhenBusy(true, true));
    }

    @Test public void manualFirstRebuildMayProceedWhenSavedChannelsAlreadyExist() {
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, true, true, true));
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, true, true, false));
        assertFalse(SourceUpdateSchedulePolicy.shouldDeferForegroundDiscovery(
                true, true, false, true));
    }

    @Test public void validatedDiscoverySourceCountsAsSuccessful() {
        assertTrue(SourceUpdateSchedulePolicy.hasValidatedDiscoverySources(1));
        assertTrue(SourceUpdateSchedulePolicy.hasValidatedDiscoverySources(24));
    }

    @Test public void provisionalEvidenceExpiresBeforeFullPreflight(){
        assertTrue(SourceUpdateSchedulePolicy.canReuseInitialProbe(true,true,1000L,61000L));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(true,true,1000L,61001L));
        assertTrue(SourceUpdateSchedulePolicy.canReuseInitialProbe(true,false,1000L,61001L));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(false,true,1000L,16001L));
    }

    @Test public void provisionalRechecksReserveOnlyOutsideNormalWindowAndKeepFifo(){
        java.util.ArrayList<String> saved=new java.util.ArrayList<>();
        for(int i=0;i<20;i++)saved.add("k"+i);
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>(
                java.util.Arrays.asList("k19","k5","k7","missing","k9","k10"));
        assertEquals(java.util.Arrays.asList(5,7),
                SourceUpdateSchedulePolicy.provisionalRecheckPositions(saved,15,8,pending));
        // With eight ordinary slots, at most two can be reserved.
    }

    @Test public void largePriorityScanStopsOnlyWhenOldestCandidatesAreFound(){
        int size=20000;
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>(
                java.util.Arrays.asList("k12","k13","k14","k19999"));
        java.util.concurrent.atomic.AtomicInteger reads=new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(java.util.Arrays.asList(12,13,14),
                SourceUpdateSchedulePolicy.provisionalRecheckPositions(size,i->{
                    reads.incrementAndGet();return "k"+i;
                },0,12,pending));
        assertEquals(3,reads.get());
        pending.clear();pending.add("missing");pending.add("k19999");pending.add("k13");pending.add("k14");
        reads.set(0);
        assertEquals(java.util.Arrays.asList(19999,13,14),
                SourceUpdateSchedulePolicy.provisionalRecheckPositions(size,i->{
                    reads.incrementAndGet();return "k"+i;
                },0,12,pending));
        assertEquals(size-12,reads.get());
    }

    @Test public void provisionalEvidenceIsBoundedAndRetriesMoveToTail(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        for(int i=0;i<2050;i++)SourceUpdateSchedulePolicy.rememberProvisional(pending,"k"+i);
        assertEquals(2048,pending.size());
        assertFalse(pending.contains("k0"));
        assertEquals("k2",pending.iterator().next());
        SourceUpdateSchedulePolicy.rememberProvisional(pending,"k2");
        assertEquals("k3",pending.iterator().next());
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckPositions(
                java.util.Arrays.asList("a","b"),0,2,pending).isEmpty());
    }

    @Test public void provisionalDailyEligibilityIsIndependentOfMonthlyMaintenance(){
        long now=1700000000000L,day=86400000L;
        assertFalse(SourceUpdateSchedulePolicy.provisionalRecheckDue(false,0L,now));
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,0L,now));
        long hour=60L*60L*1000L;
        assertFalse(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now+day-hour-1));
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now+day-hour));
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now+day-90000L));
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now+day));
        assertFalse(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now+60000L));
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckDue(true,now,now-1L));
        assertFalse(SourceUpdateSchedulePolicy.isRoutineMaintenanceDue(now,0L,now+day));
    }

    @Test public void qualityRevisionInvalidatesScoreCacheWithoutCatalogueChange(){
        assertFalse(SourceUpdateSchedulePolicy.needsIndexedQualityReload(42L,42L,"a","a"));
        assertTrue(SourceUpdateSchedulePolicy.needsIndexedQualityReload(42L,42L,"a","b"));
        assertTrue(SourceUpdateSchedulePolicy.needsIndexedQualityReload(42L,43L,"a","a"));
        assertTrue(SourceUpdateSchedulePolicy.needsIndexedQualityReload(-1L,42L,"",""));
        assertFalse(SourceUpdateSchedulePolicy.needsIndexedQualityReload(42L,42L,"",""));
    }

    @Test public void oneReuseRuleRespectsEvidenceGradeAgeAndViewingMode(){
        assertTrue(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,false,false,1000L,100000L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(true,true,false,false,1000L,100000L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,true,false,1000L,2000L,false));
        assertTrue(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,true,true,1000L,2000L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(false,false,false,false,1000L,16001L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,false,false,2000L,1000L,false));
    }

    @Test public void onlyRecentExplicitStableOutputDefersExtraQualityProbe(){
        long at=100000L,grace=SourceUpdateSchedulePolicy.STABLE_RECHECK_GRACE_MS;
        assertTrue(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck("stable",at,at,at+grace-1));
        assertFalse(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck("stable",at,at,at+grace));
        assertFalse(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck("stable",at,at,at-1));
        assertFalse(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck("stable",0L,0L,at));
        assertFalse(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck("stable",at,at+1,at+2));
        for(String event:java.util.Arrays.asList("","ready","firstFrame","attempt","failure","buffer","audioCodecError"))
            assertFalse(SourceUpdateSchedulePolicy.deferRecentlyStableRecheck(event,at,at,at));
    }

    @Test public void interruptedQualityPassHasOnlyOneShortRetry(){
        assertTrue(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(true,0,false,false));
        assertFalse(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(true,1,false,false));
        assertFalse(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(true,10,false,false));
        assertFalse(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(false,0,false,false));
        assertFalse(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(true,0,true,false));
        assertFalse(SourceUpdateSchedulePolicy.retryInterruptedQualityPass(true,0,false,true));
    }

    @Test public void onlyHealthyCheapIdleBatchesExtendTheRecheckQuota(){
        assertEquals(96,SourceUpdateSchedulePolicy.PROVISIONAL_FAST_LIMIT);
        assertTrue(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(48,36,30000L,192L,2097152L));
        assertFalse(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(47,47,1000L,47L,1000L));
        assertFalse(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(48,35,1000L,48L,1000L));
        assertFalse(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(48,48,30001L,48L,1000L));
        assertFalse(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(48,48,1000L,193L,1000L));
        assertFalse(SourceUpdateSchedulePolicy.permitsFastRecheckExtension(48,48,1000L,48L,2097153L));
        assertTrue(SourceUpdateSchedulePolicy.permitsExtendedRecheckProbe(383L,4194303L));
        assertFalse(SourceUpdateSchedulePolicy.permitsExtendedRecheckProbe(384L,0L));
        assertFalse(SourceUpdateSchedulePolicy.permitsExtendedRecheckProbe(0L,4194304L));
    }

    @Test public void recheckSharesOnlyFullPositiveEvidenceForEquivalentEndpoints(){
        assertTrue(SourceUpdateSchedulePolicy.reusableFullRecheck(true,false,false,false,100L,101L));
        assertFalse(SourceUpdateSchedulePolicy.reusableFullRecheck(false,false,false,false,100L,101L));
        assertFalse(SourceUpdateSchedulePolicy.reusableFullRecheck(true,true,false,false,100L,101L));
        assertFalse(SourceUpdateSchedulePolicy.reusableFullRecheck(true,false,true,false,100L,101L));
        assertFalse(SourceUpdateSchedulePolicy.reusableFullRecheck(true,false,false,true,100L,101L));
        assertFalse(SourceUpdateSchedulePolicy.reusableFullRecheck(true,false,false,false,101L,101L));
        String original="https://example.invalid/live?token=One";
        String alias="https://EXAMPLE.invalid:443/live?token=One";
        assertEquals(SourceSelectionPolicy.endpointKey(original),SourceSelectionPolicy.endpointKey(alias));
        assertNotEquals(StableKey.url(original),StableKey.url(alias));
        for(String different:java.util.Arrays.asList("https://example.invalid/live?token=one",
                "https://example.invalid/Live?token=One","https://example.invalid:444/live?token=One",
                "https://user@example.invalid/live?token=One"))
            assertNotEquals(SourceSelectionPolicy.endpointKey(original),SourceSelectionPolicy.endpointKey(different));
    }

    @Test public void cooledCandidatesCanBeReplacedWithoutIncreasingProbeBudget(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        java.util.HashMap<String,String> current=new java.util.HashMap<>();
        for(int i=0;i<100;i++){
            pending.add("k"+i);current.put("k"+i,"https://example.invalid/"+i);
        }
        java.util.List<String> ordered=SourceUpdateSchedulePolicy.provisionalRecheckOrder(
                pending,current,key->false,SourceUpdateSchedulePolicy.PROVISIONAL_RECHECK_CAP);
        assertEquals(100,ordered.size());
        int checked=0,skipped=0;
        String last="";
        for(String url:ordered){
            if(checked>=SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT)break;
            if(skipped<20){skipped++;continue;}
            checked++;last=url;
        }
        assertEquals(48,checked);
        assertEquals("https://example.invalid/67",last);
        assertEquals(100,pending.size());
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckOrder(
                pending,current,key->false,0).isEmpty());
    }

    @Test public void freshStableDeferralDoesNotConsumeProbeSlotsOrDeletePendingKeys(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        java.util.HashMap<String,String> current=new java.util.HashMap<>();
        for(int i=0;i<100;i++){
            pending.add("k"+i);current.put("k"+i,"https://example.invalid/"+i);
        }
        java.util.List<String> original=new java.util.ArrayList<>(pending);
        java.util.List<String> selected=SourceUpdateSchedulePolicy.provisionalRecheckOrder(
                pending,current,key->Integer.parseInt(key.substring(1))<50,SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT);
        assertEquals(48,selected.size());
        assertEquals("https://example.invalid/50",selected.get(0));
        assertEquals("https://example.invalid/97",selected.get(47));
        assertEquals(original,new java.util.ArrayList<>(pending));
        assertEquals("https://example.invalid/0",
                SourceUpdateSchedulePolicy.provisionalRecheckOrder(pending,current,key->false,SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT).get(0));
    }

    @Test public void qualityRecheckSpreadsOriginsWithoutLosingOldestOrReorderingStoredQueue(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        java.util.HashMap<String,String> current=new java.util.HashMap<>();
        for(int i=0;i<60;i++){
            pending.add("slow"+i);current.put("slow"+i,"https://slow.invalid/"+i);
        }
        pending.add("missing");
        pending.add("fast0");current.put("fast0","https://fast.invalid/0");
        pending.add("fast1");current.put("fast1","https://fast.invalid/1");
        pending.add("other");current.put("other","https://other.invalid/0");
        java.util.List<String> original=new java.util.ArrayList<>(pending);
        java.util.List<String> selected=SourceUpdateSchedulePolicy.provisionalRecheckOrder(pending,current,key->false,SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT);
        assertEquals(48,selected.size());
        assertEquals(java.util.Arrays.asList("https://slow.invalid/0","https://fast.invalid/0",
                "https://other.invalid/0","https://slow.invalid/1","https://fast.invalid/1"),
                selected.subList(0,5));
        assertEquals(48,new java.util.HashSet<>(selected).size());
        assertEquals(original,new java.util.ArrayList<>(pending));
        // An attempted inconclusive oldest key rotates normally; an unattempted
        // cooled sibling remains eligible for the next bounded slice.
        SourceUpdateSchedulePolicy.rememberProvisional(pending,"slow0");
        assertEquals("https://slow.invalid/1",
                SourceUpdateSchedulePolicy.provisionalRecheckOrder(pending,current,key->false,SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT).get(0));
    }

    @Test public void recentPlaybackProblemsOnlyPromoteBoundedTurns(){
        long at=100000L,grace=SourceUpdateSchedulePolicy.STABLE_RECHECK_GRACE_MS;
        assertTrue(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck("failure",at,at+grace-1));
        assertTrue(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck("buffer",at,at));
        assertFalse(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck("failure",at,at+grace));
        assertFalse(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck("failure",at,at-1));
        assertFalse(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck("buffer",0L,at));
        for(String event:java.util.Arrays.asList("stable","ready","attempt","audioCodecError","videoCodecError","audioSinkError"))
            assertFalse(SourceUpdateSchedulePolicy.recentPlaybackProblemForRecheck(event,at,at));
        java.util.ArrayList<Integer> order=new java.util.ArrayList<>();
        for(int i=0;i<24;i++)order.add(i);
        SourceUpdateSchedulePolicy.promotePlaybackRechecks(order,i->i>=20,String::valueOf);
        assertEquals(java.util.Arrays.asList(0,1,2,20,3,4,5,21,6,7,8,22),order.subList(0,12));
        assertEquals(24,new java.util.HashSet<>(order).size());
        java.util.ArrayList<Integer> ordinary=new java.util.ArrayList<>(order);
        ordinary.removeAll(java.util.Arrays.asList(20,21,22));
        java.util.ArrayList<Integer> expected=new java.util.ArrayList<>();
        for(int i=0;i<24;i++)if(i<20||i==23)expected.add(i);
        assertEquals(expected,ordinary);
        java.util.ArrayList<Integer> noUrgent=new java.util.ArrayList<>(expected);
        SourceUpdateSchedulePolicy.promotePlaybackRechecks(noUrgent,i->false,String::valueOf);
        assertEquals(expected,noUrgent);
    }

    @Test public void priorityRechecksUseDifferentOriginsWithoutRemovingSiblings(){
        java.util.ArrayList<String> order=new java.util.ArrayList<>();
        for(int i=0;i<20;i++)order.add("https://normal.invalid/"+i);
        order.add("https://a.invalid/20");
        order.add("https://a.invalid:443/21");
        order.add("https://A.invalid/22");
        order.add("https://b.invalid/23");
        java.util.ArrayList<String> original=new java.util.ArrayList<>(order);
        SourceUpdateSchedulePolicy.promotePlaybackRechecks(order,
                url->!url.contains("normal.invalid"),InitialOriginCooldownPolicy::origin);
        assertEquals(original.subList(0,3),order.subList(0,3));
        assertEquals(original.get(20),order.get(3));
        assertEquals(original.get(23),order.get(7));
        assertEquals(original.get(9),order.get(11));
        assertEquals(original.size(),order.size());
        assertEquals(new java.util.HashSet<>(original),new java.util.HashSet<>(order));
        for(String promoted:java.util.Arrays.asList(original.get(20),original.get(23))){
            original.remove(promoted);order.remove(promoted);
        }
        assertEquals(original,order);
    }

    @Test public void qualityRecheckUsesRemainingIdleBudgetWithoutExceedingPageLimit(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        java.util.HashMap<String,String> current=new java.util.HashMap<>();
        pending.add("removed");
        for(int i=0;i<100;i++){
            pending.add("k"+i);current.put("k"+i,"https://example.invalid/"+i);
        }
        java.util.List<String> selected=SourceUpdateSchedulePolicy.provisionalRecheckOrder(pending,current,key->false,SourceUpdateSchedulePolicy.PROVISIONAL_DAILY_LIMIT);
        assertEquals(48,selected.size());
        assertEquals("https://example.invalid/0",selected.get(0));
        assertEquals("https://example.invalid/47",selected.get(47));
        int fast=0,slow=0;
        long now=1000L,end=91000L;
        for(String url:selected){
            if(SourceProbeTimePolicy.initialAddressDeadline(end,now)==0L)break;
            fast++;now+=1000L;
        }
        now=1000L;
        for(String url:selected){
            if(SourceProbeTimePolicy.initialAddressDeadline(end,now)==0L)break;
            slow++;now+=15000L;
        }
        assertEquals(48,fast);assertEquals(6,slow);
        assertEquals(101,pending.size());
    }

    @Test public void freshCacheDoesNotScanAllEntriesForEachOfTwentyThousandInsertions(){
        java.util.LinkedHashMap<Integer,Long> cache=new java.util.LinkedHashMap<>(16,0.75f,true);
        java.util.concurrent.atomic.AtomicInteger scans=new java.util.concurrent.atomic.AtomicInteger();
        long earliest=Long.MAX_VALUE;
        for(int i=0;i<20000;i++){
            long expires=300000L+i;
            cache.put(i,expires);earliest=Math.min(earliest,expires);
            earliest=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(
                cache,1024,earliest,i,v->{scans.incrementAndGet();return v;});
        }
        assertEquals(0,scans.get());
        assertEquals(1024,cache.size());
        assertEquals(Integer.valueOf(18976),cache.keySet().iterator().next());
        assertTrue(SourceUpdateSchedulePolicy.canReuseInitialProbe(true,false,0L,300000L));
        assertFalse(SourceUpdateSchedulePolicy.canReuseInitialProbe(true,false,0L,300001L));
    }

    @Test public void expirySweepProtectsFreshLruBeforeEvicting(){
        java.util.LinkedHashMap<String,Long> cache=new java.util.LinkedHashMap<>(8,0.75f,true);
        cache.put("fresh-oldest",300000L);
        cache.put("expired",15000L);
        cache.put("fresh-newest",310000L);
        long hint=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,2,15000L,15001L,v->v);
        assertEquals(java.util.Arrays.asList("fresh-oldest","fresh-newest"),new java.util.ArrayList<>(cache.keySet()));
        assertEquals(300000L,hint);
        cache.put("new",320000L);
        hint=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,2,hint,15002L,v->v);
        assertEquals(java.util.Arrays.asList("fresh-newest","new"),new java.util.ArrayList<>(cache.keySet()));
        assertEquals(300000L,hint); // conservative lower bound after eviction
        cache.put("next",330000L);
        hint=SourceUpdateSchedulePolicy.trimInitialProbeCacheByExpiry(cache,2,hint,310001L,v->v);
        assertEquals(java.util.Arrays.asList("new","next"),new java.util.ArrayList<>(cache.keySet()));
        assertEquals(320000L,hint);
    }

    @Test public void manualEvidenceReuseRequiresSameResumableSessionAndFreshResult(){
        assertTrue(SourceUpdateSchedulePolicy.manualProbeCacheMatches(true,"manual-a","manual-a"));
        assertFalse(SourceUpdateSchedulePolicy.manualProbeCacheMatches(false,"manual-a","manual-a"));
        assertFalse(SourceUpdateSchedulePolicy.manualProbeCacheMatches(true,"manual-b","manual-a"));
        assertFalse(SourceUpdateSchedulePolicy.manualProbeCacheMatches(true,"",""));
        assertFalse(SourceUpdateSchedulePolicy.manualProbeCacheMatches(true,null,null));
        assertTrue(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,false,false,1000L,301000L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,false,false,1000L,301001L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,true,false,1000L,2000L,false));
        assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(false,false,2000L,3000L,4000L));
        assertFalse(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,true,2000L,3000L,4000L));
        assertTrue(SourceUpdateSchedulePolicy.mayRetainCompletedInitialSuccess(true,false,2000L,3000L,4000L));
    }

    @Test public void provisionalAdmissionReservesEveryPositionWithoutDroppingExistingPending(){
        assertTrue(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2000,48));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2001,48));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2048,1));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(0,0));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(-1,48));
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>();
        for(int i=0;i<2000;i++)SourceUpdateSchedulePolicy.rememberProvisional(pending,"old"+i);
        for(int i=0;i<48;i++)SourceUpdateSchedulePolicy.rememberProvisional(pending,"new"+i);
        assertEquals(2048,pending.size());
        assertTrue(pending.contains("old0"));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(pending.size(),1));
        pending.remove("old0");
        assertTrue(SourceUpdateSchedulePolicy.permitsProvisionalScreen(pending.size(),1));
    }

    @Test public void exhaustedProvisionalBudgetDoesNotInspectMoreCandidates(){
        java.util.List<String> positions=java.util.Arrays.asList("a","b","c","d");
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2048,positions,row->{
            fail("Full queue must not inspect positions");return true;
        }));
        java.util.concurrent.atomic.AtomicInteger inspected=new java.util.concurrent.atomic.AtomicInteger();
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2047,positions,row->{
            inspected.incrementAndGet();return true;
        }));
        assertEquals(2,inspected.get());
        assertTrue(SourceUpdateSchedulePolicy.provisionalRecheckOrder(
                java.util.Collections.singleton("a"),
                java.util.Collections.singletonMap("a","https://example.invalid/a"),
                row->{fail("Zero quota must not inspect pending evidence");return false;},0).isEmpty());
    }

    @Test public void provisionalAdmissionExcludesOnlyGuaranteedSkippedPositions(){
        java.util.List<String> positions=java.util.Arrays.asList("skip","reuse","alias","alias","new");
        java.util.function.Predicate<String> eligible=row->!row.equals("skip")&&!row.equals("reuse");
        assertTrue(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2045,positions,eligible));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2046,positions,eligible));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2048,positions,eligible));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(0,positions,row->false));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(-1,positions,eligible));
        assertFalse(SourceUpdateSchedulePolicy.permitsProvisionalScreen(2045,positions,row->true));
    }

    @Test public void completePublicationPrunesOnlyUnretainedPendingKeysAndPreservesOrder(){
        java.util.LinkedHashSet<String> pending=new java.util.LinkedHashSet<>(
                java.util.Arrays.asList("old-fallback","removed","shared","new-source","removed-again"));
        java.util.HashSet<String> retained=new java.util.HashSet<>(
                java.util.Arrays.asList("new-source","shared","old-fallback","other"));
        assertEquals(0,SourceUpdateSchedulePolicy.pruneUnretainedProvisional(pending,retained,false));
        assertEquals(5,pending.size());
        assertEquals(2,SourceUpdateSchedulePolicy.pruneUnretainedProvisional(pending,retained,true));
        assertEquals(java.util.Arrays.asList("old-fallback","shared","new-source"),new java.util.ArrayList<>(pending));
        assertEquals(0,SourceUpdateSchedulePolicy.pruneUnretainedProvisional(pending,retained,true));
        assertTrue(SourceUpdateSchedulePolicy.permitsProvisionalScreen(pending.size(),48));
    }



    @Test public void negativeDiscoveryEvidenceNeverSubstitutesForSavedHealthFailure(){
        assertTrue(SourceUpdateSchedulePolicy.reusableInitialObservation(false,false,false,false,1000L,16000L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(false,false,false,false,1000L,16001L,false));
        assertFalse(SourceUpdateSchedulePolicy.reusableInitialObservation(false,false,false,false,1000L,1001L,true));
        assertTrue(SourceUpdateSchedulePolicy.reusableInitialObservation(true,false,false,false,1000L,1001L,true));
    }

}
