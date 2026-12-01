package com.wodedianshi.tv;

import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class InternetArchiveCatalogProviderTest {
    @Test public void uploaderPublicDomainTextIsOnlyAClaim() {
        assertEquals(InternetArchiveCatalogProvider.RightsStatus.RIGHTS_CLAIMED_PUBLIC,
                InternetArchiveCatalogProvider.classifyRights("This film is public domain", "", false));
    }

    @Test public void recognizedCreativeCommonsLicenseIsRetainedAsDeclaredEvidence() {
        assertEquals(InternetArchiveCatalogProvider.RightsStatus.LICENSE_DECLARED,
                InternetArchiveCatalogProvider.classifyRights("", 
                        "https://creativecommons.org/licenses/by/4.0/", false));
    }

    @Test public void restrictedAlwaysOverridesPublicDomainClaim() {
        assertEquals(InternetArchiveCatalogProvider.RightsStatus.RESTRICTED,
                InternetArchiveCatalogProvider.classifyRights("public domain", "", true));
    }

    @Test public void missingRightsAreUnknownNotFreelyLicensed() {
        assertEquals(InternetArchiveCatalogProvider.RightsStatus.RIGHTS_UNKNOWN,
                InternetArchiveCatalogProvider.classifyRights("", "", false));
    }

    @Test public void choosesOnlyExplicitVideoCandidatesAndEncodesFilename() throws Exception {
        JSONArray files = new JSONArray()
                .put(new JSONObject().put("name", "movie_meta.xml").put("format", "Metadata"))
                .put(new JSONObject().put("name", "poster.jpg").put("format", "JPEG"))
                .put(new JSONObject().put("name", "Film Name (HD).mp4")
                        .put("format", "MPEG4").put("size", "12345"))
                .put(new JSONObject().put("name", "private.mp4")
                        .put("format", "MPEG4").put("private", "true"));
        List<InternetArchiveCatalogProvider.PlaybackCandidate> candidates =
                InternetArchiveCatalogProvider.selectPlaybackCandidates("classic-film", files);
        assertEquals(1, candidates.size());
        assertEquals("Film Name (HD).mp4", candidates.get(0).fileName);
        assertEquals(12345L, candidates.get(0).sizeBytes);
        assertTrue(candidates.get(0).url.contains("Film%20Name%20%28HD%29.mp4"));
    }

    @Test public void searchHitAcceptsSparseMetadataWithoutInventingFields() throws Exception {
        InternetArchiveCatalogProvider.SearchHit hit =
                new InternetArchiveCatalogProvider.SearchHit(
                        new JSONObject().put("identifier", "film-123").put("title", "Film"));
        assertEquals("film-123", hit.identifier);
        assertEquals("Film", hit.title);
        assertEquals("", hit.licenseUrl);
    }
    @Test public void adapterUsesSharedSearchPlanAndSupportsIndependentQueries() {
        String first = InternetArchiveCatalogProvider.plannedExpression("霸王别姬", "中国", 0);
        String fallback = InternetArchiveCatalogProvider.plannedExpression("霸王别姬", "中国", 1);
        assertTrue(first.startsWith("mediatype:movies AND"));
        assertTrue(first.contains("language:Chinese"));
        assertTrue(fallback.startsWith("mediatype:movies AND"));
        assertFalse(fallback.contains("language:Chinese"));
        assertEquals("", InternetArchiveCatalogProvider.plannedExpression("霸王别姬", "中国", 99));
    }

    @Test public void blankSearchDoesNotCreateAnUnboundedArchiveQuery() {
        assertEquals("", InternetArchiveCatalogProvider.plannedExpression("   ", "全部", 0));
    }

}
