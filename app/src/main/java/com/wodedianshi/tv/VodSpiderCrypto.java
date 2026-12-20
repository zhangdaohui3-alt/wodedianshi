package com.wodedianshi.tv;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Small JCA implementation of CatVod's synchronous aesX/md5X helpers. */
public final class VodSpiderCrypto {
    private VodSpiderCrypto() {}

    public static String sha256X(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
        return hex(digest);
    }

    public static String md5X(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5")
                .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
        return hex(digest);
    }

    /**
     * aesX(mode, encrypt, data, dataBase64, keyHex, ivHex, outputBase64).
     * GCM uses a 128-bit tag appended to ciphertext; CBC uses PKCS5 padding.
     */
    public static String aesX(String mode, boolean encrypt, String data,
                              boolean dataBase64, String keyHex, String ivHex,
                              boolean outputBase64) throws Exception {
        String normalized = mode == null ? "" : mode.trim().toUpperCase(Locale.ROOT);
        final String transformation;
        if ("GCM".equals(normalized)) transformation = "AES/GCM/NoPadding";
        else if ("CBC".equals(normalized)) transformation = "AES/CBC/PKCS5Padding";
        else throw new IllegalArgumentException("aesX mode must be GCM or CBC");

        byte[] key = decodeHex(keyHex);
        byte[] iv = decodeHex(ivHex);
        byte[] input = dataBase64
                ? Base64.decode(data == null ? "" : data, Base64.DEFAULT)
                : decodeHex(data);
        if (key.length != 16 && key.length != 24 && key.length != 32)
            throw new IllegalArgumentException("AES key must be 16, 24 or 32 bytes");
        if ("GCM".equals(normalized) && iv.length != 12)
            throw new IllegalArgumentException("AES-GCM IV must be 12 bytes");
        if ("CBC".equals(normalized) && iv.length != 16)
            throw new IllegalArgumentException("AES-CBC IV must be 16 bytes");

        Cipher cipher = Cipher.getInstance(transformation);
        SecretKeySpec secret = new SecretKeySpec(key, "AES");
        if ("GCM".equals(normalized)) cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                secret, new GCMParameterSpec(128, iv));
        else cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                secret, new IvParameterSpec(iv));
        byte[] output = cipher.doFinal(input);
        return outputBase64 ? Base64.encodeToString(output, Base64.NO_WRAP) : hex(output);
    }

    private static byte[] decodeHex(String value) {
        if (value == null || (value.length() & 1) != 0)
            throw new IllegalArgumentException("hex value must have an even number of characters");
        byte[] result = new byte[value.length() / 2];
        for (int i = 0; i < result.length; i++) {
            int high = Character.digit(value.charAt(i * 2), 16);
            int low = Character.digit(value.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("invalid hexadecimal value");
            result[i] = (byte) ((high << 4) | low);
        }
        return result;
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}
