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

    @Test public void routeLabelKeepsExactEpisodeSuffixAcrossProviderHandoffs() {
        assertEquals("第01集（上）",
                VodEpisodeRoutePolicy.episodeNameFromRouteLabel(
                        "CMS · 来源甲 · 高清线路 · 第01集（上）"));
        assertEquals("第02集",
                VodEpisodeRoutePolicy.episodeNameFromRouteLabel(
                        "Spider · 来源乙 · 线路A · 第02集"));
        assertEquals("", VodEpisodeRoutePolicy.episodeNameFromRouteLabel("CMS · 来源甲"));
        assertEquals("", VodEpisodeRoutePolicy.episodeNameFromRouteLabel(null));
    }

    @Test public void sharedEpisodeIdentityNormalizationCollapsesEquivalentPunctuation() {
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第 01 集（上）"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集(上)"));
        assertEquals(VodEpisodeRoutePolicy.normalizeEpisodeName("第01集·上"),
                VodEpisodeRoutePolicy.normalizeEpisodeName("第01集_上"));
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
                        "provider:catvod:one", "episode:movie:123:1", "第1集", play,
                        java.util.Collections.singletonMap("Accept", "application/vnd.my-tv"));
        assertEquals(2, group.candidates.size());
        assertEquals("https://a.example/720.m3u8", group.candidates.get(0).url);
        assertEquals("https://a.example/1080.m3u8", group.candidates.get(1).url);
        assertEquals("provider:catvod:one", group.candidates.get(0).sourceId);
        assertEquals("episode:movie:123:1", group.candidates.get(1).episodeId);
        assertEquals("application/vnd.my-tv", group.candidates.get(0).requestHeaders.get("Accept"));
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


    @Test public void resolvedSpiderParserRouteEntersSharedPoolWithExactEpisodeIdentity() {
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("User-Agent", "Spider-UA");
        headers.put("Referer", "https://provider.example/watch");
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResult(
                        "provider:catvod:demo", "episode:film:9:2", "第2集",
                        "https://cdn.example/film-2.m3u8", headers);
        assertEquals("第2集", group.episodeName);
        assertEquals(1, group.candidates.size());
        VodEpisodeRoutePolicy.Candidate route = group.candidates.get(0);
        assertEquals("provider:catvod:demo", route.sourceId);
        assertEquals("episode:film:9:2", route.episodeId);
        assertEquals("https://cdn.example/film-2.m3u8", route.url);
        assertEquals("Spider-UA", route.requestHeaders.get("User-Agent"));
        assertEquals("https://provider.example/watch", route.requestHeaders.get("Referer"));
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(group.candidates, route.url));
    }



    @Test public void sameUrlAuthenticationFallbackAdvancesByActiveHeaderIdentity() throws Exception {
        String payload = "{\"data\":["
                + "{\"url\":\"https://cdn.example/shared.m3u8\",\"header\":{\"Authorization\":\"Bearer A\"}},"
                + "{\"url\":\"https://cdn.example/shared.m3u8\",\"header\":{\"Authorization\":\"Bearer B\"}}]}";
        List<VodSpiderParserResolver.Resolved> parsed =
                VodSpiderParserResolver.parseResponses(payload);
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResults(
                        "provider:auth", "episode:1", "第1集", parsed);
        java.util.Map<String, String> first = java.util.Collections.singletonMap(
                "Authorization", "Bearer A");
        java.util.Map<String, String> second = java.util.Collections.singletonMap(
                "Authorization", "Bearer B");
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(
                group.candidates, group.candidates.get(0).url, first));
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(
                group.candidates, group.candidates.get(1).url, second));
        // A stale/unknown credential must not fall back to the first URL variant.
        java.util.Map<String, String> unknown = java.util.Collections.singletonMap(
                "Authorization", "Bearer EXPIRED");
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(
                group.candidates, group.candidates.get(0).url, unknown));
    }

    @Test public void mergedHeadersSelectMostSpecificSameUrlRouteInsteadOfRetryingIt() {
        String url = "https://cdn.example/shared.m3u8";
        List<VodEpisodeRoutePolicy.Candidate> candidates = java.util.Arrays.asList(
                VodEpisodeRoutePolicy.Candidate.spiderQuality("provider", "episode", "第1集",
                        "UA default", url, 0,
                        java.util.Collections.singletonMap("User-Agent", "MyTV")),
                VodEpisodeRoutePolicy.Candidate.spiderQuality("provider", "episode", "第1集",
                        "Referer route", url, 1,
                        new java.util.LinkedHashMap<String, String>() {{
                            put("User-Agent", "MyTV");
                            put("Referer", "https://provider.example/");
                        }}),
                VodEpisodeRoutePolicy.Candidate.spiderQuality("provider", "episode", "第1集",
                        "Authorization route", url, 2,
                        new java.util.LinkedHashMap<String, String>() {{
                            put("User-Agent", "MyTV");
                            put("Referer", "https://provider.example/");
                            put("Authorization", "Bearer route-3");
                        }}));
        java.util.Map<String, String> mergedActiveHeaders = new java.util.LinkedHashMap<>();
        mergedActiveHeaders.put("User-Agent", "MyTV");
        mergedActiveHeaders.put("Referer", "https://provider.example/");
        mergedActiveHeaders.put("Authorization", "Bearer route-3");
        // The third route is active. Its merged headers also satisfy the first
        // and second routes as subsets; the most-specific match must win.
        assertEquals(-1, VodEpisodeRoutePolicy.nextCandidateIndex(
                candidates, url, mergedActiveHeaders));
        mergedActiveHeaders.remove("Authorization");
        assertEquals(2, VodEpisodeRoutePolicy.nextCandidateIndex(
                candidates, url, mergedActiveHeaders));
    }

    @Test public void spiderParserRoutesKeepProviderDefaultsAndReplaceRouteCredentials() {
        java.util.Map<String, String> base = new java.util.LinkedHashMap<>();
        base.put("User-Agent", "ProviderUA");
        base.put("Referer", "https://provider.example/");
        base.put("Authorization", "Bearer OLD");
        java.util.List<VodSpiderParserResolver.Resolved> resolved =
                java.util.Arrays.asList(
                        new VodSpiderParserResolver.Resolved("parser A",
                                "https://cdn.example/a.m3u8",
                                java.util.Collections.singletonMap("Authorization", "Bearer A")),
                        new VodSpiderParserResolver.Resolved("parser B",
                                "https://cdn.example/b.m3u8",
                                java.util.Collections.singletonMap("Authorization", "Bearer B")));
        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResults(
                        "provider", "episode", "第1集", resolved, base);
        assertEquals("ProviderUA", group.candidates.get(1).requestHeaders.get("User-Agent"));
        assertEquals("https://provider.example/",
                group.candidates.get(1).requestHeaders.get("Referer"));
        assertEquals("Bearer B", group.candidates.get(1).requestHeaders.get("Authorization"));
        java.util.Map<String, String> switched =
                VodEpisodeRoutePolicy.requestHeadersForCandidate(
                        group.candidates.get(0).requestHeaders, group.candidates.get(1));
        assertEquals("ProviderUA", switched.get("User-Agent"));
        assertEquals("Bearer B", switched.get("Authorization"));
    }

    @Test public void spiderRouteSwitchReplacesStaleCredentialsButCmsKeepsDefaults() {
        java.util.Map<String, String> oldHeaders = new java.util.LinkedHashMap<>();
        oldHeaders.put("User-Agent", "MyTV");
        oldHeaders.put("Authorization", "Bearer OLD");
        VodEpisodeRoutePolicy.Candidate spider =
                VodEpisodeRoutePolicy.Candidate.spiderQuality("provider", "episode", "第1集",
                        "next", "https://cdn.example/next.m3u8", 1,
                        java.util.Collections.singletonMap("Authorization", "Bearer NEW"));
        java.util.Map<String, String> switched =
                VodEpisodeRoutePolicy.requestHeadersForCandidate(oldHeaders, spider);
        assertEquals(1, switched.size());
        assertEquals("Bearer NEW", switched.get("Authorization"));
        assertFalse(switched.containsKey("User-Agent"));

        VodPlaybackSourceParser.Result parsed = VodPlaybackSourceParser.parse(
                "线路A", "第1集$https://cms.example/1.m3u8");
        VodEpisodeRoutePolicy.Candidate cms =
                VodEpisodeRoutePolicy.group(parsed).get(0).candidates.get(0);
        java.util.Map<String, String> cmsHeaders =
                VodEpisodeRoutePolicy.requestHeadersForCandidate(oldHeaders, cms);
        assertEquals("MyTV", cmsHeaders.get("User-Agent"));
        assertEquals("Bearer OLD", cmsHeaders.get("Authorization"));
    }

    @Test public void resolvedSpiderRoutesKeepSameUrlWhenAuthenticationHeadersDiffer() throws Exception {
        String payload = "{\"data\":["
                + "{\"url\":\"https://cdn.example/shared.m3u8\",\"header\":{\"Authorization\":\"Bearer A\"}},"
                + "{\"url\":\"https://cdn.example/shared.m3u8\",\"header\":{\"Authorization\":\"Bearer B\"}},"
                + "{\"url\":\"https://cdn.example/shared.m3u8\",\"header\":{\"authorization\":\"Bearer A\"}}]}";
        List<VodSpiderParserResolver.Resolved> parsed =
                VodSpiderParserResolver.parseResponses(payload);
        assertEquals(2, parsed.size());

        VodEpisodeRoutePolicy.RouteGroup group =
                VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResults(
                        "provider:catvod:auth", "episode:film:8:1", "第1集", parsed);
        assertEquals(2, group.candidates.size());
        assertEquals("Bearer A",
                group.candidates.get(0).requestHeaders.get("Authorization"));
        assertEquals("Bearer B",
                group.candidates.get(1).requestHeaders.get("Authorization"));
        assertEquals(1, VodEpisodeRoutePolicy.nextCandidateIndex(group.candidates,
                "https://cdn.example/shared.m3u8"));
    }

}