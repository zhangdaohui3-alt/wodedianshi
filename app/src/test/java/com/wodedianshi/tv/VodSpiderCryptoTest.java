package com.wodedianshi.tv;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
public class VodSpiderCryptoTest {
 @Test public void hashesMatchKnownVectors(){assertEquals("900150983cd24fb0d6963f7d28e17f72",VodSpiderCrypto.md5("abc"));assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",VodSpiderCrypto.sha256("abc"));}
 @Test public void randomUrlSafeIsBounded(){assertEquals("",VodSpiderCrypto.randomUrlSafe(0));assertEquals("",VodSpiderCrypto.randomUrlSafe(1025));assertTrue(VodSpiderCrypto.randomUrlSafe(24).matches("[A-Za-z0-9_-]+"));}
 @Test public void aesCbcRoundTrips(){String e=VodSpiderCrypto.aes("AES/CBC",true,"hello spider",false,"0123456789abcdef","abcdef0123456789",true);assertFalse(e.isEmpty());assertEquals("hello spider",VodSpiderCrypto.aes("AES/CBC",false,e,true,"0123456789abcdef","abcdef0123456789",false));}
 @Test public void aesGcmMatchesKnownVector(){assertEquals("58e2fccefa7e3061367f1d57a4e7455a",VodSpiderCrypto.aes("AES/GCM",true,"",false,"00000000000000000000000000000000","000000000000000000000000",false));}
}