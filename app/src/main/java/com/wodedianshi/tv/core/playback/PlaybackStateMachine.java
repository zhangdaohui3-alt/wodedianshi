package com.wodedianshi.tv.core.playback;

/**
 * Pure playback lifecycle reducer. Session IDs make late callbacks from a released player harmless.
 * This class contains policy only; Android views and concrete player engines belong in adapters.
 */
public final class PlaybackStateMachine {
    public enum State { IDLE, PREPARING, PLAYING, BUFFERING, SWITCHING, FAILED, STOPPED }
    public enum Event { PREPARE, READY, BUFFERING, BUFFERING_ENDED, SWITCH_SOURCE, ERROR, STOP, RELEASE }

    private State state = State.IDLE;
    private long sessionId = 0L;

    public synchronized long beginSession() {
        sessionId++;
        state = State.PREPARING;
        return sessionId;
    }

    public synchronized boolean dispatch(long callbackSessionId, Event event) {
        if (callbackSessionId != sessionId || event == null) return false;
        if (event == Event.RELEASE) {
            // Invalidate this session before any asynchronous release callbacks can arrive.
            sessionId++;
            state = State.IDLE;
            return true;
        }
        State next = transition(state, event);
        if (next == state) return false;
        state = next;
        return true;
    }

    public synchronized State state() { return state; }
    public synchronized long sessionId() { return sessionId; }

    private State transition(State current, Event event) {
        switch (event) {
            case PREPARE:
                // STOPPED is terminal for its session; only a new beginSession may restart playback.
                return current == State.IDLE || current == State.FAILED
                        ? State.PREPARING : current;
            case READY:
                return current == State.PREPARING || current == State.BUFFERING
                        || current == State.SWITCHING ? State.PLAYING : current;
            case BUFFERING:
                return current == State.PLAYING ? State.BUFFERING : current;
            case BUFFERING_ENDED:
                return current == State.BUFFERING ? State.PLAYING : current;
            case SWITCH_SOURCE:
                return current == State.PLAYING || current == State.BUFFERING
                        || current == State.FAILED ? State.SWITCHING : current;
            case ERROR:
                return current == State.PREPARING || current == State.PLAYING
                        || current == State.BUFFERING || current == State.SWITCHING
                        ? State.FAILED : current;
            case STOP:
                return current == State.IDLE ? State.IDLE : State.STOPPED;
            case RELEASE:
                return State.IDLE;
            default:
                return current;
        }
    }
}
