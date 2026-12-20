package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderHtmlQueryTest {
    @Test public void extractsMultipleQueriesAndAllFieldValuesInDomOrder() throws Exception {
        String html = "<ul><li><a href='/a'>A <b>one</b></a><span>first</span><span>second</span></li>"
                + "<li><a>B</a></li></ul>";
        String plan = "{\"queries\":{\"items\":{\"selector\":\"li\",\"fields\":{"
                + "\"title\":{\"selector\":\"a\"},\"url\":{\"selector\":\"a\",\"attribute\":\"href\"},"
                + "\"tags\":{\"selector\":\"span\",\"all\":true}}}}}";
        org.json.JSONObject result = new org.json.JSONObject(VodSpiderHtmlQuery.query(html, plan));
        org.json.JSONArray rows = result.getJSONArray("items");
        assertEquals(2, rows.length());
        assertEquals("A one", rows.getJSONObject(0).getString("title"));
        assertEquals("/a", rows.getJSONObject(0).getString("url"));
        assertEquals(2, rows.getJSONObject(0).getJSONArray("tags").length());
        assertEquals(org.json.JSONObject.NULL, rows.getJSONObject(1).get("url"));
        assertEquals(0, rows.getJSONObject(1).getJSONArray("tags").length());
    }

    @Test public void enforcesRowAndPlanLimits() throws Exception {
        String html = "<i>1</i><i>2</i><i>3</i>";
        String plan = "{\"queries\":{\"items\":{\"selector\":\"i\",\"maxRows\":2,"
                + "\"fields\":{\"text\":{}}}}}";
        assertEquals(2, new org.json.JSONObject(VodSpiderHtmlQuery.query(html, plan))
                .getJSONArray("items").length());
        try {
            VodSpiderHtmlQuery.query(html, "{\"queries\":{\"items\":{\"selector\":\"i\","
                    + "\"fields\":{\"text\":{},\"bad\":{\"unknown\":true}}}}}");
            fail("unknown field options must fail");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void rejectsInvalidSelectorsBeforeReturningEmptyResults() throws Exception {
        try {
            VodSpiderHtmlQuery.query("<div></div>", "{\"queries\":{\"items\":{\"selector\":\"[\","
                    + "\"fields\":{\"text\":{}}}}}");
            fail("invalid CSS selector must fail");
        } catch (IllegalArgumentException expected) { }
    }
}
