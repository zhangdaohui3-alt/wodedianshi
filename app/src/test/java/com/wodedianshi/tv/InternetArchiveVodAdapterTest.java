package com.wodedianshi.tv;

import org.junit.Test;

import java.util.ArrayList;

import static org.junit.Assert.*;

public class InternetArchiveVodAdapterTest {
    @Test public void buildsBoundedMovieOnlySearchRequest() {
        String url = InternetArchiveVodAdapter.buildSearchUrl("Metropolis", 999);
        assertTrue(url.startsWith("https://archive.org/advancedsearch.php?q="));
        assertTrue(url.contains("rows=40&page=250&output=json"));
        assertTrue(url.contains("mediatype%3Amovies"));
        try {
            InternetArchiveVodAdapter.buildSearchUrl(" ", 1);
            fail("empty query must be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void searchHitsAreMetadataOnlyUntilItemRightsAndFilesAreChecked() {
        String search = "{\"response\":{\"docs\":["
                + "{\"identifier\":\"movie_12345\",\"title\":\"Example Film\",\"year\":\"1930\"},"
                + "{\"identifier\":\"bad/id\",\"title\":\"Invalid ID\"},"
                + "{\"identifier\":\"tiny\",\"title\":\"Too Short\"}]}}";
        ArrayList<InternetArchiveVodAdapter.Candidate> hits =
                InternetArchiveVodAdapter.parseSearchResponse(search);
        assertEquals(1, hits.size());
        assertEquals("movie_12345", hits.get(0).identifier);
        assertFalse(hits.get(0).isPlayableCandidate());
    }

    @Test public void rejectsMalformedIdentifiersBeforeMetadataPromotion() {
        InternetArchiveVodAdapter.Candidate invalid =
                new InternetArchiveVodAdapter.Candidate("bad/id", "Invalid",
                        "", "https://archive.org/details/bad/id", "", "", "", "");
        String metadata = "{\\"metadata\\":{\\"mediatype\\":\\"movies\\","
                + "\\"licenseurl\\":\\"https://creativecommons.org/licenses/by/4.0/\\"},"
                + "\\"files\\":[{\\"name\\":\\"film.mp4\\","
                + "\\"source\\":\\"original\\",\\"format\\":\\"MPEG4\\"}]}";
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(metadata, invalid));
        assertFalse(InternetArchiveVodAdapter.isSafeIdentifier("bad/id"));
        assertFalse(InternetArchiveVodAdapter.isSafeIdentifier("tiny"));
        assertTrue(InternetArchiveVodAdapter.isSafeIdentifier("movie_12345"));
    }

    @Test public void acceptsOnlyAllowlistedLicenseAndOriginalVideoFile() {
        InternetArchiveVodAdapter.Candidate hit =
                new InternetArchiveVodAdapter.Candidate("movie_12345", "Example Film",
                        "1930", "https://archive.org/details/movie_12345",
                        "", "", "", "");
        String metadata = "{\"metadata\":{\"mediatype\":\"movies\","
                + "\"title\":\"Example Film\",\"year\":\"1930\","
                + "\"licenseurl\":\"https://creativecommons.org/publicdomain/mark/1.0/\","
                + "\"rights\":\"Public domain\"},\"files\":["
                + "{\"name\":\"poster.jpg\",\"source\":\"original\",\"format\":\"JPEG\"},"
                + "{\"name\":\"film.mp4\",\"source\":\"original\",\"format\":\"MPEG4\"}]}";
        InternetArchiveVodAdapter.Candidate candidate =
                InternetArchiveVodAdapter.parseItemMetadata(metadata, hit);
        assertNotNull(candidate);
        assertTrue(candidate.isPlayableCandidate());
        assertTrue(candidate.mediaUrl.endsWith("/film.mp4"));
        assertTrue(candidate.requiresHumanRightsReview);

        String missingSource = metadata.replace("\"source\":\"original\",", "");
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(missingSource, hit));
    }

    @Test public void rejectsUnlicensedNonMoviePrivateAndUnsupportedItems() {
        InternetArchiveVodAdapter.Candidate hit =
                new InternetArchiveVodAdapter.Candidate("movie_12345", "Example Film",
                        "", "https://archive.org/details/movie_12345", "", "", "", "");
        String noLicense = "{\"metadata\":{\"mediatype\":\"movies\"},"
                + "\"files\":[{\"name\":\"film.mp4\",\"format\":\"MPEG4\"}]}";
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(noLicense, hit));

        String nonMovie = "{\"metadata\":{\"mediatype\":\"audio\","
                + "\"licenseurl\":\"https://creativecommons.org/licenses/by/4.0/\"},"
                + "\"files\":[{\"name\":\"film.mp4\",\"format\":\"MPEG4\"}]}";
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(nonMovie, hit));

        String privateFile = "{\"metadata\":{\"mediatype\":\"movies\","
                + "\"licenseurl\":\"https://creativecommons.org/licenses/by/4.0/\"},"
                + "\"files\":[{\"name\":\"film.mp4\",\"format\":\"MPEG4\","
                + "\"private\":true}]}";
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(privateFile, hit));

        String htmlOnly = "{\"metadata\":{\"mediatype\":\"movies\","
                + "\"licenseurl\":\"https://creativecommons.org/licenses/by/4.0/\"},"
                + "\"files\":[{\"name\":\"index.html\",\"format\":\"HTML\"}]}";
        assertNull(InternetArchiveVodAdapter.parseItemMetadata(htmlOnly, hit));
    }

    @Test public void licenseAllowlistExcludesNonCommercialAndUnknownDeclarations() {
        assertTrue(InternetArchiveVodAdapter.isAllowlistedLicense(
                "https://creativecommons.org/licenses/by/4.0/"));
        assertTrue(InternetArchiveVodAdapter.isAllowlistedLicense(
                "https://creativecommons.org/licenses/by-sa/4.0/"));
        assertFalse(InternetArchiveVodAdapter.isAllowlistedLicense(
                "https://creativecommons.org/licenses/by-nc/4.0/"));
        assertFalse(InternetArchiveVodAdapter.isAllowlistedLicense(
                "http://creativecommons.org/licenses/by/4.0/"));
        assertFalse(InternetArchiveVodAdapter.isAllowlistedLicense(
                "https://example.com/license"));
    }
}
