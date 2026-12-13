package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSourceImportParserTest {
    @Test public void importsMultipleCmsSitesAndDeduplicates() {
        String json = "{\"sites\":["
                + "{\"key\":\"one\",\"name\":\"来源一\",\"api\":\"https://one.example/api.php/provide/vod/\"},"
                + "{\"key\":\"two\",\"name\":\"来源二\",\"api\":\"https://two.example/api.php/provide/vod/\"},"
                + "{\"key\":\"duplicate\",\"name\":\"重复\",\"api\":\"https://one.example/api.php/provide/vod\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(2, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, result.sources.get(0).kind);
    }

    @Test public void convertsGithubBlobAndRejectsRemoteScripts() {
        String json = "{\"sites\":["
                + "{\"name\":\"公开配置\",\"api\":\"https://github.com/example/catalog/blob/main/sources.json\"},"
                + "{\"name\":\"脚本源\",\"api\":\"https://example.org/spider.jar\"}"
                + "]}";
        VodSourceImportParser.Result result = VodSourceImportParser.parse(json);
        assertEquals(1, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.GITHUB_RAW, result.sources.get(0).kind);
        assertEquals("https://raw.githubusercontent.com/example/catalog/main/sources.json",
                result.sources.get(0).url);
        assertEquals(1, result.rejected.size());
    }

    @Test public void importsNewlineSeparatedM3uAndCmsUrls() {
        VodSourceImportParser.Result result = VodSourceImportParser.parse(
                "https://feeds.example/movies.m3u\nhttps://cms.example/api.php/provide/vod/");
        assertEquals(2, result.sources.size());
        assertEquals(VodSourceDefinition.Kind.M3U, result.sources.get(0).kind);
        assertEquals(VodSourceDefinition.Kind.CMS_JSON, result.sources.get(1).kind);
    }

    @Test public void classifiesRawAndBlobGithubPlaylistsAsM3u() {
        VodSourceDefinition raw = VodSourceDefinition.fromUrl(
                "https://raw.githubusercontent.com/example/catalog/main/movies.m3u", "");
        VodSourceDefinition blob = VodSourceDefinition.fromUrl(
                "https://github.com/example/catalog/blob/main/movies.m3u8", "");
        assertEquals(VodSourceDefinition.Kind.M3U, raw.kind);
        assertEquals(VodSourceDefinition.Kind.M3U, blob.kind);
        assertEquals("https://raw.githubusercontent.com/example/catalog/main/movies.m3u8",
                blob.url);
    }

    @Test public void rejectsNonHttpAndCredentialBearingUrls() {
        VodSourceImportParser.Result result = VodSourceImportParser.parse(
                "file:///sdcard/source.m3u\nhttps://user:pass@example.org/api");
        assertTrue(result.sources.isEmpty());
        assertEquals(2, result.rejected.size());
    }
}
