package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackRecoveryPolicyTest {
    private final PlaybackRecoveryPolicy policy = new PlaybackRecoveryPolicy();

    private PlaybackRecoveryPolicy.Input input(
            long active, long event, boolean playing, boolean network,
            boolean releaseConfirmed, boolean alternateEngine, boolean alternateSource,
            PlaybackRecoveryPolicy.Failure failure, int same, int engine) {
        return input(active,event,playing,network,releaseConfirmed,alternateEngine,alternateSource,false,failure,same,engine);
    }

    private PlaybackRecoveryPolicy.Input input(
            long active, long event, boolean playing, boolean network,
            boolean releaseConfirmed, boolean alternateEngine, boolean alternateSource,
            boolean alternateChannel, PlaybackRecoveryPolicy.Failure failure, int same, int engine) {
        return new PlaybackRecoveryPolicy.Input(active, event, playing, network,
                releaseConfirmed, alternateEngine, alternateSource, alternateChannel, failure, same, engine, true);
    }

    @Test public void staleCallbackCannotAffectNewSession() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(12, 11, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, d.action);
    }

    @Test public void unconfirmedReleaseBlocksEngineSwitch() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                false, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_DECODER_RELEASE, d.action);
    }

    @Test public void unavailableNetworkWaitsInsteadOfRetryStorm() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, false,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, d.action);
    }

    @Test public void decoderFailureUsesIndependentEngineOnce() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_ENGINE, d.action);
    }

    @Test public void sourceFailureSelectsAvailableBackupCandidate() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.SOURCE, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, d.action);
    }

    @Test public void networkRetriesHaveCappedExponentialBackoffWhenNoBackupExists() {
        PlaybackRecoveryPolicy.Decision first = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0));
        PlaybackRecoveryPolicy.Decision fourth = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.NETWORK, 3, 0));
        assertEquals(1_000L, first.delayMs);
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, fourth.action);
    }

    @Test public void networkFailureUsesNextChannelAfterSameUrlRetryBudgetIsExhausted() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3,3,true,true,
                true,true,false,true,PlaybackRecoveryPolicy.Failure.NETWORK,3,0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL,d.action);
    }

    @Test public void exhaustedNetworkRetryBudgetFallsToNextChannel() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3,3,true,true,
                true,true,false,true,PlaybackRecoveryPolicy.Failure.NETWORK,3,0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL,d.action);
    }

    @Test public void sourceFailureUsesNextChannelWhenNoBackupExists() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3,3,true,true,
                true,true,false,true,PlaybackRecoveryPolicy.Failure.SOURCE,0,0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL,d.action);
    }

    @Test public void transientNetworkFailureRetriesSameUrlBeforeAvailableBackup() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.RETRY_SAME_SOURCE, d.action);
        assertEquals(1_000L, d.delayMs);
    }

    @Test public void exhaustedSameUrlRetriesAdvanceToAvailableBackup() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 3, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, d.action);
    }

    @Test public void engineFallbackExhaustionSelectsBackupWithinBudget() {
        PlaybackRecoveryPolicy.Decision refresh = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.ENGINE, 0, 1));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, refresh.action);

        PlaybackRecoveryPolicy.Decision stop = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.ENGINE, 0, 1));
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, stop.action);
    }

    @Test public void networkRetryBackoffIsExponentialAndBounded() {
        PlaybackRecoveryPolicy.Decision second = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.NETWORK, 1, 0));
        PlaybackRecoveryPolicy.Decision third = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.NETWORK, 2, 0));
        assertEquals(2_000L, second.delayMs);
        assertEquals(4_000L, third.delayMs);
    }

    @Test public void inactivePlaybackDoesNotScheduleRecovery() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, false, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.UNKNOWN, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, d.action);
    }

    @Test public void staleEventIsIgnoredEvenWhenPlaybackIsInactive() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(8, 7, false, false,
                false, false, false, PlaybackRecoveryPolicy.Failure.NETWORK, 3, 1));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, d.action);
    }

    @Test public void negativeAttemptCountIsRejected() {
        try {
            input(1, 1, true, true, true, true, true,
                    PlaybackRecoveryPolicy.Failure.UNKNOWN, -1, 0);
            fail("negative retry count must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected: invalid recovery state must not silently widen retry budgets.
        }
    }

    @Test public void nullSnapshotIsRejected() {
        try {
            policy.decide(null);
            fail("null snapshot must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected: recovery decisions require an explicit state snapshot.
        }
    }
    @Test public void classifiesLegacyLiveOwnerFailoversForCentralDecision() {
        assertEquals(PlaybackRecoveryPolicy.Failure.ENGINE,
                PlaybackRecoveryPolicy.classifyFailure("LIVE_PLAYER_START_FAILED", 0));
        assertEquals(PlaybackRecoveryPolicy.Failure.SOURCE,
                PlaybackRecoveryPolicy.classifyFailure("LIVE_SOURCE_EMPTY", 0));
        assertEquals(PlaybackRecoveryPolicy.Failure.UNKNOWN,
                PlaybackRecoveryPolicy.classifyFailure("LEGACY_OWNER_FAILOVER", 0));
    }

    @Test public void classifiesEndpointMissingAsSourceFailure() {
        assertEquals(PlaybackRecoveryPolicy.Failure.SOURCE,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_IO_FILE_NOT_FOUND", 404));
    }

    @Test public void classifiesHttpRequestTimeoutAsNetworkFailure() {
        assertEquals(PlaybackRecoveryPolicy.Failure.NETWORK,
                PlaybackRecoveryPolicy.classifyFailure("", 408));
    }

    @Test public void classifiesConnectionTimeoutAsNetworkFailure() {
        assertEquals(PlaybackRecoveryPolicy.Failure.NETWORK,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", 0));
    }

    @Test public void classifiesDecoderInitializationAsDecoderFailure() {
        assertEquals(PlaybackRecoveryPolicy.Failure.DECODER,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_DECODER_INIT_FAILED", 0));
    }

    @Test public void leavesAmbiguousErrorsUnknown() {
        assertEquals(PlaybackRecoveryPolicy.Failure.UNKNOWN,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_UNSPECIFIED", 0));
    }

    @Test public void sourceFailureSelectsAnotherSourceInsteadOfRefreshingCatalogue() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.SOURCE, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, d.action);
    }
    @Test public void exhaustedNetworkRetriesStopWhenNoBackupExists() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, false, PlaybackRecoveryPolicy.Failure.NETWORK, 3, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, d.action);
    }

    @Test public void unknownFailurePrefersIndependentEngineBeforeBackupSource() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3,3,true,true,
                true,true,true,PlaybackRecoveryPolicy.Failure.UNKNOWN,0,0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_ENGINE,d.action);
    }

    @Test public void unknownFailureUsesBackupAfterSameSourceAndEngineBudgetsAreExhausted() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, false, true, PlaybackRecoveryPolicy.Failure.UNKNOWN, 1, 1));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, d.action);
    }
    @Test public void negativeSessionGenerationIsRejected() {
        try {
            input(-1, 0, true, true, true, true, true,
                    PlaybackRecoveryPolicy.Failure.UNKNOWN, 0, 0);
            fail("negative generation must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected: a session token cannot be negative.
        }
    }

    @Test public void nullFailureIsRejected() {
        try {
            input(1, 1, true, true, true, true, true, null, 0, 0);
            fail("null failure must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected: recovery classification must be explicit.
        }
    }
    @Test public void malformedManifestUsesIndependentEngineCompatibilityPath() {
        assertEquals(PlaybackRecoveryPolicy.Failure.ENGINE,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_PARSING_MANIFEST_MALFORMED", 0));
        assertEquals(PlaybackRecoveryPolicy.Failure.ENGINE,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_PARSING_CONTAINER_MALFORMED", 0));
    }

    @Test public void malformedManifestPrefersIndependentEngineBeforeBackupSource() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.ENGINE, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_ENGINE, d.action);
    }

    @Test public void unsupportedContainerUsesAlternateEngineNotDecoderClassification() {
        assertEquals(PlaybackRecoveryPolicy.Failure.ENGINE,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", 0));
    }

    @Test public void classifiesTransientHttpStatusBoundariesAsNetworkFailures() {
        for (int status : new int[]{408, 429, 500, 599}) {
            assertEquals("HTTP " + status,
                    PlaybackRecoveryPolicy.Failure.NETWORK,
                    PlaybackRecoveryPolicy.classifyFailure("", status));
        }
    }

    @Test public void classifiesMissingHttpEndpointsAsSourceFailures() {
        for (int status : new int[]{404, 410}) {
            assertEquals("HTTP " + status,
                    PlaybackRecoveryPolicy.Failure.SOURCE,
                    PlaybackRecoveryPolicy.classifyFailure("", status));
        }
    }

    @Test public void classifiesAuthenticationAndAccessDeniedAsRouteFailures() {
        for (int status : new int[]{401, 403}) {
            assertEquals("HTTP " + status,
                    PlaybackRecoveryPolicy.Failure.SOURCE,
                    PlaybackRecoveryPolicy.classifyFailure(null, status));
        }
    }

    @Test public void keepsOtherUnclassifiedHttpErrorsConservative() {
        for (int status : new int[]{400, 600}) {
            assertEquals("HTTP " + status,
                    PlaybackRecoveryPolicy.Failure.UNKNOWN,
                    PlaybackRecoveryPolicy.classifyFailure(null, status));
        }
    }

    @Test public void accessDeniedPrefersEpisodeRouteOverAlternateEngine() {
        PlaybackRecoveryPolicy.Failure failure =
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 403);
        PlaybackRecoveryPolicy.Decision decision = policy.decide(input(3, 3, true, true,
                true, true, true, failure, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, decision.action);
    }

    @Test public void normalizesExplicitMediaErrorNamesWithoutChangingFailureClass() {
        assertEquals(PlaybackRecoveryPolicy.Failure.NETWORK,
                PlaybackRecoveryPolicy.classifyFailure(
                        " error_code_io_network_connection_timeout ", 0));
        assertEquals(PlaybackRecoveryPolicy.Failure.ENGINE,
                PlaybackRecoveryPolicy.classifyFailure(
                        "error_code_parsing_manifest_malformed", 0));
    }


    @Test public void authoritativeHttpNotFoundOverridesConflictingNetworkErrorName() {
        assertEquals(PlaybackRecoveryPolicy.Failure.SOURCE,
                PlaybackRecoveryPolicy.classifyFailure(
                        "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", 404));
    }

    @Test public void authoritativeHttpServerFailureOverridesConflictingSourceErrorName() {
        assertEquals(PlaybackRecoveryPolicy.Failure.NETWORK,
                PlaybackRecoveryPolicy.classifyFailure(
                        "ERROR_CODE_IO_FILE_NOT_FOUND", 503));
    }

    private PlaybackRecoveryPolicy.Input inputWithSameSourceRetryCapability(
            boolean retrySupported, int sameAttempts,
            boolean alternateSource, boolean alternateChannel) {
        return new PlaybackRecoveryPolicy.Input(3, 3, true, true, true,
                false, alternateSource, alternateChannel,
                PlaybackRecoveryPolicy.Failure.NETWORK, sameAttempts, 0, retrySupported);
    }


    @Test public void shadowPolicyDoesNotRecommendUnimplementedSameSourceRetry() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(
                inputWithSameSourceRetryCapability(false, 0, false, false));
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, d.action);
        assertTrue(d.reason.contains("not implemented"));
    }

    @Test public void unsupportedSameSourceRetryStillUsesAvailableFallback() {
        PlaybackRecoveryPolicy.Decision source = policy.decide(
                inputWithSameSourceRetryCapability(false, 0, true, false));
        PlaybackRecoveryPolicy.Decision channel = policy.decide(
                inputWithSameSourceRetryCapability(false, 0, false, true));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_SOURCE, source.action);
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_CHANNEL, channel.action);
    }


    @Test public void networkUnavailableWaitsEvenWhenBackupIsAvailable() {
        PlaybackRecoveryPolicy.Input in = new PlaybackRecoveryPolicy.Input(
                3, 3, true, false, true, true, true, false,
                PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0, false);
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, policy.decide(in).action);
    }

    @Test public void sourceFailureNeverRetriesTheSameEndpoint() {
        PlaybackRecoveryPolicy.Input in = new PlaybackRecoveryPolicy.Input(
                3, 3, true, true, true, false, false, false,
                PlaybackRecoveryPolicy.Failure.SOURCE, 0, 0, true);
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, policy.decide(in).action);
    }

    @Test public void boundedNetworkRetryRemainsAvailableOnlyToCapableOwners() {
        PlaybackRecoveryPolicy.Input in = new PlaybackRecoveryPolicy.Input(
                3, 3, true, true, true, false, false, false,
                PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0, true);
        PlaybackRecoveryPolicy.Decision d = policy.decide(in);
        assertEquals(PlaybackRecoveryPolicy.Action.RETRY_SAME_SOURCE, d.action);
        assertEquals(1_000L, d.delayMs);
    }


    @Test public void legacyInputConstructorDefaultsToNoSameSourceRetryCapability() {
        PlaybackRecoveryPolicy.Input in = new PlaybackRecoveryPolicy.Input(
                3, 3, true, true, true, false, false, false,
                PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0);
        assertFalse(in.sameSourceRetrySupported);
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, policy.decide(in).action);
    }

    @Test public void vodNetworkFailureKeepsNetworkClassificationAndUsesEpisodeBackup() {
        PlaybackRecoveryPolicy.Failure failure =
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", 0);
        assertEquals(PlaybackRecoveryPolicy.Failure.NETWORK, failure);
        PlaybackRecoveryPolicy.Decision online = policy.decide(input(3, 3, true, true,
                true, true, true, failure, 0, 0));
        PlaybackRecoveryPolicy.Decision offline = policy.decide(input(3, 3, true, false,
                true, true, true, failure, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.RETRY_SAME_SOURCE, online.action);
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, offline.action);
    }

    @Test public void sourceAndDecoderFailuresRemainDistinctForRecoveryRouting() {
        assertEquals(PlaybackRecoveryPolicy.Failure.SOURCE,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_IO_BAD_HTTP_STATUS", 403));
        assertEquals(PlaybackRecoveryPolicy.Failure.DECODER,
                PlaybackRecoveryPolicy.classifyFailure("ERROR_CODE_DECODER_INIT_FAILED", 0));
    }

}
