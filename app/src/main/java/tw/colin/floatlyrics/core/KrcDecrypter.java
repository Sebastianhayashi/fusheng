package tw.colin.floatlyrics.core;

import java.nio.charset.Charset;
import java.util.Base64;

/** Kugou word-timed lyrics (KRC): base64 → "krc1" header → XOR with a fixed key → zlib. */
public final class KrcDecrypter {

    private static final int[] KEY = {0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
            0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69};

    private KrcDecrypter() {}

    /** Base64 "content" of Kugou's download API (fmt=krc) → KRC text, or null. */
    public static String decryptBase64(String b64) {
        if (b64 == null || b64.trim().isEmpty()) return null;
        try {
            return decrypt(Base64.getMimeDecoder().decode(b64.trim()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Raw .krc bytes (starting with "krc1") → KRC text, or null. */
    public static String decrypt(byte[] raw) {
        if (raw == null || raw.length <= 4) return null;
        byte[] d = new byte[raw.length - 4];
        for (int i = 0; i < d.length; i++) d[i] = (byte) (raw[i + 4] ^ KEY[i % KEY.length]);
        byte[] plain = QrcDecrypter.inflate(d);
        if (plain == null) return null;
        String s = new String(plain, Charset.forName("UTF-8"));
        return s.startsWith("﻿") ? s.substring(1) : s;
    }

    /** Test helper: the matching encryption. */
    static byte[] encrypt(byte[] compressed) {
        byte[] out = new byte[compressed.length + 4];
        out[0] = 'k';
        out[1] = 'r';
        out[2] = 'c';
        out[3] = '1';
        for (int i = 0; i < compressed.length; i++) out[i + 4] = (byte) (compressed[i] ^ KEY[i % KEY.length]);
        return out;
    }
}
