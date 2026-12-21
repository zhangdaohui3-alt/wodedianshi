package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class CmsVodXmlParserTest {
    @Test public void parsesXmlProviderCategoryIds() throws Exception {
        String xml = "<rss><class><ty id=\"3\">电影</ty><ty id=\"8\">电视剧</ty>"
                + "<ty id=\"3\">重复</ty></class><list/></rss>";
        java.util.List<CmsVodApiParser.Category> categories = CmsVodApiParser.parseCategories(xml);
        assertEquals(2, categories.size());
        assertEquals("3", categories.get(0).id);
        assertEquals("电影", categories.get(0).name);
        assertEquals("8", categories.get(1).id);
    }

    @Test public void parsesMacCmsXmlListMetadataAndPlaybackLines() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss><list page=\"2\" pagecount=\"8\" pagesize=\"20\" recordcount=\"151\">"
                + "<video><id>501</id><name>流浪地球2</name><pic>https://img.example/poster.jpg</pic>"
                + "<year>2023</year><note>HD</note><des>科幻电影</des><area>中国大陆</area><lang>国语</lang>"
                + "<dl><dd flag=\"线路一\">正片$https://media.example/a.m3u8#预告$https://media.example/b.m3u8</dd>"
                + "<dd flag=\"线路二\">正片$https://backup.example/a.m3u8</dd></dl></video>"
                + "</list></rss>";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(xml);
        assertEquals(2, page.page);
        assertEquals(8, page.pageCount);
        assertEquals(151, page.total);
        assertEquals(1, page.items.size());
        CmsVodApiParser.Item item = page.items.get(0);
        assertEquals("流浪地球2", item.title);
        assertEquals("2023", item.year);
        assertEquals("HD", item.remarks);
        assertEquals("科幻电影", item.synopsis);
        assertEquals("中国大陆", item.area);
        assertEquals("国语", item.language);
        assertEquals("线路一$$$线路二", item.playFrom);
        VodPlaybackSourceParser.Result playback = item.parsePlaybackSources();
        assertEquals(2, playback.sources.size());
        assertEquals(2, playback.sources.get(0).episodes.size());
    }

    @Test public void rejectsDoctypeAndExternalEntityPayloads() throws Exception {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE rss [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<rss><list><video><id>1</id><name>&xxe;</name></video></list></rss>";
        try {
            CmsVodApiParser.parse(xml);
            fail("DOCTYPE must be rejected");
        } catch (org.json.JSONException expected) {
            assertTrue(expected.getMessage().contains("XML"));
        }
    }

    @Test public void malformedXmlFailsClosed() throws Exception {
        try {
            CmsVodApiParser.parse("<rss><list><video></list></rss>");
            fail("Malformed XML must not become an empty successful page");
        } catch (org.json.JSONException expected) {
            assertTrue(expected.getMessage().contains("XML"));
        }
    }

    @Test public void xmlPageCountMetadataIsPreservedForPagination() throws Exception {
        String xml = "<rss><list page=\\"2\\" pagecount=\\"8\\" pagesize=\\"20\\" "
                + "recordcount=\\"151\\"><video><id>2</id><name>第二页</name></video>"
                + "</list></rss>";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(xml);
        assertTrue(page.pageCountDeclared);
        assertEquals(8, page.pageCount);
    }

    @Test public void xmlWithoutPageCountMetadataIsNotMarkedAuthoritative() throws Exception {
        String xml = "<rss><list><video><id>1</id><name>影片</name></video></list></rss>";
        CmsVodApiParser.Page page = CmsVodApiParser.parse(xml);
        assertFalse(page.pageCountDeclared);
    }

}
