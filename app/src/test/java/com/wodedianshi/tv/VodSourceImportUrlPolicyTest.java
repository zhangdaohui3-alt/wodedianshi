package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSourceImportUrlPolicyTest {
    @Test public void fetchesOpaqueAndConventionalSingleConfigUrls() {
        assertTrue(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("https://short.example/r/abc123"));
        assertTrue(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("https://example.test/config.json"));
        assertTrue(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("http://example.test/c/"));
    }

    @Test public void keepsPlaylistsAndPastedBatchesOnDirectImportPath() {
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("https://example.test/live.m3u"));
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("https://example.test/live.m3u8"));
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig(
                "https://one.example/api\nhttps://two.example/api"));
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig(
                "https://one.example/api,https://two.example/api"));
    }

    @Test public void rejectsNonHttpAndCredentialBearingUrls() {
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("file:///sdcard/config.json"));
        assertFalse(VodSourceImportUrlPolicy.shouldFetchRemoteConfig("https://user:pass@example.test/config"));
    }
}
