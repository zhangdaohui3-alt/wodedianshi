package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class VodSourceRegistryManifestPolicyTest {
    @Test public void acceptsOnlyReviewedSourcesWithCatalogAndPlaybackEvidence() {
        String json = "{\"schemaVersion\":1,\"sources\":["
                + "{\"name\":\"reviewed\",\"reviewStatus\":\"approved\","
                + "\"authorizationScope\":\"catalog_and_playback\","
                + "\"authorizationEvidence\":\"https://rights.example/permission\","
                + "\"type\":1,\"api\":\"https://cms.example/api.php/provide/vod/\"},"
                + "{\"name\":\"unreviewed\",\"type\":1,"
                + "\"api\":\"https://unreviewed.example/api\"},"
                + "{\"name\":\"catalog-only\",\"reviewStatus\":\"approved\","
                + "\"authorizationScope\":\"catalog_only\","
                + "\"authorizationEvidence\":\"https://rights.example/catalog\","
                + "\"type\":1,\"api\":\"https://catalog.example/api\"},"
                + "{\"name\":\"http-evidence\",\"reviewStatus\":\"approved\","
                + "\"authorizationScope\":\"catalog_and_playback\","
                + "\"authorizationEvidence\":\"http://rights.example/permission\","
                + "\"type\":1,\"api\":\"https://http-evidence.example/api\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceRegistryManifestPolicy.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals("reviewed", result.sources.get(0).name);
        assertEquals(3, result.rejected.size());
    }

    @Test public void rejectsMissingSourcesArrayAndMalformedJson() {
        assertTrue(VodSourceRegistryManifestPolicy.parse("{\"sites\":[]}")
                .sources.isEmpty());
        assertTrue(VodSourceRegistryManifestPolicy.parse("not-json")
                .sources.isEmpty());
    }

    @Test public void evidenceMustBeHttpsAndMustNotContainCredentials() {
        assertTrue(VodSourceRegistryManifestPolicy.isHttpsEvidence(
                "https://rights.example/license"));
        assertFalse(VodSourceRegistryManifestPolicy.isHttpsEvidence(
                "http://rights.example/license"));
        assertFalse(VodSourceRegistryManifestPolicy.isHttpsEvidence(
                "https://user:pass@rights.example/license"));
    }
}
