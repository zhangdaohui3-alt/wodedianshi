package com.wodedianshi.tv;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Regression tests for exact saved-route scope recovery during Migu refresh. */
@RunWith(RobolectricTestRunner.class)
public class SourceUpdateWorkerReplayMetadataTest {
    @Test public void restoresChinaScopeOnlyForTheExactPersistedSourceUrl() throws Exception {
        String migu = "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=923287211";
        String ordinary = "https://example.com/live.m3u8";
        JSONObject channel = new JSONObject(
                "{\"sourceScopes\":[\"china\"],"
                + "\"backupSourceScopes\":["
                + "{\"url\":\"" + migu + "\",\"scopes\":[\"china\"]},"
                + "{\"url\":\"" + ordinary + "\",\"scopes\":[\"global\"]}]}");

        assertEquals("china", SourceUpdateWorker.savedSourceScopeForUrl(channel, migu));
        assertEquals("", SourceUpdateWorker.savedSourceScopeForUrl(channel, ordinary));
        assertEquals("", SourceUpdateWorker.savedSourceScopeForUrl(channel,
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=000000000"));
    }

    @Test public void doesNotInferChinaScopeFromChannelWideScopeAlone() throws Exception {
        JSONObject channel = new JSONObject(
                "{\"sourceScopes\":[\"china\"],\"backupSourceScopes\":[]}");
        assertEquals("", SourceUpdateWorker.savedSourceScopeForUrl(channel,
                "https://gslbmgsplive.miguvideo.com/live.m3u8?ProgramID=923287211"));
    }
}
