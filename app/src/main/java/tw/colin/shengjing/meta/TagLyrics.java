package tw.colin.shengjing.meta;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Locale;

/**
 * Lyrics stored inside the audio file: FLAC / Ogg-FLAC Vorbis comments (LYRICS, UNSYNCEDLYRICS), ID3v2 USLT and
 * SYLT (MP3, also ID3 chunks in WAV/AIFF), and MP4 ©lyr. Synced SYLT is turned into LRC text.
 */
public final class TagLyrics {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final Charset UTF16 = Charset.forName("UTF-16");
    private static final Charset UTF16BE = Charset.forName("UTF-16BE");
    private static final int MAX_TAG = 8 * 1024 * 1024;

    private TagLyrics() {}

    /** The comment tag (Vorbis COMMENT / DESCRIPTION, ID3 COMM, MP4 ©cmt), or null. */
    public static String comment(ByteSource s) throws IOException {
        String[] box = new String[1];
        COMMENT_OUT.set(box);
        try {
            read(s);
        } finally {
            COMMENT_OUT.remove();
        }
        return box[0];
    }

    /** When set, the parsers below also store the comment they meet here. */
    private static final ThreadLocal<String[]> COMMENT_OUT = new ThreadLocal<String[]>();

    private static void sawComment(String c) {
        String[] box = COMMENT_OUT.get();
        if (box != null && box[0] == null && c != null && !c.trim().isEmpty()) box[0] = c.trim();
    }

    /** The lyrics text, or null when the file has none. */
    public static String read(ByteSource s) throws IOException {
        String r = null;
        long id3 = ByteSource.id3Size(s, 0);
        if (id3 > 0) r = id3(s, 0, id3);
        if (r != null) return r;
        byte[] h = s.bytes(id3, 12);
        if (h.length < 12) return null;
        String m4 = ByteSource.ascii(h, 0, 4);
        if (m4.equals("fLaC")) return flac(s, id3 + 4);
        if (m4.equals("RIFF") || m4.equals("FORM")) return riffId3(s, id3, m4.equals("FORM"));
        if (ByteSource.ascii(h, 4, 4).equals("ftyp")) return mp4(s);
        return null;
    }

    // ------------------------------------------------------------------ FLAC

    static String flac(ByteSource s, long pos) throws IOException {
        long len = s.length();
        for (int guard = 0; guard < 128 && pos + 4 <= len; guard++) {
            byte[] h = s.bytes(pos, 4);
            if (h.length < 4) return null;
            boolean last = (h[0] & 0x80) != 0;
            int type = h[0] & 0x7F;
            int size = ByteSource.be24(h, 1);
            if (type == 4) return vorbisComments(s.bytes(pos + 4, Math.min(size, MAX_TAG)), 0);
            if (last) return null;
            pos += 4 + size;
        }
        return null;
    }

    /** Vorbis comment block (little-endian lengths) starting at p. */
    static String vorbisComments(byte[] b, int p) {
        if (p + 8 > b.length) return null;
        long vendor = ByteSource.le32(b, p);
        p += 4 + (int) vendor;
        if (p + 4 > b.length || vendor < 0) return null;
        long count = ByteSource.le32(b, p);
        p += 4;
        String unsynced = null, synced = null;
        for (long i = 0; i < count && p + 4 <= b.length; i++) {
            long n = ByteSource.le32(b, p);
            p += 4;
            if (n < 0 || p + n > b.length) break;
            String c = new String(b, p, (int) n, UTF8);
            p += (int) n;
            int eq = c.indexOf('=');
            if (eq <= 0) continue;
            String k = c.substring(0, eq).trim().toUpperCase(Locale.ROOT);
            String v = c.substring(eq + 1);
            if (v.trim().isEmpty()) continue;
            if (k.equals("LYRICS") || k.equals("SYNCEDLYRICS") || k.equals("LRC")) {
                if (synced == null) synced = v;
            } else if (k.equals("COMMENT") || k.equals("DESCRIPTION")) {
                sawComment(v);
            } else if (k.equals("UNSYNCEDLYRICS") || k.equals("UNSYNCED LYRICS") || k.equals("UNSYNCED_LYRICS")) {
                if (unsynced == null) unsynced = v;
            }
        }
        return synced != null ? synced : unsynced;
    }

    // ------------------------------------------------------------------ ID3v2

