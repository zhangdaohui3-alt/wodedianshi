package com.wodedianshi.tv.core.playback;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackStateMachineTest {
    @Test public void ignoresCallbacksFromPreviousSession() {
        PlaybackStateMachine machine = new PlaybackStateMachine();
        long first = machine.beginSession();
        long second = machine.beginSession();
        assertTrue(second > first);
        assertFalse(machine.dispatch(first, PlaybackStateMachine.Event.READY));
        assertEquals(PlaybackStateMachine.State.PREPARING, machine.state());
        assertTrue(machine.dispatch(second, PlaybackStateMachine.Event.READY));
        assertEquals(PlaybackStateMachine.State.PLAYING, machine.state());
    }

    @Test public void appliesOnlyValidLifecycleTransitions() {
        PlaybackStateMachine machine = new PlaybackStateMachine();
        long session = machine.beginSession();
        assertTrue(machine.dispatch(session, PlaybackStateMachine.Event.READY));
        assertTrue(machine.dispatch(session, PlaybackStateMachine.Event.BUFFERING));
        assertTrue(machine.dispatch(session, PlaybackStateMachine.Event.BUFFERING_ENDED));
        assertTrue(machine.dispatch(session, PlaybackStateMachine.Event.ERROR));
        assertEquals(PlaybackStateMachine.State.FAILED, machine.state());
        assertFalse(machine.dispatch(session, PlaybackStateMachine.Event.READY));
    }
}
