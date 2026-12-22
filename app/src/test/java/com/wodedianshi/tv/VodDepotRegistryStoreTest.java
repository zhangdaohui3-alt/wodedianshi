package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodDepotRegistryStoreTest {
    @Test public void depotIdentityIsStableForSameNormalizedUrl() {
        assertEquals(
                VodDepotRegistryStore.stableId("https://example.com/depot/config.json"),
                VodDepotRegistryStore.stableId("https://example.com/depot/config.json"));
    }

    @Test public void rejectsNonHttpAndCredentialBearingDepotUrls() {
        try {
            VodDepotRegistryStore.stableId("file:///tmp/config.json");
            fail("file URL must be rejected");
        } catch (IllegalArgumentException expected) { }
        try {
            VodDepotRegistryStore.stableId("https://user:pass@example.com/config.json");
            fail("credential-bearing URL must be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void mergeRefreshesCountsButPreservesUsersEnabledChoice() {
        String url = "https://example.com/depot/config.json";
        String id = VodDepotRegistryStore.stableId(url);
        VodDepotRegistryStore.Snapshot original = VodDepotRegistryStore.decode(
                "[{\"id\":\"" + id + "\",\"name\":\"旧仓\",\"url\":\"" + url
                        + "\",\"enabled\":false,\"cmsSiteCount\":2,\"spiderSiteCount\":1}]");
        assertTrue(original.readable);
        VodDepotRegistryStore.Depot refreshed = new VodDepotRegistryStore.Depot(
                id, "新仓名", url, true, 8, 3, 1234L,
                java.util.Collections.singletonList("source-1"),
                java.util.Collections.singletonList("spider|https://example.com/api|spider.jar"));
        VodDepotRegistryStore.Snapshot merged = VodDepotRegistryStore.merge(original, refreshed);
        assertTrue(merged.readable);
        assertEquals(1, merged.depots.size());
        assertFalse(merged.depots.get(0).enabled);
        assertEquals("新仓名", merged.depots.get(0).name);
        assertEquals(8, merged.depots.get(0).cmsSiteCount);
        assertEquals(3, merged.depots.get(0).spiderSiteCount);
        assertEquals(1, merged.depots.get(0).sourceIds.size());
        assertEquals(1, merged.depots.get(0).spiderIdentities.size());
    }

    @Test public void corruptRegistryIsNotTreatedAsAnEmptyRegistry() {
        assertFalse(VodDepotRegistryStore.decode("[{broken]").readable);
    }
}