    static String id3(ByteSource s, long pos, long size) throws IOException {
        byte[] tag = s.bytes(pos, (int) Math.min(size, MAX_TAG));
        if (tag.length < 10) return null;
        int ver = tag[3] & 0xFF;
        int flags = tag[5] & 0xFF;
        if (ver < 3 || ver > 4) return null;
        byte[] body = new byte[tag.length - 10];
        System.arraycopy(tag, 10, body, 0, body.length);
        if (ver == 3 && (flags & 0x80) != 0) body = unsync(body);
        int p = 0;
        if ((flags & 0x40) != 0 && body.length >= 4) {          // extended header
            int ext = ver == 4 ? syncsafe(body, 0) : (int) ByteSource.be32(body, 0) + 4;
            p = Math.max(0, ext);
        }
        String uslt = null, sylt = null;
        while (p + 10 <= body.length) {
            String id = ByteSource.ascii(body, p, 4);
            if (id.charAt(0) == 0) break;
            int fsize = ver == 4 ? syncsafe(body, p + 4) : (int) ByteSource.be32(body, p + 4);
            int fflags = ByteSource.be16(body, p + 8);
            int start = p + 10;
            if (fsize <= 0 || start + fsize > body.length) break;
            byte[] f = new byte[fsize];
            System.arraycopy(body, start, f, 0, fsize);
            if (ver == 4 && (fflags & 0x0002) != 0) f = unsync(f);
            if (ver == 4 && (fflags & 0x0001) != 0 && f.length >= 4) {   // data length indicator
                byte[] g = new byte[f.length - 4];
                System.arraycopy(f, 4, g, 0, g.length);
                f = g;
            }
            boolean compressedOrEncrypted = ver == 3 ? (fflags & 0x00C0) != 0 : (fflags & 0x000C) != 0;
            if (!compressedOrEncrypted) {
                if (id.equals("USLT") && uslt == null) uslt = uslt(f);
                else if (id.equals("SYLT") && sylt == null) sylt = sylt(f);
                else if (id.equals("COMM")) {
                    String c = uslt(f);                  // same layout: encoding, language, description, text
                    if (c != null && !c.contains("iTunNORM") && !c.contains("iTunSMPB")) sawComment(c);
                }
            }
            p = start + fsize;
        }
        if (uslt != null && !uslt.trim().isEmpty()) {
            // A USLT that is itself LRC wins; otherwise prefer the synced frame
            if (uslt.contains("[0") || uslt.contains("[1") || sylt == null) return uslt;
        }
        if (sylt != null && !sylt.trim().isEmpty()) return sylt;
        return uslt;
    }

    static int syncsafe(byte[] b, int p) {
        return ((b[p] & 0x7F) << 21) | ((b[p + 1] & 0x7F) << 14) | ((b[p + 2] & 0x7F) << 7) | (b[p + 3] & 0x7F);
    }

    static byte[] unsync(byte[] b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(b.length);
        for (int i = 0; i < b.length; i++) {
            o.write(b[i]);
            if ((b[i] & 0xFF) == 0xFF && i + 1 < b.length && b[i + 1] == 0) i++;
        }
        return o.toByteArray();
    }

    private static Charset charset(int enc) {
        switch (enc) {
            case 1: return UTF16;
            case 2: return UTF16BE;
            case 3: return UTF8;
            default: return LATIN1;
        }
    }

    /** End of a terminated string at p for the encoding (index of the terminator), or len. */
    private static int term(byte[] b, int p, int enc) {
        if (enc == 1 || enc == 2) {
            for (int i = p; i + 1 < b.length; i += 2) if (b[i] == 0 && b[i + 1] == 0) return i;
            return b.length;
        }
        for (int i = p; i < b.length; i++) if (b[i] == 0) return i;
        return b.length;
    }

    private static int termLen(int enc) {
        return enc == 1 || enc == 2 ? 2 : 1;
    }

    static String uslt(byte[] f) {
        if (f.length < 5) return null;
        int enc = f[0] & 0xFF;
        int p = 4;                                  // encoding + language
        int e = term(f, p, enc);                    // content descriptor
        p = Math.min(f.length, e + termLen(enc));
        int end = f.length;
        while (end > p && f[end - 1] == 0) end--;
        if (enc == 1 || enc == 2) if (((end - p) & 1) == 1) end++;
        if (end > f.length) end = f.length;
        return clean(new String(f, p, end - p, charset(enc)));
    }

