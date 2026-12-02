package com.wodedianshi.domain.recovery;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackRecoveryPolicyTest {
    private final PlaybackRecoveryPolicy policy = new PlaybackRecoveryPolicy();

    private PlaybackRecoveryPolicy.Input input(
            long active, long event, boolean playing, boolean network,
            boolean releaseConfirmed, boolean alternate, boolean refresh,
            PlaybackRecoveryPolicy.Failure failure, int same, int engine, int source) {
        return new PlaybackRecoveryPolicy.Input(active, event, playing, network,
                releaseConfirmed, alternate, refresh, failure, same, engine, source);
    }

    @Test public void staleCallbackCannotAffectNewSession() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(12, 11, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.IGNORE_STALE_EVENT, d.action);
    }

    @Test public void unconfirmedReleaseBlocksEngineSwitch() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                false, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_DECODER_RELEASE, d.action);
    }

    @Test public void unavailableNetworkWaitsInsteadOfRetryStorm() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, false,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.WAIT_FOR_NETWORK, d.action);
    }

    @Test public void decoderFailureUsesIndependentEngineOnce() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.DECODER, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.SWITCH_ENGINE, d.action);
    }

    @Test public void sourceFailureRefreshesSourceBeforeChangingEngine() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.SOURCE, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.REFRESH_SOURCE, d.action);
    }

    @Test public void networkRetriesHaveCappedExponentialBackoff() {
        PlaybackRecoveryPolicy.Decision first = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 0, 0, 0));
        PlaybackRecoveryPolicy.Decision fourth = policy.decide(input(3, 3, true, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.NETWORK, 3, 0, 0));
        assertEquals(1_000L, first.delayMs);
        assertEquals(PlaybackRecoveryPolicy.Action.STOP, fourth.action);
    }

    @Test public void inactivePlaybackDoesNotScheduleRecovery() {
        PlaybackRecoveryPolicy.Decision d = policy.decide(input(3, 3, false, true,
                true, true, true, PlaybackRecoveryPolicy.Failure.UNKNOWN, 0, 0, 0));
        assertEquals(PlaybackRecoveryPolicy.Action.NO_OP, d.action);
    }
}
