package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class SourceDiscoveryGitHubSearchPolicyTest {
    @Test public void exposesSmallDeterministicSearchSet() {
        List<String> urls = SourceDiscoveryGitHubSearchPolicy.searchUrls();
        assertEquals(3, urls.size());
        for (String url : urls) {
            assertTrue(url.startsWith("https://api.github.com/search/repositories?q="));
            assertTrue(url.contains("per_page=10"));
        }
    }
    @Test public void parsesCandidatesAndPreservesDefaultBranch() {
        String json = "{\"items\":[{\"full_name\":\"owner/first\",\"default_branch\":\"release\"}]}";
        List<SourceDiscoveryGitHubSearchPolicy.Candidate> result =
                SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);
        assertEquals(1, result.size());
        assertEquals("release", result.get(0).defaultBranch);
        assertEquals("https://github.com/owner/first", result.get(0).repositoryUrl());
    }
    @Test public void rejectsArchivedMalformedAndDuplicateRepositories() {
        String json = "{\"items\":["
                + "{\"full_name\":\"owner/active\"},"
                + "{\"full_name\":\"owner/active\"},"
                + "{\"full_name\":\"owner/old\",\"archived\":true},"
                + "{\"full_name\":\"bad/name/extra\"},"
                + "{\"full_name\":\"owner/../bad\"}]}";
        List<SourceDiscoveryGitHubSearchPolicy.Candidate> result =
                SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);
        assertEquals(1, result.size());
        assertEquals("active", result.get(0).repository);
    }
    @Test public void malformedSearchResponseIsEmpty() {
        assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("not-json").isEmpty());
        assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("{}").isEmpty());
    }
}
