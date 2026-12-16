package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodSpiderRoutePolicyTest {
    @Test public void groupsSameEpisodeAcrossSpiderLinesInProviderOrder() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二$$$线路三",
                "第01集$ep-a#第02集$ep-a2"
                        + "$$$第01集$ep-b#第02集$ep-b2"
                        + "$$$第01集$ep-c");
        List<VodSpiderRoutePolicy.Candidate> routes =
                VodSpiderRoutePolicy.candidatesForEpisode(lines, "第01集");
        assertEquals(3, routes.size());
        assertEquals("线路一", routes.get(0).lineName);
        assertEquals("ep-a", routes.get(0).episodeId);
        assertEquals("线路二", routes.get(1).lineName);
        assertEquals("ep-b", routes.get(1).episodeId);
        assertEquals("线路三", routes.get(2).lineName);
        assertEquals("ep-c", routes.get(2).episodeId);
    }

    @Test public void normalizesWhitespaceAndFullWidthPunctuation() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二",
                "第 01 集（上）$ep-a$$$第01集(上)$ep-b");
        assertEquals(2, VodSpiderRoutePolicy.candidatesForEpisode(lines, "第01集(上)").size());
    }


    @Test public void fallsBackToEpisodeOrdinalWhenLineLabelsDiffer() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二$$$线路三",
                "第01集$ep-a#第02集$ep-a2"
                        + "$$$正片$ep-b#第2集$ep-b2"
                        + "$$$第一集$ep-c#第二集$ep-c2");
        List<VodSpiderRoutePolicy.Candidate> routes =
                VodSpiderRoutePolicy.candidatesForEpisode(lines, "线路一", "第01集", 0);
        assertEquals(3, routes.size());
        assertEquals("ep-a", routes.get(0).episodeId);
        assertEquals("ep-b", routes.get(1).episodeId);
        assertEquals("ep-c", routes.get(2).episodeId);
    }

    @Test public void advancesAfterCurrentLineAndStopsWhenExhausted() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二$$$线路三",
                "正片$ep-a$$$正片$ep-b$$$正片$ep-c");
        List<VodSpiderRoutePolicy.Candidate> routes =
                VodSpiderRoutePolicy.candidatesForEpisode(lines, "正片");
        assertEquals(1, VodSpiderRoutePolicy.nextCandidateIndex(routes, "线路一", "ep-a"));
        assertEquals(2, VodSpiderRoutePolicy.nextCandidateIndex(routes, "线路二", "ep-b"));
        assertEquals(-1, VodSpiderRoutePolicy.nextCandidateIndex(routes, "线路三", "ep-c"));
    }

    @Test public void unknownCurrentLineStartsAtFirstCandidate() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二", "正片$ep-a$$$正片$ep-b");
        List<VodSpiderRoutePolicy.Candidate> routes =
                VodSpiderRoutePolicy.candidatesForEpisode(lines, "正片");
        assertEquals(0, VodSpiderRoutePolicy.nextCandidateIndex(routes, "未知线路", "unknown"));
    }

    @Test public void doesNotMixDifferentEpisodes() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路一$$$线路二", "第01集$ep-a#第02集$ep-a2"
                        + "$$$第01集$ep-b#第03集$ep-b3");
        assertEquals(2, VodSpiderRoutePolicy.candidatesForEpisode(lines, "第01集").size());
        assertEquals(1, VodSpiderRoutePolicy.candidatesForEpisode(lines, "第02集").size());
    }
}
