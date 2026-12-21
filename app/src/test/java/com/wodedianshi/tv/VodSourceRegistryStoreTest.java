package com.wodedianshi.tv;

import org.junit.Test;

import static org.junit.Assert.*;

public class VodSourceRegistryStoreTest {
    @Test public void missingRegistryIsAValidEmptySnapshot() {
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored(null);
        assertTrue(snapshot.readable);
        assertTrue(snapshot.sources.isEmpty());
    }

    @Test public void validEmptyRegistryIsDistinctFromUnreadableData() {
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored("[]");
        assertTrue(snapshot.readable);
        assertTrue(snapshot.sources.isEmpty());
    }

    @Test public void malformedJsonIsRejectedInsteadOfBecomingAnEmptyRegistry() {
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored("[{not-json}]");
        assertFalse(snapshot.readable);
        assertTrue(snapshot.sources.isEmpty());
    }

    @Test public void malformedRowsAreRejectedSoMutationsCannotDropThem() {
        assertFalse(VodSourceRegistryStore.decodeStored("[null]").readable);
        assertFalse(VodSourceRegistryStore.decodeStored("[{}]").readable);
        assertFalse(VodSourceRegistryStore.decodeStored(
                "[{\"url\":\"file:///tmp/movies.m3u\"}]").readable);
    }

    @Test public void persistedXmlProtocolKindSurvivesRegistryReload() {
        String stored = "[{\"url\":\"https://xml.example/api.php\","
                + "\"name\":\"XML影视源\",\"kind\":\"CMS_XML\",\"enabled\":true}]";
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored(stored);
        assertTrue(snapshot.readable);
        assertEquals(1, snapshot.sources.size());
        assertEquals(VodSourceDefinition.Kind.CMS_XML, snapshot.sources.get(0).kind);
    }

    @Test public void persistedT4ExtensionSurvivesRegistryReload() {
        String stored = "[{\"url\":\"https://t4.example/api?token=abc\","
                + "\"name\":\"T4影视\",\"kind\":\"T4_HTTP\","
                + "\"ext\":\"filter=动作\",\"enabled\":true}]";
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored(stored);
        assertTrue(snapshot.readable);
        assertEquals(1, snapshot.sources.size());
        assertEquals(VodSourceDefinition.Kind.T4_HTTP, snapshot.sources.get(0).kind);
        assertEquals("filter=动作", snapshot.sources.get(0).extension);
    }


    @Test public void persistedRequestHeadersSurviveRegistryReload() {
        String stored = "[{\"url\":\"https://t4.example/api\","
                + "\"name\":\"T4\",\"kind\":\"T4_HTTP\","
                + "\"headers\":{\"Referer\":\"https://site.example/\","
                + "\"User-Agent\":\"MyTV\"},\"enabled\":true}]";
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored(stored);
        assertTrue(snapshot.readable);
        assertEquals("https://site.example/", snapshot.sources.get(0).requestHeaders.get("Referer"));
        assertEquals("MyTV", snapshot.sources.get(0).requestHeaders.get("User-Agent"));
    }

    @Test public void validRowsKeepTheirDisabledStateAndStableIdentity() {
        VodSourceDefinition expected = VodSourceDefinition.fromUrl(
                "https://cms.example/api.php/provide/vod/", "影视源");
        String stored = "[{\"id\":\"" + expected.id + "\","
                + "\"url\":\"https://cms.example/api.php/provide/vod/\","
                + "\"name\":\"影视源\",\"kind\":\"CMS_JSON\",\"enabled\":false}]";
        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.decodeStored(stored);
        assertTrue(snapshot.readable);
        assertEquals(1, snapshot.sources.size());
        assertEquals(expected.id, snapshot.sources.get(0).id);
        assertFalse(snapshot.sources.get(0).enabled);
    }

    @Test public void emptyManifestMustNotBeTreatedAsSuccessfulSourceRefresh() {
        VodSourceImportParser.Result empty = VodSourceImportParser.parse(
                "{\"schemaVersion\":1,\"sources\":[]}");
        assertTrue(empty.sources.isEmpty());
        assertTrue(empty.rejected.isEmpty());
        assertFalse(VodSourceRegistryWorker.hasImportableSources(empty));

        VodSourceImportParser.Result unsupported = VodSourceImportParser.parse(
                "{\"sites\":[{\"type\":3,\"name\":\"Spider\",\"api\":\"csp_Demo\"}]}");
        assertTrue(unsupported.sources.isEmpty());
        assertFalse(unsupported.rejected.isEmpty());
        assertFalse(VodSourceRegistryWorker.hasImportableSources(unsupported));

        VodSourceImportParser.Result valid = VodSourceImportParser.parse(
                "https://cms.example/api.php/provide/vod/");
        assertTrue(VodSourceRegistryWorker.hasImportableSources(valid));
    }

    @Test public void failedRegistryMergeMustNotBeRecordedAsSuccessfulRefresh() {
        assertFalse(VodSourceRegistryWorker.isRegistryMergeSuccessful(-1));
        assertTrue(VodSourceRegistryWorker.isRegistryMergeSuccessful(0));
        assertTrue(VodSourceRegistryWorker.isRegistryMergeSuccessful(3));
    }

