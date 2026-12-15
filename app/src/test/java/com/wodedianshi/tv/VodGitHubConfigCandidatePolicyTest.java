package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodGitHubConfigCandidatePolicyTest {
    @Test public void importsOnlyHttpsCmsXmlT4AndM3uAsDisabledCandidates() {
        String json = "{\"sites\":["
                + "{\"name\":\"JSON CMS\",\"type\":1,\"api\":\"https://cms.example/api.php/provide/vod/\",\"searchable\":1},"
                + "{\"name\":\"XML CMS\",\"type\":0,\"api\":\"https://xml.example/inc/api.php?ac=videolist\",\"searchable\":1},"
                + "{\"name\":\"T4 HTTP\",\"type\":4,\"api\":\"https://t4.example/api\",\"searchable\":1,\"ext\":\"filter=movie\"},"
                + "{\"name\":\"Playlist\",\"api\":\"https://cdn.example/movies.m3u8\"},"
                + "{\"name\":\"Spider\",\"type\":3,\"api\":\"csp_Demo\"},"
                + "{\"name\":\"Insecure\",\"type\":1,\"api\":\"http://cms.example/api\"},"
                + "{\"name\":\"Adult 18+\",\"type\":1,\"api\":\"https://adult.example/api\"},"
                + "{\"name\":\"Disabled search\",\"type\":1,\"api\":\"https://nos.example/api\",\"searchable\":0}] }";
        List<VodSourceDefinition> result = VodGitHubConfigCandidatePolicy.parse(json);
        assertEquals(4, result.size());
        for (VodSourceDefinition source : result) {
            assertFalse(source.enabled);
            assertTrue(source.name.startsWith("GitHub候选·"));
            assertTrue(source.url.startsWith("https://"));
        }
    }

    @Test public void parsesCommentedJsonAndTrailingCommasWithoutDamagingUrls() {
        String json = "// source catalog comment\n"
                + "{/* block comment */\"sites\":["
                + "{\"name\":\"CMS\",\"type\":1,\"api\":\"https://cms.example/api\",\"searchable\":1,},"
                + "// trailing row comment\n]}";
        List<VodSourceDefinition> result = VodGitHubConfigCandidatePolicy.parse(json);
        assertEquals(1, result.size());
        assertEquals("GitHub候选·CMS", result.get(0).name);
    }

    @Test public void decodesCommonTvboxBase64MarkerWithoutExecutingScripts() {
        String encoded = "YmFzZTY0**eyJzaXRlcyI6W3sibmFtZSI6IkNNUyIsInR5cGUiOjEs"
                + "ImFwaSI6Imh0dHBzOi8vY21zLmV4YW1wbGUvYXBpIiwic2VhcmNoYWJsZSI6MX1dfQ==";
        List<VodSourceDefinition> result = VodGitHubConfigCandidatePolicy.parse(encoded);
        assertEquals(1, result.size());
        assertEquals("GitHub候选·CMS", result.get(0).name);
        assertFalse(result.get(0).enabled);
    }

    @Test public void rejectsRepositoryConfigsExplicitlyMarkedNonPublic() {
        String json = "// 本配置不公开，请勿公开\n"
                + "{\"sites\":[{\"name\":\"CMS\",\"type\":1,"
                + "\"api\":\"https://cms.example/api\",\"searchable\":1}]}";
        assertTrue(VodGitHubConfigCandidatePolicy.parse(json).isEmpty());
    }

    @Test public void rejectsMalformedAndNonJsonConfigs() {
        assertTrue(VodGitHubConfigCandidatePolicy.parse("not-json").isEmpty());
        assertTrue(VodGitHubConfigCandidatePolicy.parse("{\"spider\":\"remote.jar\"}").isEmpty());
    }

    @Test public void rejectsPublicConfigsWithEmbeddedCredentials() {
        String json = "{\"sites\":["
                + "{\"name\":\"token url\",\"type\":1,\"api\":\"https://cms.example/api?token=secret\",\"searchable\":1},"
                + "{\"name\":\"auth header\",\"type\":1,\"api\":\"https://cms2.example/api\",\"header\":{\"Authorization\":\"Bearer secret\"}},"
                + "{\"name\":\"safe source\",\"type\":1,\"api\":\"https://cms3.example/api\",\"searchable\":1}]}";
        List<VodSourceDefinition> result = VodGitHubConfigCandidatePolicy.parse(json);
        assertEquals(1, result.size());
        assertEquals("GitHub候选·safe source", result.get(0).name);
    }

    @Test public void rejectsNestedSpiderAndAdultSourcesButKeepsSafeNestedSite() {
        String json = "{\"sites\":["
                + "{\"name\":\"safe wrapper\",\"type\":1,\"site\":{\"api\":\"https://safe.example/api\",\"searchable\":1}},"
                + "{\"name\":\"adult source\",\"type\":1,\"site\":{\"api\":\"https://safe.example/18plus/api\",\"searchable\":1}}]}";
        List<VodSourceDefinition> result = VodGitHubConfigCandidatePolicy.parse(json);
        assertEquals(1, result.size());
        assertFalse(result.get(0).enabled);
    }
}
