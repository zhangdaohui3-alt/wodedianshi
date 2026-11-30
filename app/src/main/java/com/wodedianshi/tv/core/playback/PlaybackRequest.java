package com.wodedianshi.tv.core.playback;

import com.wodedianshi.tv.core.domain.StreamSource;
import java.util.Objects;

/** Immutable input for one playback attempt. Contains no engine-specific objects. */
public final class PlaybackRequest {
    private final StreamSource source;
    private final String mediaId;
    private final boolean live;

    public PlaybackRequest(StreamSource source, String mediaId, boolean live) {
        this.source = Objects.requireNonNull(source, "source");
        this.mediaId = mediaId == null ? "" : mediaId.trim();
        this.live = live;
    }

    public StreamSource source() { return source; }
    public String mediaId() { return mediaId; }
    public boolean isLive() { return live; }
}
