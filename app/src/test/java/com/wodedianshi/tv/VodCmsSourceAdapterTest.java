package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodCmsSourceAdapterTest {
    @Test public void buildsMacCmsSearchRequest() {
        assertEquals("https://cms.example/api.php/provide/vod?ac=videolist&wd=%E6%B5%81%E6%B5%AA%E5%9C%B0%E7%90%832&pg=2",
                VodCmsSourceAdapter.buildSearchUrl(
                        "https://cms.example/api.php/provide/vod/", "流浪地球2", 2));
    }

    @Test public void preservesAuthenticationQueryAndReplacesPagingFields() {
        assertEquals("https://cms.example/api.php?token=abc&ac=videolist&wd=hello+world&pg=1",
                VodCmsSourceAdapter.buildSearchUrl(
                        "https://cms.example/api.php?token=abc&ac=list&pg=9", "hello world", 0));
    }

    @Test public void encodesReservedCharactersAndClampsPageNumber() {
        assertEquals("https://cms.example/api.php?ac=videolist&wd=a%26b%3Dc+%2F+100%25&pg=1",
                VodCmsSourceAdapter.buildSearchUrl(
                        "https://cms.example/api.php", "a&b=c / 100%", -4));
    }

    @Test public void buildsProviderCategoryRequestWithoutGuessingIds() {
        assertEquals("https://cms.example/api.php?token=abc&ac=videolist&pg=2&t=17",
                VodCmsSourceAdapter.buildCategoryUrl(
                        "https://cms.example/api.php?token=abc&ac=list&pg=9", "17", 2));
    }

    @Test public void replacesAnExistingProviderCategoryParameter() {
        assertEquals("https://cms.example/api.php?token=abc&ac=videolist&pg=2&t=17",
                VodCmsSourceAdapter.buildCategoryUrl(
                        "https://cms.example/api.php?token=abc&t=old&pg=9", "17", 2));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMissingProviderCategoryId() {
        VodCmsSourceAdapter.buildCategoryUrl("https://cms.example/api.php", " ", 1);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyEndpoint() {
        VodCmsSourceAdapter.buildSearchUrl("", "movie", 1);
    }
    @Test public void buildsExplicitLaterPageRequestsForBoundedCatalogueSearch() {
        assertEquals("https://cms.example/api.php?ac=videolist&wd=movie&pg=3",
                VodCmsSourceAdapter.buildSearchUrl("https://cms.example/api.php", "movie", 3));
    }

    @Test public void buildsBrowseRequestWithoutEmptySearchKeyword() {
        assertEquals("https://cms.example/api.php?token=abc&ac=videolist&pg=2",
                VodCmsSourceAdapter.buildCatalogueUrl(
                        "https://cms.example/api.php?token=abc&wd=old&pg=9&ac=list", 2));
    }

    @Test public void buildsDetailRequestWithEncodedProviderIdAndPreservedToken() {
        assertEquals("https://cms.example/api.php?token=abc&ac=detail&ids=vod%2F123",
                VodCmsSourceAdapter.buildDetailUrl(
                        "https://cms.example/api.php?token=abc&ac=list&pg=9", "vod/123"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMissingDetailId() {
        VodCmsSourceAdapter.buildDetailUrl("https://cms.example/api.php", " ");
    }


}
