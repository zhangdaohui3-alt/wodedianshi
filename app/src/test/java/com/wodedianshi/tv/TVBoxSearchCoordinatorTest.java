package com.wodedianshi.tv;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class TVBoxSearchCoordinatorTest {
    private TVBoxConfigParser.Site site(String key, String name) {
        String json = "{\"sites\":[{\"key\":\"" + key + "\",\"name\":\"" + name
                + "\",\"type\":1,\"api\":\"https://" + key + ".example/api\",\"searchable\":true}]}";
        return TVBoxConfigParser.parse(json).sites.get(0);
    }

    private TVBoxCmsResponseParser.Video video(String id, String title, String playUrl) {
        String json = "{\"list\":[{\"vod_id\":\"" + id + "\",\"vod_name\":\"" + title
                + "\",\"vod_play_from\":\"线路一\",\"vod_play_url\":\"" + playUrl + "\"}]}";
        return TVBoxCmsResponseParser.parseJson(json).videos.get(0);
    }

    @Test public void mergesSameTitleButRetainsIndependentSourceChoices() {
        TVBoxConfigParser.Site a = site("a", "来源甲");
        TVBoxConfigParser.Site b = site("b", "来源乙");
        ArrayList<TVBoxSearchCoordinator.Candidate> candidates = new ArrayList<>();
        candidates.add(new TVBoxSearchCoordinator.Candidate(a,
                video("1", "流浪地球 2", "正片$https://a.example/movie.m3u8")));
        candidates.add(new TVBoxSearchCoordinator.Candidate(b,
                video("88", "流浪地球2", "正片$https://b.example/movie.mp4")));
        java.util.List<TVBoxSearchCoordinator.Result> results =
                TVBoxSearchCoordinator.mergeCandidates(candidates);
        assertEquals(1, results.size());
        assertEquals("流浪地球 2", results.get(0).title);
        assertEquals(2, results.get(0).candidates.size());
        assertEquals("a", results.get(0).candidates.get(0).sourceKey);
        assertEquals("b", results.get(0).candidates.get(1).sourceKey);
    }

    @Test public void metadataOnlyResultsAreNeverExposedAndDuplicateSourceIdsCollapse() {
        TVBoxConfigParser.Site a = site("a", "来源甲");
        ArrayList<TVBoxSearchCoordinator.Candidate> candidates = new ArrayList<>();
        candidates.add(new TVBoxSearchCoordinator.Candidate(a,
                video("meta", "只有海报没有播放地址", "占位$meta:item-1")));
        candidates.add(new TVBoxSearchCoordinator.Candidate(a,
                video("2", "真实影片", "正片$https://a.example/2.m3u8")));
        candidates.add(new TVBoxSearchCoordinator.Candidate(a,
                video("2", "真实影片", "正片$https://a.example/2.m3u8")));
        java.util.List<TVBoxSearchCoordinator.Result> results =
                TVBoxSearchCoordinator.mergeCandidates(candidates);
        assertEquals(1, results.size());
        assertEquals("真实影片", results.get(0).title);
        assertEquals(1, results.get(0).candidates.size());
    }

    @Test public void titleNormalizationIgnoresWhitespaceAndPunctuation() {
        assertEquals(TVBoxSearchCoordinator.normalizeTitle("电影：测试！"),
                TVBoxSearchCoordinator.normalizeTitle("电影 测试"));
        assertEquals("", TVBoxSearchCoordinator.normalizeTitle("   "));
    }
}
