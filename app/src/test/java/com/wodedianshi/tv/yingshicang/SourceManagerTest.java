package com.wodedianshi.tv.yingshicang;

import org.junit.Test;

import static org.junit.Assert.*;

public class SourceManagerTest {
    @Test public void existingNameWinsWithoutAnotherMetadataRequest() {
        final boolean[] called = {false};
        String name = SourceManager.autoName("https://example.test/config.json", "用户命名",
                url -> { called[0] = true; return "{\"name\":\"远端名称\"}"; });
        assertEquals("用户命名", name);
        assertFalse(called[0]);
    }

    @Test public void metadataNameWinsOverUrlFallback() {
        String name = SourceManager.autoName("https://example.test/config.json", "",
                url -> "{\"name\":\"影视仓聚合源\"}");
        assertEquals("影视仓聚合源", name);
    }

    @Test public void failedMetadataUsesUpstreamUrlFallback() {
        String name = SourceManager.autoName("https://example.test/my-catalog.json", "",
                url -> { throw new java.io.IOException("offline"); });
        assertEquals("my-catalog", name);
    }

    @Test public void invalidMetadataFallsBackWithoutBreakingManualImport() {
        String name = SourceManager.autoName("https://example.test/config.json", "",
                url -> "not json");
        assertEquals("example.test", name);
    }
}
