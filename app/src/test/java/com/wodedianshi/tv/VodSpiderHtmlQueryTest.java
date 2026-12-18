package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderHtmlQueryTest {
    @Test public void extractsRowsAndMultipleFields() throws Exception {
        String html="<div class='item'><a href='/a'>Alpha <b>One</b></a><span class='tag'>HD</span></div>"+
                "<div class='item'><a href='/b'>Beta</a><span class='tag'>4K</span></div>";
        String plan="{\"queries\":{\"items\":{\"selector\":\".item\",\"fields\":{\"title\":{\"selector\":\"a\"},\"url\":{\"selector\":\"a\",\"attribute\":\"href\"},\"tags\":{\"selector\":\".tag\",\"all\":true}}}}}";
        String result=VodSpiderHtmlQuery.query(html,plan);
        assertTrue(result.contains("\"title\":\"Alpha One\""));
        assertTrue(result.contains("\"url\":\"/b\""));
        assertTrue(result.contains("\"tags\":[\"4K\"]"));
    }

    @Test public void enforcesInputAndPlanBounds() {
        try { VodSpiderHtmlQuery.query("<p>x</p>", "{\"queries\":{}}"); fail(); }
        catch (Exception expected) { assertTrue(expected.getMessage().contains("1..16")); }
        try { VodSpiderHtmlQuery.query(new String(new char[2*1024*1024+1]), "{\"queries\":{}}"); fail(); }
        catch (Exception expected) { assertTrue(expected.getMessage().contains("2 MiB")); }
    }

    @Test public void rejectsUnknownPlanKeys() {
        try { VodSpiderHtmlQuery.query("<p>x</p>", "{\"bad\":1,\"queries\":{}}"); fail(); }
        catch (Exception expected) { assertTrue(expected.getMessage().contains("Unknown HTML query option")); }
    }
}
