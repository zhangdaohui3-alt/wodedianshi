package com.wodedianshi.tv;

import static org.junit.Assert.*;
import com.wodedianshi.tv.db.VodCatalogItemEntity;
import com.wodedianshi.tv.db.VodPlaybackEpisodeEntity;
import com.wodedianshi.tv.db.VodPlaybackLineEntity;
import org.junit.Test;

public class VodCatalogPlaybackBridgeTest {
    private VodCatalogItemEntity item() {
        return new VodCatalogItemEntity("catalog-1","测试电影","测试电影","MOVIE",2020,
                "poster","remarks","area","category","content",1L,2L);
    }
    private VodPlaybackLineEntity line() {
        return new VodPlaybackLineEntity("line-1","catalog-1","source-1","provider-1",
                "线路一",0,2L);
    }

    @Test public void mapsStoredEpisodeToExistingPlaybackRequest() {
        VodCatalogPlaybackBridge.PlaybackRequest request=VodCatalogPlaybackBridge.create(
                item(),line(),new VodPlaybackEpisodeEntity("episode-1","line-1","第1集",
                        "https://media.example/video.m3u8",0,2L));
        assertNotNull(request);
        assertEquals("catalog-1",request.catalogId);
        assertEquals("source-1",request.sourceId);
        assertEquals("line-1",request.lineId);
        assertEquals("episode-1",request.episodeId);
        assertEquals("https://media.example/video.m3u8",request.playbackUrl);
    }

    @Test public void rejectsMismatchedLineAndUnsafeUrl() {
        assertNull(VodCatalogPlaybackBridge.create(item(),line(),
                new VodPlaybackEpisodeEntity("episode-1","other-line","第1集",
                        "https://media.example/video.m3u8",0,2L)));
        assertNull(VodCatalogPlaybackBridge.create(item(),line(),
                new VodPlaybackEpisodeEntity("episode-1","line-1","第1集",
                        "javascript:alert(1)",0,2L)));
    }

    @Test public void rejectsCredentialBearingUrl() {
        assertNull(VodCatalogPlaybackBridge.create(item(),line(),
                new VodPlaybackEpisodeEntity("episode-1","line-1","第1集",
                        "https://user:pass@media.example/video.mp4",0,2L)));
    }
}
