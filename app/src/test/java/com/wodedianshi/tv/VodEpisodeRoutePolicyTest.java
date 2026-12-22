package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodEpisodeRoutePolicyTest {
    @Test public void groupsSameEpisodeAcrossLinesInStableOrder() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B$$$线路C",
                "第01集$https://a.example/1.m3u8$$$第01集$https://b.example/1.m3u8"
                        + "$$$第02集$https://c.example/2.m3u8");
        List<VodEpisodeRoutePolicy.RouteGroup> groups = VodEpisodeRoutePolicy.group(parsed);
        assertEquals(2, groups.size());
        assertEquals("第01集", groups.get(0).episodeName);
        assertEquals(2, groups.get(0).candidates.size());
        assertEquals("线路A", groups.get(0).candidates.get(0).sourceName);
        assertEquals("线路B", groups.get(0).candidates.get(1).sourceName);
        assertEquals("第02集", groups.get(1).episodeName);
        assertEquals(1, groups.get(1).candidates.size());
    }

    @Test public void normalizesWhitespaceAndFullWidthPunctuationForEpisodeMatching() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第 01 集（上）$https://a.example/1.m3u8"
                        + "$$$第01集(上)$https://b.example/1.m3u8");
        List<VodEpisodeRoutePolicy.RouteGroup> groups = VodEpisodeRoutePolicy.group(parsed);
        assertEquals(1, groups.size());
        assertEquals(2, groups.get(0).candidates.size());
    }

    @Test public void removesDuplicateUrlsWithoutMergingDifferentEpisodes() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第01集$https://a.example/1.m3u8#第02集$https://a.example/1.m3u8"
                        + "$$$第01集$https://a.example/1.m3u8");
        List<VodEpisodeRoutePolicy.RouteGroup> groups = VodEpisodeRoutePolicy.group(parsed);
        assertEquals(2, groups.size());
        assertEquals(1, groups.get(0).candidates.size());
        assertEquals(1, groups.get(1).candidates.size());
    }

    @Test public void deduplicatesHostCaseAndDefaultPortButPreservesPathCase() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B$$$线路C",
                "第01集$https://MEDIA.example:443/Film.m3u8?token=AbC"
                        + "$$$第01集$https://media.example/Film.m3u8?token=AbC"
                        + "$$$第01集$https://media.example/film.m3u8?token=AbC");
        List<VodEpisodeRoutePolicy.RouteGroup> groups = VodEpisodeRoutePolicy.group(parsed);
        assertEquals(1, groups.size());
        assertEquals(2, groups.get(0).candidates.size());
    }

    @Test public void nextRouteMatchesEquivalentHostAndDefaultPort() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第01集$https://MEDIA.example:443/Film.m3u8"
                        + "$$$第01集$https://media.example/Film.m3u8");
        List<VodEpisodeRoutePolicy.Candidate> candidates =
                VodEpisodeRoutePolicy.group(parsed).get(0).candidates;
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://media.example/Film.m3u8"));
    }

    @Test public void findsOnlyExactEpisodeAcrossProviderLines() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第 01 集$https://a.example/1.m3u8"
                        + "$$$第02集$https://b.example/2.m3u8");
        assertNotNull(VodEpisodeRoutePolicy.findExactEpisode(parsed, "第01集"));
        assertNull(VodEpisodeRoutePolicy.findExactEpisode(parsed, "第03集"));
        assertNull(VodEpisodeRoutePolicy.findExactEpisode(parsed, ""));
    }

    @Test public void spiderAndCmsEpisodeNormalizationTreatsWhitespaceAndPunctuationConsistently() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第 01 集（上）$https://a.example/1.m3u8"
                        + "$$$第01集(上)$https://b.example/1.m3u8");
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.findExactEpisode(parsed, "第01集（上）");
        assertNotNull(group);
        assertEquals(2, group.candidates.size());
    }

    @Test public void sharedEpisodeIdentityNormalizationCollapsesEquivalentPunctuation() {
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第 01 集（上）"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集(上)"));
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集·上"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集_上"));
    }

    @Test public void matchesEpisodeLabelsWithDifferentNumericZeroPadding() {
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第1集"));
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("S01E003"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("S1E3"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第10集"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第1集"));

        String lineSeparator = "$" + "$" + "$";
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "来源A" + lineSeparator + "来源B",
                "第01集$https://a.example/1.m3u8" + lineSeparator
                        + "第1集$https://b.example/1.m3u8");
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.findExactEpisode(parsed, "第001集");
        assertNotNull(group);
        assertEquals(2, group.candidates.size());
    }

    @Test public void matchesEquivalentExplicitEpisodeOrdinalFormatsAcrossProviders() {
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("EP1"));
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("01"));
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("S01E003"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第1季第3集"));

        String separator = "$" + "$" + "$";
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "来源A" + separator + "来源B" + separator + "来源C",
                "第01集$https://a.example/1.m3u8" + separator
                        + "EP1$https://b.example/1.m3u8" + separator
                        + "第02集$https://c.example/2.m3u8");
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.findExactEpisode(parsed, "01");
        assertNotNull(group);
        assertEquals(2, group.candidates.size());
    }

    @Test public void ordinalMatchingKeepsSeasonAndSplitEpisodeIdentityStrict() {
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("S01E003"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第1季第3集"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("S01E003"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("S02E003"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集（上）"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集（上）"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集（下）"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第10集"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第1集"));
        assertNotEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("2024"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第24集"));
    }

    @Test public void nullOrEmptyInputReturnsNoGroups() {
        assertTrue(VodEpisodeRoutePolicy.group(null).isEmpty());
        assertTrue(VodEpisodeRoutePolicy.group(
                VodPlaybackSourceParser.parse("", "")).isEmpty());
    }

    @Test public void advancesRoutesOnceAndReportsExhaustion() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B$$$线路C",
                "第01集$https://a.example/1.m3u8$$$第01集$https://b.example/1.m3u8"
                        + "$$$第01集$https://c.example/1.m3u8");
        List<VodEpisodeRoutePolicy.Candidate> candidates =
                VodEpisodeRoutePolicy.group(parsed).get(0).candidates;
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://a.example/1.m3u8"));
        assertEquals(2, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://b.example/1.m3u8"));
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://c.example/1.m3u8"));
    }

    @Test public void unknownCurrentRouteStartsAtFirstCandidate() {
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A$$$线路B",
                "第01集$https://a.example/1.m3u8$$$第01集$https://b.example/1.m3u8");
        List<VodEpisodeRoutePolicy.Candidate> candidates =
                VodEpisodeRoutePolicy.group(parsed).get(0).candidates;
        assertEquals(0, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://unknown.example/1.m3u8"));
    }

    @Test public void retainsAndAdvancesAll128SameEpisodeRoutes() {
        StringBuilder names = new StringBuilder();
        StringBuilder urls = new StringBuilder();
        for (int i = 0; i < 140; i++) {
            if (i > 0) { names.append("$$$"); urls.append("$$$"); }
            names.append("线路").append(i);
            urls.append("第01集$https://route").append(i).append(".example/video.m3u8");
        }
        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                names.toString(), urls.toString());
        List<VodEpisodeRoutePolicy.Candidate> candidates =
                VodEpisodeRoutePolicy.findExactEpisode(parsed, "第 01 集").candidates;
        assertEquals(128, candidates.size());
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                candidates.get(0).url));
        assertEquals(127, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                candidates.get(126).url));
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                candidates.get(127).url));
    }

    @Test public void SpiderQualityCandidatesAdvanceInProviderOrderForAutomaticFailover() {
        List<VodEpisodeRoutePolicy.Candidate> candidates = java.util.Arrays.asList(
                VodEpisodeRoutePolicy.Candidate.spiderQuality("1080P",
                        "https://a.example/1080.m3u8", 0),
                VodEpisodeRoutePolicy.Candidate.spiderQuality("720P",
                        "https://a.example/720.m3u8", 1),
                VodEpisodeRoutePolicy.Candidate.spiderQuality("480P",
                        "https://a.example/480.m3u8", 2));
        assertEquals("Spider · 720P", candidates.get(1).sourceName);
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://a.example/1080.m3u8"));
        assertEquals(2, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://a.example/720.m3u8"));
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(candidates,
                "https://a.example/480.m3u8"));
    }


    @Test public void spiderPlayerContentHandoffRetainsIdentityHeadersAndAllQualityRoutes() throws Exception {
        VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                "{\"url\":{\"position\":1,\"values\":["
                        + "{\"n\":\"1080P\",\"v\":\"https://a.example/1080.m3u8\"},"
                        + "{\"n\":\"720P\",\"v\":\"https://a.example/720.m3u8\"}]},"
                        + "\"header\":{\"User-Agent\":\"MyTV\",\"Referer\":\"https://site.example/\"}}");
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.Candidate.spiderPlayResult(
                        "provider:catvod:one", "episode:movie:123:1", "第1集", play);
        assertEquals(2, group.candidates.size());
        assertEquals("https://a.example/720.m3u8", group.candidates.get(0).url);
        assertEquals("https://a.example/1080.m3u8", group.candidates.get(1).url);
        assertEquals("provider:catvod:one", group.candidates.get(0).sourceId);
        assertEquals("episode:movie:123:1", group.candidates.get(1).episodeId);
        assertEquals("MyTV", group.candidates.get(0).requestHeaders.get("User-Agent"));
        assertEquals("https://site.example/",
                group.candidates.get(0).requestHeaders.get("Referer"));
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(group.candidates,
                "https://a.example/720.m3u8"));
    }

    @Test public void spiderQualityFallbackRetainsProviderEpisodeAndImmutableHeaders() {
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Referer", "https://provider.example/");
        VodEpisodeRoutePolicy.Candidate route =
                VodEpisodeRoutePolicy.Candidate.spiderQuality("provider:one", "episode:42",
                        "第42集", "720P", "https://media.example/720.m3u8", 1, headers);
        headers.put("Referer", "https://mutated.example/");
        assertEquals("provider:one", route.sourceId);
        assertEquals("episode:42", route.episodeId);
        assertEquals("第42集", route.episodeName);
        assertEquals("https://provider.example/", route.requestHeaders.get("Referer"));
        try {
            route.requestHeaders.put("Cookie", "not-allowed");
            fail("request headers must be immutable");
        } catch (UnsupportedOperationException expected) { }
    }

    @Test public void spiderParserPageIsNotMistakenForPlayableRoute() throws Exception {
        VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(
                "{\"parse\":1,\"jx\":\"https://parser.example/?url=\","
                        + "\"url\":\"https://vip.example/watch/1\"}");
        assertEquals(VodSpiderProtocol.PlayKind.NEEDS_PARSER, play.kind);
        try {
            VodEpisodeRoutePolicy.Candidate.spiderPlayResult(
                    "provider", "episode", "第1集", play);
            fail("parser page must not enter playable route pool");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void spiderProxyHandoffKeepsEpisodeIdentityAndHeaders() {
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Cookie", "session=abc");
        VodEpisodeRoutePolicy.Candidate route =
                VodEpisodeRoutePolicy.Candidate.spiderProxy("provider", "episode-9", "第9集",
                        "http://127.0.0.1:19090/vod/opaque", headers);
        headers.put("Cookie", "mutated");
        assertEquals("provider", route.sourceId);
        assertEquals("episode-9", route.episodeId);
        assertEquals("session=abc", route.requestHeaders.get("Cookie"));
    }

    @Test public void SpiderQualityCandidateRejectsInvalidRouteAndIndex() {
        try {
            VodEpisodeRoutePolicy.Candidate.spiderQuality("bad", "javascript:alert(1)", 0);
            fail("expected invalid URL rejection");
        } catch (IllegalArgumentException expected) { }
        try {
            VodEpisodeRoutePolicy.Candidate.spiderQuality("bad", "https://a.example/v.m3u8", -1);
            fail("expected invalid index rejection");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void crossSourceAlternativesOnlyAdvanceForwardAfterSelectedProvider() {
        List<String> providers = java.util.Arrays.asList("A", "B", "C", "D");
        assertEquals(java.util.Arrays.asList("C", "D"),
                VodSourceAlternativePolicy.after(providers, 1));
        assertEquals(java.util.Collections.singletonList("D"),
                VodSourceAlternativePolicy.after(providers, 2));
        assertTrue(VodSourceAlternativePolicy.after(providers, 3).isEmpty());
    }

    @Test public void crossSourceAlternativePolicyHandlesInvalidSelectionAndNullEntries() {
        List<String> providers = java.util.Arrays.asList("A", null, "C");
        assertEquals(java.util.Collections.singletonList("C"),
                VodSourceAlternativePolicy.after(providers, 0));
        assertTrue(VodSourceAlternativePolicy.after(providers, -1).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(providers, 3).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(null, 0).isEmpty());
    }

}
