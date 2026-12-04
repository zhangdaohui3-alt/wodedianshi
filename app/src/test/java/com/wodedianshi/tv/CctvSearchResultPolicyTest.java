package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class CctvSearchResultPolicyTest {
    @Test public void acceptsOfficialCctvVideoPagesOnly() {
        assertTrue(CctvSearchResultPolicy.isOfficialVideoPage(
                "https://tv.cctv.com/2026/01/01/VIDE1234567890.shtml"));
        assertTrue(CctvSearchResultPolicy.isOfficialVideoPage(
                "https://tv.cctv.cn/video/abc"));
        assertFalse(CctvSearchResultPolicy.isOfficialVideoPage(
                "https://example.com/VIDE1234567890.shtml"));
        assertFalse(CctvSearchResultPolicy.isOfficialVideoPage(
                "http://tv.cctv.com/VIDE1234567890.shtml"));
        assertFalse(CctvSearchResultPolicy.isOfficialVideoPage(
                "https://cctv.com.evil.example/VIDE1234567890.shtml"));
    }

    @Test public void extractsOnlyAValidCctvGuid() {
        assertEquals("0123456789abcdef0123456789abcdef",
                CctvSearchResultPolicy.guidFromHtml(
                        "var guid = \"0123456789abcdef0123456789abcdef\";"));
        assertEquals("", CctvSearchResultPolicy.guidFromHtml(
                "var guid = \"not-a-guid\";"));
        assertEquals("", CctvSearchResultPolicy.guidFromHtml(null));
    }

    @Test public void validatesDirectGuids() {
        assertTrue(CctvSearchResultPolicy.isGuid("0123456789abcdef0123456789ABCDEF"));
        assertFalse(CctvSearchResultPolicy.isGuid("VIDE1234"));
        assertFalse(CctvSearchResultPolicy.isGuid(null));
    }
}
