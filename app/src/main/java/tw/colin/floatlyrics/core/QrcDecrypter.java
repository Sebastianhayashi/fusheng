package tw.colin.floatlyrics.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Decrypts QQ Music's word-timed lyrics (QRC): hex text → QQ's own Triple-DES variant → zlib.
 * The DES code is a Java port of DESHelper.cs from Lyricify Lyrics Helper
 * (https://github.com/WXRIW/Lyricify-Lyrics-Helper, Apache License 2.0), itself a port of a
 * C DES implementation; QQ's variant reads key / block bits in its own byte order (BITNUM).
 */
public final class QrcDecrypter {

    private static final byte[] KEY = ascii("!@#)(*$%123ZXC!@!@#)(NHL");
    static final int ENCRYPT = 1, DECRYPT = 0;

    private QrcDecrypter() {}

    /** Hex-encoded encrypted QRC → decrypted text (an XML document or plain QRC), or null. */
    public static String decrypt(String hex) {
        if (hex == null) return null;
        String h = hex.trim();
        if (h.length() < 16 || (h.length() & 1) != 0) return null;
        byte[] enc = new byte[h.length() / 2];
        for (int i = 0; i < enc.length; i++) {
            int hi = Character.digit(h.charAt(2 * i), 16), lo = Character.digit(h.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            enc[i] = (byte) ((hi << 4) | lo);
        }
        return decryptBytes(enc, 0);
    }

    /** Decrypts raw bytes starting at off (the length after off must be a multiple of 8). */
    static String decryptBytes(byte[] enc, int off) {
        int n = enc.length - off;
        if (n <= 0 || n % 8 != 0) return null;
        byte[][][] schedule = newSchedule();
        tripleDesKeySetup(KEY, schedule, DECRYPT);
        byte[] data = new byte[n];
        byte[] out = new byte[8];
        for (int i = 0; i < n; i += 8) {
            tripleDesCrypt(enc, off + i, out, schedule);
            System.arraycopy(out, 0, data, i, 8);
        }
        byte[] plain = inflate(data);
        if (plain == null) return null;
        int start = plain.length >= 3 && (plain[0] & 0xFF) == 0xEF && (plain[1] & 0xFF) == 0xBB
                && (plain[2] & 0xFF) == 0xBF ? 3 : 0;
        return new String(plain, start, plain.length - start, Charset.forName("UTF-8"));
    }

    /** Test helper: the matching encryption (deflate first). */
    static byte[] encrypt(byte[] compressed) {
        int n = (compressed.length + 7) / 8 * 8;
        byte[] in = new byte[n];
        System.arraycopy(compressed, 0, in, 0, compressed.length);
        byte[][][] schedule = newSchedule();
        tripleDesKeySetup(KEY, schedule, ENCRYPT);
        byte[] out = new byte[n];
        byte[] block = new byte[8];
        for (int i = 0; i < n; i += 8) {
            tripleDesCrypt(in, i, block, schedule);
            System.arraycopy(block, 0, out, i, 8);
        }
        return out;
    }

    static byte[] inflate(byte[] data) {
        Inflater inf = new Inflater();
        try {
            inf.setInput(data);
            ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length * 4);
            byte[] buf = new byte[8192];
            while (!inf.finished()) {
                int k = inf.inflate(buf);
                if (k == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                }
                bos.write(buf, 0, k);
                if (bos.size() > 4 << 20) return null;
            }
            return bos.size() == 0 ? null : bos.toByteArray();
        } catch (DataFormatException e) {
            return null;
        } finally {
            inf.end();
        }
    }

    private static byte[] ascii(String s) {
        byte[] b = new byte[s.length()];
        for (int i = 0; i < b.length; i++) b[i] = (byte) s.charAt(i);
        return b;
    }

    private static byte[][][] newSchedule() {
        byte[][][] s = new byte[3][16][6];
        return s;
    }

    // ================================================================== DES (QQ variant)

    private static int bitnum(byte[] a, int off, int b, int c) {
        return (((a[off + (b / 32) * 4 + 3 - (b % 32) / 8] & 0xFF) >>> (7 - (b % 8))) & 0x01) << c;
    }

    private static int bitnumIntR(int a, int b, int c) {
        return ((a >>> (31 - b)) & 0x00000001) << c;
    }

    private static int bitnumIntL(int a, int b, int c) {
        return ((a << b) & 0x80000000) >>> c;
    }

    private static int sboxBit(int a) {
        return (a & 0x20) | ((a & 0x1f) >> 1) | ((a & 0x01) << 4);
    }

    private static final int[] SBOX1 = {
            14, 4, 13, 1, 2, 15, 11, 8, 3, 10, 6, 12, 5, 9, 0, 7,
            0, 15, 7, 4, 14, 2, 13, 1, 10, 6, 12, 11, 9, 5, 3, 8,
            4, 1, 14, 8, 13, 6, 2, 11, 15, 12, 9, 7, 3, 10, 5, 0,
            15, 12, 8, 2, 4, 9, 1, 7, 5, 11, 3, 14, 10, 0, 6, 13};
    private static final int[] SBOX2 = {
            15, 1, 8, 14, 6, 11, 3, 4, 9, 7, 2, 13, 12, 0, 5, 10,
            3, 13, 4, 7, 15, 2, 8, 15, 12, 0, 1, 10, 6, 9, 11, 5,
            0, 14, 7, 11, 10, 4, 13, 1, 5, 8, 12, 6, 9, 3, 2, 15,
            13, 8, 10, 1, 3, 15, 4, 2, 11, 6, 7, 12, 0, 5, 14, 9};
    private static final int[] SBOX3 = {
            10, 0, 9, 14, 6, 3, 15, 5, 1, 13, 12, 7, 11, 4, 2, 8,
            13, 7, 0, 9, 3, 4, 6, 10, 2, 8, 5, 14, 12, 11, 15, 1,
            13, 6, 4, 9, 8, 15, 3, 0, 11, 1, 2, 12, 5, 10, 14, 7,
            1, 10, 13, 0, 6, 9, 8, 7, 4, 15, 14, 3, 11, 5, 2, 12};
    private static final int[] SBOX4 = {
            7, 13, 14, 3, 0, 6, 9, 10, 1, 2, 8, 5, 11, 12, 4, 15,
            13, 8, 11, 5, 6, 15, 0, 3, 4, 7, 2, 12, 1, 10, 14, 9,
            10, 6, 9, 0, 12, 11, 7, 13, 15, 1, 3, 14, 5, 2, 8, 4,
            3, 15, 0, 6, 10, 10, 13, 8, 9, 4, 5, 11, 12, 7, 2, 14};
    private static final int[] SBOX5 = {
            2, 12, 4, 1, 7, 10, 11, 6, 8, 5, 3, 15, 13, 0, 14, 9,
            14, 11, 2, 12, 4, 7, 13, 1, 5, 0, 15, 10, 3, 9, 8, 6,
            4, 2, 1, 11, 10, 13, 7, 8, 15, 9, 12, 5, 6, 3, 0, 14,
            11, 8, 12, 7, 1, 14, 2, 13, 6, 15, 0, 9, 10, 4, 5, 3};
    private static final int[] SBOX6 = {
            12, 1, 10, 15, 9, 2, 6, 8, 0, 13, 3, 4, 14, 7, 5, 11,
            10, 15, 4, 2, 7, 12, 9, 5, 6, 1, 13, 14, 0, 11, 3, 8,
            9, 14, 15, 5, 2, 8, 12, 3, 7, 0, 4, 10, 1, 13, 11, 6,
            4, 3, 2, 12, 9, 5, 15, 10, 11, 14, 1, 7, 6, 0, 8, 13};
    private static final int[] SBOX7 = {
            4, 11, 2, 14, 15, 0, 8, 13, 3, 12, 9, 7, 5, 10, 6, 1,
            13, 0, 11, 7, 4, 9, 1, 10, 14, 3, 5, 12, 2, 15, 8, 6,
            1, 4, 11, 13, 12, 3, 7, 14, 10, 15, 6, 8, 0, 5, 9, 2,
            6, 11, 13, 8, 1, 4, 10, 7, 9, 5, 0, 15, 14, 2, 3, 12};
    private static final int[] SBOX8 = {
            13, 2, 8, 4, 6, 15, 11, 1, 10, 9, 3, 14, 5, 0, 12, 7,
            1, 15, 13, 8, 10, 3, 7, 4, 12, 5, 6, 11, 0, 14, 9, 2,
            7, 11, 4, 1, 9, 12, 14, 2, 0, 6, 10, 13, 15, 3, 5, 8,
            2, 1, 14, 7, 4, 10, 8, 13, 15, 12, 9, 0, 3, 5, 6, 11};

    private static final int[] KEY_RND_SHIFT = {1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1};
    private static final int[] KEY_PERM_C = {56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17,
            9, 1, 58, 50, 42, 34, 26, 18, 10, 2, 59, 51, 43, 35};
    private static final int[] KEY_PERM_D = {62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29, 21,
            13, 5, 60, 52, 44, 36, 28, 20, 12, 4, 27, 19, 11, 3};
    private static final int[] KEY_COMPRESSION = {13, 16, 10, 23, 0, 4, 2, 27, 14, 5, 20, 9,
            22, 18, 11, 3, 25, 7, 15, 6, 26, 19, 12, 1,
            40, 51, 30, 36, 46, 54, 29, 39, 50, 44, 32, 47,
            43, 48, 38, 55, 33, 52, 45, 41, 49, 35, 28, 31};

    static void keySchedule(byte[] key, int off, byte[][] schedule, int mode) {
        int c = 0, d = 0;
        for (int i = 0, j = 31; i < 28; ++i, --j) c |= bitnum(key, off, KEY_PERM_C[i], j);
        for (int i = 0, j = 31; i < 28; ++i, --j) d |= bitnum(key, off, KEY_PERM_D[i], j);
        for (int i = 0; i < 16; ++i) {
            int s = KEY_RND_SHIFT[i];
            c = ((c << s) | (c >>> (28 - s))) & 0xfffffff0;
            d = ((d << s) | (d >>> (28 - s))) & 0xfffffff0;
            int toGen = mode == DECRYPT ? 15 - i : i;
            byte[] k = schedule[toGen];
            for (int j = 0; j < 6; ++j) k[j] = 0;
            int j = 0;
            for (; j < 24; ++j) k[j / 8] |= (byte) bitnumIntR(c, KEY_COMPRESSION[j], 7 - (j % 8));
            for (; j < 48; ++j) k[j / 8] |= (byte) bitnumIntR(d, KEY_COMPRESSION[j] - 27, 7 - (j % 8));
        }
    }

    private static void ip(int[] st, byte[] in, int o) {
        st[0] = bitnum(in, o, 57, 31) | bitnum(in, o, 49, 30) | bitnum(in, o, 41, 29) | bitnum(in, o, 33, 28)
                | bitnum(in, o, 25, 27) | bitnum(in, o, 17, 26) | bitnum(in, o, 9, 25) | bitnum(in, o, 1, 24)
                | bitnum(in, o, 59, 23) | bitnum(in, o, 51, 22) | bitnum(in, o, 43, 21) | bitnum(in, o, 35, 20)
                | bitnum(in, o, 27, 19) | bitnum(in, o, 19, 18) | bitnum(in, o, 11, 17) | bitnum(in, o, 3, 16)
                | bitnum(in, o, 61, 15) | bitnum(in, o, 53, 14) | bitnum(in, o, 45, 13) | bitnum(in, o, 37, 12)
                | bitnum(in, o, 29, 11) | bitnum(in, o, 21, 10) | bitnum(in, o, 13, 9) | bitnum(in, o, 5, 8)
                | bitnum(in, o, 63, 7) | bitnum(in, o, 55, 6) | bitnum(in, o, 47, 5) | bitnum(in, o, 39, 4)
                | bitnum(in, o, 31, 3) | bitnum(in, o, 23, 2) | bitnum(in, o, 15, 1) | bitnum(in, o, 7, 0);
        st[1] = bitnum(in, o, 56, 31) | bitnum(in, o, 48, 30) | bitnum(in, o, 40, 29) | bitnum(in, o, 32, 28)
                | bitnum(in, o, 24, 27) | bitnum(in, o, 16, 26) | bitnum(in, o, 8, 25) | bitnum(in, o, 0, 24)
                | bitnum(in, o, 58, 23) | bitnum(in, o, 50, 22) | bitnum(in, o, 42, 21) | bitnum(in, o, 34, 20)
                | bitnum(in, o, 26, 19) | bitnum(in, o, 18, 18) | bitnum(in, o, 10, 17) | bitnum(in, o, 2, 16)
                | bitnum(in, o, 60, 15) | bitnum(in, o, 52, 14) | bitnum(in, o, 44, 13) | bitnum(in, o, 36, 12)
                | bitnum(in, o, 28, 11) | bitnum(in, o, 20, 10) | bitnum(in, o, 12, 9) | bitnum(in, o, 4, 8)
                | bitnum(in, o, 62, 7) | bitnum(in, o, 54, 6) | bitnum(in, o, 46, 5) | bitnum(in, o, 38, 4)
                | bitnum(in, o, 30, 3) | bitnum(in, o, 22, 2) | bitnum(in, o, 14, 1) | bitnum(in, o, 6, 0);
    }

    private static byte invByte(int[] st, int a) {
        // bits a, a+8, a+16, a+24 of state[1] / state[0], interleaved (InvIP)
        return (byte) (bitnumIntR(st[1], a, 7) | bitnumIntR(st[0], a, 6) | bitnumIntR(st[1], a + 8, 5)
                | bitnumIntR(st[0], a + 8, 4) | bitnumIntR(st[1], a + 16, 3) | bitnumIntR(st[0], a + 16, 2)
                | bitnumIntR(st[1], a + 24, 1) | bitnumIntR(st[0], a + 24, 0));
    }

    private static void invIp(int[] st, byte[] out) {
        out[3] = invByte(st, 7);
        out[2] = invByte(st, 6);
        out[1] = invByte(st, 5);
        out[0] = invByte(st, 4);
        out[7] = invByte(st, 3);
        out[6] = invByte(st, 2);
        out[5] = invByte(st, 1);
        out[4] = invByte(st, 0);
    }

    private static int f(int state, byte[] key) {
        int t1 = bitnumIntL(state, 31, 0) | ((state & 0xf0000000) >>> 1) | bitnumIntL(state, 4, 5)
                | bitnumIntL(state, 3, 6) | ((state & 0x0f000000) >>> 3) | bitnumIntL(state, 8, 11)
                | bitnumIntL(state, 7, 12) | ((state & 0x00f00000) >>> 5) | bitnumIntL(state, 12, 17)
                | bitnumIntL(state, 11, 18) | ((state & 0x000f0000) >>> 7) | bitnumIntL(state, 16, 23);
        int t2 = bitnumIntL(state, 15, 0) | ((state & 0x0000f000) << 15) | bitnumIntL(state, 20, 5)
                | bitnumIntL(state, 19, 6) | ((state & 0x00000f00) << 13) | bitnumIntL(state, 24, 11)
                | bitnumIntL(state, 23, 12) | ((state & 0x000000f0) << 11) | bitnumIntL(state, 28, 17)
                | bitnumIntL(state, 27, 18) | ((state & 0x0000000f) << 9) | bitnumIntL(state, 0, 23);
        int l0 = ((t1 >>> 24) & 0xff) ^ (key[0] & 0xff);
        int l1 = ((t1 >>> 16) & 0xff) ^ (key[1] & 0xff);
        int l2 = ((t1 >>> 8) & 0xff) ^ (key[2] & 0xff);
        int l3 = ((t2 >>> 24) & 0xff) ^ (key[3] & 0xff);
        int l4 = ((t2 >>> 16) & 0xff) ^ (key[4] & 0xff);
        int l5 = ((t2 >>> 8) & 0xff) ^ (key[5] & 0xff);
        state = (SBOX1[sboxBit(l0 >> 2)] << 28)
                | (SBOX2[sboxBit(((l0 & 0x03) << 4) | (l1 >> 4))] << 24)
                | (SBOX3[sboxBit(((l1 & 0x0f) << 2) | (l2 >> 6))] << 20)
                | (SBOX4[sboxBit(l2 & 0x3f)] << 16)
                | (SBOX5[sboxBit(l3 >> 2)] << 12)
                | (SBOX6[sboxBit(((l3 & 0x03) << 4) | (l4 >> 4))] << 8)
                | (SBOX7[sboxBit(((l4 & 0x0f) << 2) | (l5 >> 6))] << 4)
                | SBOX8[sboxBit(l5 & 0x3f)];
        return bitnumIntL(state, 15, 0) | bitnumIntL(state, 6, 1) | bitnumIntL(state, 19, 2)
                | bitnumIntL(state, 20, 3) | bitnumIntL(state, 28, 4) | bitnumIntL(state, 11, 5)
                | bitnumIntL(state, 27, 6) | bitnumIntL(state, 16, 7) | bitnumIntL(state, 0, 8)
                | bitnumIntL(state, 14, 9) | bitnumIntL(state, 22, 10) | bitnumIntL(state, 25, 11)
                | bitnumIntL(state, 4, 12) | bitnumIntL(state, 17, 13) | bitnumIntL(state, 30, 14)
                | bitnumIntL(state, 9, 15) | bitnumIntL(state, 1, 16) | bitnumIntL(state, 7, 17)
                | bitnumIntL(state, 23, 18) | bitnumIntL(state, 13, 19) | bitnumIntL(state, 31, 20)
                | bitnumIntL(state, 26, 21) | bitnumIntL(state, 2, 22) | bitnumIntL(state, 8, 23)
                | bitnumIntL(state, 18, 24) | bitnumIntL(state, 12, 25) | bitnumIntL(state, 29, 26)
                | bitnumIntL(state, 5, 27) | bitnumIntL(state, 21, 28) | bitnumIntL(state, 10, 29)
                | bitnumIntL(state, 3, 30) | bitnumIntL(state, 24, 31);
    }

    static void crypt(byte[] in, int off, byte[] out, byte[][] key) {
        int[] st = new int[2];
        ip(st, in, off);
        for (int idx = 0; idx < 15; ++idx) {
            int t = st[1];
            st[1] = f(st[1], key[idx]) ^ st[0];
            st[0] = t;
        }
        st[0] = f(st[1], key[15]) ^ st[0];
        invIp(st, out);
    }

    static void tripleDesKeySetup(byte[] key, byte[][][] schedule, int mode) {
        if (mode == ENCRYPT) {
            keySchedule(key, 0, schedule[0], mode);
            keySchedule(key, 8, schedule[1], DECRYPT);
            keySchedule(key, 16, schedule[2], mode);
        } else {
            keySchedule(key, 0, schedule[2], mode);
            keySchedule(key, 8, schedule[1], ENCRYPT);
            keySchedule(key, 16, schedule[0], mode);
        }
    }

    static void tripleDesCrypt(byte[] in, int off, byte[] out, byte[][][] key) {
        crypt(in, off, out, key[0]);
        crypt(out, 0, out, key[1]);
        crypt(out, 0, out, key[2]);
    }
}
