package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class TVBoxCmsRequestBuilderTest {
    @Test public void buildsListAndSearchRequests() {
        assertEquals("https://cms.example/api.php?ac=list&pg=2",
                TVBoxCmsRequestBuilder.listUrl("https://cms.example/api.php", 2));
        assertEquals("https://cms.example/api.php?ac=videolist&wd=%E4%B8%AD%E5%9B%BD%E7%94%B5%E5%BD%B1&pg=3",
                TVBoxCmsRequestBuilder.searchUrl("https://cms.example/api.php", "中国电影", 3));
    }

    @Test public void preservesExistingQueryAndFragmentWithoutDuplicatingKeys() {
        assertEquals("https://cms.example/api.php?token=a%2Fb&ac=list&pg=1#section",
                TVBoxCmsRequestBuilder.listUrl("https://cms.example/api.php?token=a%2Fb#section", 0));
        assertEquals("https://cms.example/api.php?ac=custom&wd=existing&pg=4",
                TVBoxCmsRequestBuilder.searchUrl("https://cms.example/api.php?ac=custom&wd=existing",
                        "ignored", 4));
    }

    @Test public void rejectsInvalidEndpointAndEmptySearch() {
        try {
            TVBoxCmsRequestBuilder.listUrl("file:///tmp/api", 1);
            fail("expected invalid endpoint");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("invalid"));
        }
        try {
            TVBoxCmsRequestBuilder.searchUrl("https://cms.example/api", "  ", 1);
            fail("expected empty keyword");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("keyword"));
        }
    }
}
