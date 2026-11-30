package com.wodedianshi.tv.core.playback.libvlc;

import org.junit.Test;
import org.videolan.libvlc.MediaPlayer;

import com.wodedianshi.tv.core.playback.TvPlayer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LibVlcEventStateMapperTest {
    @Test public void mapsOpeningAndBuffering() {
        assertEquals(TvPlayer.State.PREPARING,
                LibVlcEventStateMapper.map(MediaPlayer.Event.Opening));
        assertEquals(TvPlayer.State.BUFFERING,
                LibVlcEventStateMapper.map(MediaPlayer.Event.Buffering));
    }

    @Test public void mapsPlaybackCompletionAndFailure() {
        assertEquals(TvPlayer.State.READY,
                LibVlcEventStateMapper.map(MediaPlayer.Event.Playing));
        assertEquals(TvPlayer.State.READY,
                LibVlcEventStateMapper.map(MediaPlayer.Event.Paused));
        assertEquals(TvPlayer.State.IDLE,
                LibVlcEventStateMapper.map(MediaPlayer.Event.Stopped));
        assertEquals(TvPlayer.State.ENDED,
                LibVlcEventStateMapper.map(MediaPlayer.Event.EndReached));
        assertEquals(TvPlayer.State.FAILED,
                LibVlcEventStateMapper.map(MediaPlayer.Event.EncounteredError));
    }

    @Test public void ignoresUnrelatedEvents() {
        assertNull(LibVlcEventStateMapper.map(MediaPlayer.Event.TimeChanged));
    }
}
