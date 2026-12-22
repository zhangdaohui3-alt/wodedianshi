package com.wodedianshi.tv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class VodSearchPlanResolutionTest {
    @Test public void searchChipUsesResolutionQueriesAndDomesticSourceKeyword() {
        assertTrue(VodSearchPlan.is1080pCategory("搜索：1080P高清电影"));
        assertEquals("1080P", VodSearchPlan.sourceSearchKeyword(
                "搜索：1080P高清电影", "1080P高清电影"));

        List<String> queries = VodSearchPlan.archiveQueries("1080P高清电影", "中国");
        assertTrue(queries.get(0).contains("title:1080p"));
        assertTrue(queries.get(0).contains("1920x1080"));
        assertTrue(queries.get(0).contains("language:Chinese"));
        assertTrue(queries.get(1).contains("title:1080p"));
    }

    @Test public void ordinarySearchTermsAreUnchanged() {
        assertFalse(VodSearchPlan.is1080pCategory("搜索：流浪地球"));
        assertEquals("流浪地球", VodSearchPlan.sourceSearchKeyword(
                "搜索：流浪地球", "流浪地球"));
    }
}
