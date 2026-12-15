package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;

import static org.junit.Assert.*;

public class VodSourceRegistryWorkerTest {
    @Test public void discoversNestedAndUnfamiliarVodJsonPaths() throws Exception {
        JSONArray tree = new JSONArray()
                .put(new JSONObject().put("type", "blob").put("path", "README.md").put("size", 1200))
                .put(new JSONObject().put("type", "blob").put("path", "config/tvbox.json").put("size", 2400))
                .put(new JSONObject().put("type", "blob").put("path", "data/china-video-sources.json").put("size", 3200))
                .put(new JSONObject().put("type", "blob").put("path", "examples/source.json").put("size", 1200))
                .put(new JSONObject().put("type", "blob").put("path", "../escape/vod-sources.json").put("size", 1200))
                .put(new JSONObject().put("type", "blob").put("path", "vendor/vod-config.json").put("size", 1200))
                .put(new JSONObject().put("type", "blob").put("path", "large/vod.json").put("size", 3 * 1024 * 1024));
        ArrayList<String> paths = VodSourceRegistryWorker.rankCandidateConfigPaths(tree);
        assertTrue(paths.contains("config/tvbox.json"));
        assertTrue(paths.contains("data/china-video-sources.json"));
        assertFalse(paths.contains("README.md"));
        assertFalse(paths.contains("../escape/vod-sources.json"));
        assertFalse(paths.contains("examples/source.json"));
        assertFalse(paths.contains("vendor/vod-config.json"));
        assertFalse(paths.contains("large/vod.json"));
        assertEquals("config/tvbox.json", paths.get(0));
    }

    @Test public void ignoresNonBlobAndNonJsonTreeEntries() throws Exception {
        JSONArray tree = new JSONArray()
                .put(new JSONObject().put("type", "tree").put("path", "config").put("size", 0))
                .put(new JSONObject().put("type", "blob").put("path", "config/tvbox.yaml").put("size", 100))
                .put(new JSONObject().put("type", "blob").put("path", "config/vod.json").put("size", 100));
        ArrayList<String> paths = VodSourceRegistryWorker.rankCandidateConfigPaths(tree);
        assertEquals(1, paths.size());
        assertEquals("config/vod.json", paths.get(0));
    }
}
