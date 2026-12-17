package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodSpiderEpisodeParserTest {
    @Test public void retainsFirst64SpiderPlayLinesAndEpisodeIds() {
        String names = "线路0$$$线路1$$$线路2$$$线路3$$$线路4$$$线路5$$$线路6$$$线路7$$$线路8$$$线路9$$$线路10$$$线路11$$$线路12$$$线路13$$$线路14$$$线路15$$$线路16$$$线路17$$$线路18$$$线路19$$$线路20$$$线路21$$$线路22$$$线路23$$$线路24$$$线路25$$$线路26$$$线路27$$$线路28$$$线路29$$$线路30$$$线路31$$$线路32$$$线路33$$$线路34$$$线路35$$$线路36$$$线路37$$$线路38$$$线路39$$$线路40$$$线路41$$$线路42$$$线路43$$$线路44$$$线路45$$$线路46$$$线路47$$$线路48$$$线路49$$$线路50$$$线路51$$$线路52$$$线路53$$$线路54$$$线路55$$$线路56$$$线路57$$$线路58$$$线路59$$$线路60$$$线路61$$$线路62$$$线路63$$$线路64$$$线路65$$$线路66$$$线路67$$$线路68$$$线路69";
        String urls = "第01集$opaque-id-0$$$第01集$opaque-id-1$$$第01集$opaque-id-2$$$第01集$opaque-id-3$$$第01集$opaque-id-4$$$第01集$opaque-id-5$$$第01集$opaque-id-6$$$第01集$opaque-id-7$$$第01集$opaque-id-8$$$第01集$opaque-id-9$$$第01集$opaque-id-10$$$第01集$opaque-id-11$$$第01集$opaque-id-12$$$第01集$opaque-id-13$$$第01集$opaque-id-14$$$第01集$opaque-id-15$$$第01集$opaque-id-16$$$第01集$opaque-id-17$$$第01集$opaque-id-18$$$第01集$opaque-id-19$$$第01集$opaque-id-20$$$第01集$opaque-id-21$$$第01集$opaque-id-22$$$第01集$opaque-id-23$$$第01集$opaque-id-24$$$第01集$opaque-id-25$$$第01集$opaque-id-26$$$第01集$opaque-id-27$$$第01集$opaque-id-28$$$第01集$opaque-id-29$$$第01集$opaque-id-30$$$第01集$opaque-id-31$$$第01集$opaque-id-32$$$第01集$opaque-id-33$$$第01集$opaque-id-34$$$第01集$opaque-id-35$$$第01集$opaque-id-36$$$第01集$opaque-id-37$$$第01集$opaque-id-38$$$第01集$opaque-id-39$$$第01集$opaque-id-40$$$第01集$opaque-id-41$$$第01集$opaque-id-42$$$第01集$opaque-id-43$$$第01集$opaque-id-44$$$第01集$opaque-id-45$$$第01集$opaque-id-46$$$第01集$opaque-id-47$$$第01集$opaque-id-48$$$第01集$opaque-id-49$$$第01集$opaque-id-50$$$第01集$opaque-id-51$$$第01集$opaque-id-52$$$第01集$opaque-id-53$$$第01集$opaque-id-54$$$第01集$opaque-id-55$$$第01集$opaque-id-56$$$第01集$opaque-id-57$$$第01集$opaque-id-58$$$第01集$opaque-id-59$$$第01集$opaque-id-60$$$第01集$opaque-id-61$$$第01集$opaque-id-62$$$第01集$opaque-id-63$$$第01集$opaque-id-64$$$第01集$opaque-id-65$$$第01集$opaque-id-66$$$第01集$opaque-id-67$$$第01集$opaque-id-68$$$第01集$opaque-id-69";
        List<VodSpiderEpisodeParser.Line> lines = VodSpiderEpisodeParser.parse(names, urls);
        assertEquals(64, lines.size());
        assertEquals("线路0", lines.get(0).name);
        assertEquals("线路63", lines.get(63).name);
        assertEquals("opaque-id-0", lines.get(0).episodes.get(0).id);
        assertEquals("opaque-id-63", lines.get(63).episodes.get(0).id);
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
