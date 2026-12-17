package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodSpiderEpisodeParserTest {
    @Test public void retainsFirst128SpiderPlayLinesAndEpisodeIds() {
        StringBuilder names = new StringBuilder();
        StringBuilder urls = new StringBuilder();
        for (int i = 0; i < 140; i++) {
            if (i > 0) { names.append("$$$"); urls.append("$$$"); }
            names.append("线路").append(i);
            urls.append("第01集$opaque-id-").append(i);
        }
        List<VodSpiderEpisodeParser.Line> lines =
                VodSpiderEpisodeParser.parse(names.toString(), urls.toString());
        assertEquals(128, lines.size());
        assertEquals("线路0", lines.get(0).name);
        assertEquals("线路127", lines.get(127).name);
        assertEquals("opaque-id-0", lines.get(0).episodes.get(0).id);
        assertEquals("opaque-id-127", lines.get(127).episodes.get(0).id);
    }

    @Test public void preservesEpisodeIdentityAcrossMultipleLines() {
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(
                "线路A$$$线路B",
                "第01集$episode-a$$$第01集$episode-b");
        assertEquals(2, lines.size());
        assertEquals("episode-a", lines.get(0).episodes.get(0).id);
        assertEquals("episode-b", lines.get(1).episodes.get(0).id);
    }
}
