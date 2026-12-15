package com.wodedianshi.tv;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SourceDiscoveryGitHubSearchPolicyTest {
    @Test public void exposesBoundedSearchAcrossMajorVODSourceEcosystems() {
        List<String> urls = SourceDiscoveryGitHubSearchPolicy.searchUrls();
        assertEquals(4, urls.size());
        for (String url : urls) {
            assertTrue(url.startsWith("https://api.github.com/search/repositories?q="));
            assertTrue(url.contains("per_page=10"));
        }
        assertTrue(urls.get(0).contains("TVBox"));
        assertTrue(urls.get(1).contains("CatVod"));
        assertTrue(urls.get(2).contains("MacCMS"));
    }

    @Test public void parsesCandidatesAndPreservesDefaultBranch() {
        String json = "{\"items\":[{\"full_name\":\"owner/first\",\"default_branch\":\"release/v2\"}]}";
        List<SourceDiscoveryGitHubSearchPolicy.Candidate> result =
                SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);
        assertEquals(1, result.size());
        assertEquals("release/v2", result.get(0).defaultBranch);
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

    @Test public void rotatesRepositoryBatchAcrossTheWholeDeduplicatedPool() {
        ArrayList<SourceDiscoveryGitHubSearchPolicy.Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String json = "{\"items\":[{\"full_name\":\"owner/repo" + i
                    + "\",\"default_branch\":\"main\"}]}";
            candidates.addAll(SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json));
        }
        SourceDiscoveryGitHubSearchPolicy.Batch first =
                SourceDiscoveryGitHubSearchPolicy.selectBatch(candidates, "", 2);
        assertEquals("https://github.com/owner/repo0", first.candidates.get(0).repositoryUrl());
        assertEquals("https://github.com/owner/repo1", first.nextCursor);
        SourceDiscoveryGitHubSearchPolicy.Batch second =
                SourceDiscoveryGitHubSearchPolicy.selectBatch(candidates, first.nextCursor, 2);
        assertEquals("https://github.com/owner/repo2", second.candidates.get(0).repositoryUrl());
        assertEquals("https://github.com/owner/repo3", second.nextCursor);
        SourceDiscoveryGitHubSearchPolicy.Batch wrapped =
                SourceDiscoveryGitHubSearchPolicy.selectBatch(candidates, second.nextCursor, 2);
        assertEquals("https://github.com/owner/repo4", wrapped.candidates.get(0).repositoryUrl());
        assertEquals("https://github.com/owner/repo0", wrapped.candidates.get(1).repositoryUrl());
    }

    @Test public void malformedSearchResponseIsEmpty() {
        assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("not-json").isEmpty());
        assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("{}").isEmpty());
        assertTrue(SourceDiscoveryGitHubSearchPolicy.isSafeBranch("release/v2"));
        assertFalse(SourceDiscoveryGitHubSearchPolicy.isSafeBranch("../escape"));
    }
}