    static String sylt(byte[] f) {
        if (f.length < 7) return null;
        int enc = f[0] & 0xFF;
        int fmt = f[4] & 0xFF;                      // 1 = MPEG frames, 2 = ms
        if (fmt != 2) return null;
        int p = 6;
        int e = term(f, p, enc);                    // descriptor
        p = e + termLen(enc);
        StringBuilder sb = new StringBuilder();
        boolean bomNext = enc == 1;
        while (p < f.length) {
            e = term(f, p, enc);
            if (e + termLen(enc) + 4 > f.length) break;
            String text = new String(f, p, e - p, charset(enc));
            if (bomNext && enc != 1) bomNext = false;
            long ms = ByteSource.be32(f, e + termLen(enc));
            p = e + termLen(enc) + 4;
            text = clean(text).replace("\r", "").replace("\n", "");
            sb.append(lrcTime(ms)).append(text).append('\n');
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    static String lrcTime(long ms) {
        return String.format(Locale.US, "[%02d:%02d.%02d]", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10);
    }

    private static String clean(String s) {
        if (s == null) return null;
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') s = s.substring(1);
        return s;
    }

    /** ID3 chunk inside RIFF (WAV, little-endian sizes) or FORM (AIFF, big-endian sizes). */
    static String riffId3(ByteSource s, long base, boolean bigEndian) throws IOException {
        long len = s.length();
        long pos = base + 12;
        for (int guard = 0; guard < 64 && pos + 8 <= len; guard++) {
            byte[] ch = s.bytes(pos, 8);
            String id = ByteSource.ascii(ch, 0, 4);
            long size = bigEndian ? ByteSource.be32(ch, 4) : ByteSource.le32(ch, 4);
            if (id.equalsIgnoreCase("id3 ")) {
                long sz = ByteSource.id3Size(s, pos + 8);
                return sz > 0 ? id3(s, pos + 8, sz) : null;
            }
            pos += 8 + size + (size & 1);
        }
        return null;
    }

    // ------------------------------------------------------------------ MP4

    static String mp4(ByteSource s) throws IOException {
        long len = s.length();
        long[] moov = findAtom(s, 0, len, "moov");
        if (moov == null) return null;
        long[] udta = findAtom(s, moov[0], moov[1], "udta");
        if (udta == null) return null;
        long[] meta = findAtom(s, udta[0], udta[1], "meta");
        if (meta == null) return null;
        long metaStart = meta[0];
        // "meta" is a full box (4 bytes version/flags) in ISO files, but not in some QuickTime files
        byte[] peek = s.bytes(metaStart, 8);
        if (peek.length == 8 && !isAtomName(ByteSource.ascii(peek, 4, 4))) metaStart += 4;
        long[] ilst = findAtom(s, metaStart, meta[1], "ilst");
        if (ilst == null) return null;
        long[] cmt = findAtom(s, ilst[0], ilst[1], "\u00A9cmt");
        if (cmt != null) {
            long[] cd = findAtom(s, cmt[0], cmt[1], "data");
            if (cd != null && cd[1] - cd[0] > 8 && cd[1] - cd[0] < 65536)
                sawComment(new String(s.bytes(cd[0] + 8, (int) (cd[1] - cd[0] - 8)), UTF8));
        }
        long[] lyr = findAtom(s, ilst[0], ilst[1], "\u00A9lyr");
        if (lyr == null) return null;
        long[] data = findAtom(s, lyr[0], lyr[1], "data");
        if (data == null) return null;
        long n = data[1] - data[0] - 8;             // type + locale
        if (n <= 0 || n > MAX_TAG) return null;
        return clean(new String(s.bytes(data[0] + 8, (int) n), UTF8));
    }

    private static boolean isAtomName(String n) {
        if (n.length() != 4) return false;
        for (int i = 0; i < 4; i++) {
            char c = n.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == ' ' || c == 0xA9)) return false;
        }
        return true;
    }

    /** {contentStart, end} of the first child atom called name in [from, to). */
    static long[] findAtom(ByteSource s, long from, long to, String name) throws IOException {
        long pos = from;
        for (int guard = 0; guard < 4096 && pos + 8 <= to; guard++) {
            byte[] h = s.bytes(pos, 16);
            if (h.length < 8) return null;
            long size = ByteSource.be32(h, 0);
            String n = ByteSource.ascii(h, 4, 4);
            long header = 8;
            if (size == 1 && h.length >= 16) {
                size = (ByteSource.be32(h, 8) << 32) | ByteSource.be32(h, 12);
                header = 16;
            } else if (size == 0) {
                size = to - pos;
            }
            if (size < header) return null;
            if (n.equals(name)) return new long[]{pos + header, Math.min(to, pos + size)};
            pos += size;
        }
        return null;
    }
}
