package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderCryptoTest {
    @Test public void md5MatchesKnownVector() throws Exception {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", VodSpiderCrypto.md5X("abc"));
    }

    @Test public void decryptsNistAesGcmVectorToBase64() throws Exception {
        String plain = VodSpiderCrypto.aesX("GCM", false,
                "0388dace60b6a392f328c2b971b2fe78ab6e47d42cec13bdf53a67b21257bddf",
                false, "00000000000000000000000000000000",
                "000000000000000000000000", true);
        assertEquals("AAAAAAAAAAAAAAAAAAAAAA==", plain);
    }

    @Test public void rejectsUnsupportedCipherMode() throws Exception {
        try {
            VodSpiderCrypto.aesX("ECB", false, "", false, "00000000000000000000000000000000",
                    "00000000000000000000000000000000", true);
            fail("unsupported cipher mode must fail");
        } catch (IllegalArgumentException expected) { }
    }
}
