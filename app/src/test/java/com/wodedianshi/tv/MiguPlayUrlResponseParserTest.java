package com.wodedianshi.tv;

import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class MiguPlayUrlResponseParserTest {
    @Test public void extractsNumericProviderProgramId() throws Exception {
        assertEquals("608807420", MiguPlayUrlResponseParser.parseProgramId(
                "{\"code\":\"200\",\"body\":{\"title\":\"CCTV1综合\",\"pID\":\"608807420\"}}"));
    }

    @Test public void extractsTemporaryHttpsPlaybackUrl() throws Exception {
        String url = "https://cdn.example.miguvideo.com/live/index.m3u8?token=temporary";
        assertEquals(url, MiguPlayUrlResponseParser.parsePlaybackUrl(
                "{\"body\":{\"urlInfo\":{\"url\":\"" + url + "\"}}}"));
    }

    @Test public void rejectsMissingOrNonNumericProgramId() throws Exception {
        for (String json : new String[]{
                "{\"body\":{}}",
                "{\"body\":{\"pID\":\"CCTV1\"}}",
                "{\"data\":{\"pID\":\"608807420\"}}"
        }) {
            try {
                MiguPlayUrlResponseParser.parseProgramId(json);
                fail("invalid provider ID must be rejected");
            } catch (JSONException expected) {
                // Expected.
            }
        }
    }

    @Test public void rejectsInsecureOrMalformedPlaybackUrls() throws Exception {
        for (String url : new String[]{
                "http://cdn.example.com/live.m3u8",
                "javascript:alert(1)",
                "https://user:pass@cdn.example.com/live.m3u8",
                "https://cdn.example.com:8443/live.m3u8",
                "not-a-url"
        }) {
            String json = "{\"body\":{\"urlInfo\":{\"url\":\"" + url + "\"}}}";
            try {
                MiguPlayUrlResponseParser.parsePlaybackUrl(json);
                fail("unsafe URL must be rejected: " + url);
            } catch (JSONException expected) {
                // Expected.
            }
        }
    }

    @Test public void rejectsEmptyOrNonJsonResponses() throws Exception {
        try {
            MiguPlayUrlResponseParser.parseProgramId(" ");
            fail("empty response must fail");
        } catch (JSONException expected) {
            // Expected.
        }
    }
}