    @Test public void mergeAddsNewSourcesOnceAndPreservesDisabledChoice() {
        VodSourceDefinition existing = VodSourceDefinition.fromUrl(
                "https://cms.example/api.php", "旧名称").withEnabled(false);
        VodSourceRegistryStore.RegistrySnapshot stored =
                VodSourceRegistryStore.decodeStored("[{\"url\":\"https://cms.example/api.php\","
                        + "\"name\":\"旧名称\",\"enabled\":false}]");
        VodSourceDefinition refreshed = VodSourceDefinition.fromUrl(
                "https://cms.example/api.php", "更新名称").withEnabled(true);
        VodSourceDefinition added = VodSourceDefinition.fromUrl(
                "https://new.example/api.php", "新增来源");
        VodSourceRegistryStore.RegistrySnapshot merged =
                VodSourceRegistryStore.mergeSnapshot(stored,
                        java.util.Arrays.asList(refreshed, added, added));
        assertTrue(merged.readable);
        assertEquals(1, merged.addedCount);
        assertEquals(2, merged.sources.size());
        assertEquals(existing.id, merged.sources.get(0).id);
        assertEquals("更新名称", merged.sources.get(0).name);
        assertFalse(merged.sources.get(0).enabled);
    }

    @Test public void unreadableRegistryCannotBeMergedIntoReplacementSnapshot() {
        VodSourceRegistryStore.RegistrySnapshot corrupted =
                VodSourceRegistryStore.decodeStored("[{not-json}]");
        VodSourceRegistryStore.RegistrySnapshot merged =
                VodSourceRegistryStore.mergeSnapshot(corrupted,
                        java.util.Collections.singletonList(
                                VodSourceDefinition.fromUrl("https://new.example/api.php", "新增来源")));
        assertFalse(merged.readable);
        assertTrue(merged.sources.isEmpty());
        assertEquals(0, merged.addedCount);
    }
    @Test public void manualOriginSurvivesRegistryPersistenceDecode() {
        VodSourceDefinition manual = VodSourceDefinition.fromUrl(
                "https://manual.example/api.php", "手动源")
                .withOrigin(VodSourceDefinition.Origin.MANUAL);
        String stored = "[{\\"url\\":\\"https://manual.example/api.php\\","
                + "\\"name\\":\\"手动源\\",\\"kind\\":\\"CMS_JSON\\","
                + "\\"origin\\":\\"MANUAL\\",\\"enabled\\":true}]";
        VodSourceRegistryStore.RegistrySnapshot decoded =
                VodSourceRegistryStore.decodeStored(stored);
        assertTrue(decoded.readable);
        assertEquals(VodSourceDefinition.Origin.MANUAL, decoded.sources.get(0).origin);
        assertEquals(manual.id, decoded.sources.get(0).id);
    }

    @Test public void legacySourcesDefaultToImportedOriginAndMergePreservesOrigin() {
        VodSourceRegistryStore.RegistrySnapshot legacy =
                VodSourceRegistryStore.decodeStored(
                        "[{\\"url\\":\\"https://legacy.example/api\\",\\"name\\":\\"旧源\\"}]");
        assertTrue(legacy.readable);
        assertEquals(VodSourceDefinition.Origin.IMPORTED, legacy.sources.get(0).origin);
        VodSourceDefinition replacement = VodSourceDefinition.fromUrl(
                "https://legacy.example/api", "更新名称")
                .withOrigin(VodSourceDefinition.Origin.MANUAL);
        VodSourceRegistryStore.RegistrySnapshot merged =
                VodSourceRegistryStore.mergeSnapshot(legacy,
                        java.util.Collections.singletonList(replacement));
        assertEquals(VodSourceDefinition.Origin.IMPORTED, merged.sources.get(0).origin);
    }

    @Test public void catalogueStatsSeparateLatestContributionFromHistoricalUniqueTitles() {
        VodSourceRegistryStore.CatalogueStats stats =
                VodSourceRegistryStore.decodeCatalogueStats(
                        "{\"source-a\":{\"titles\":58,\"lastTitles\":12,"
                                + "\"successes\":4,\"failures\":1,\"lastSuccess\":true,"
                                + "\"lastScan\":12345,\"lastResponseMs\":2300,\"averageMs\":1900}}",
                        "source-a");
        assertEquals(58, stats.titleCount);
        assertEquals(12, stats.lastTitleCount);
        assertEquals(4, stats.successes);
        assertEquals(1, stats.failures);
        assertTrue(stats.lastSuccess);
        assertEquals(2300L, stats.lastResponseMs);
        assertEquals(1900L, stats.averageResponseMs);
    }

    @Test public void catalogueStatsRemainBackwardCompatibleWithOlderRows() {
        VodSourceRegistryStore.CatalogueStats stats =
                VodSourceRegistryStore.decodeCatalogueStats(
                        "{\"source-a\":{\"titles\":31,\"successes\":2,"
                                + "\"failures\":1,\"lastScan\":9000,\"averageMs\":1500}}",
                        "source-a");
        assertEquals(31, stats.titleCount);
        assertEquals(0, stats.lastTitleCount);
        assertFalse(stats.lastSuccess);
        assertEquals(0L, stats.lastResponseMs);
        assertEquals(1500L, stats.averageResponseMs);
    }


}
