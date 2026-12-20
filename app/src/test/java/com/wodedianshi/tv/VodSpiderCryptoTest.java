package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class VodSpiderCryptoTest {
    @Test public void md5MatchesKnownVector() throws Exception {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", VodSpiderCrypto.md5X("abc"));
    }

    @Test public void sha256MatchesKnownVector() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                VodSpiderCrypto.sha256X("abc"));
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
