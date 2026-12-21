package tw.colin.shengjing.meta;

import java.io.IOException;
import java.util.Locale;

/** What the file itself says about its audio: container format, sample rate, bit depth, channels. */
public final class AudioFileInfo {
    public String format = "";      // FLAC / WAV / AIFF / MP3 / Opus / Vorbis / …
    public int sampleRate;          // Hz, 0 = unknown
    public int bits;                // 0 = not applicable (lossy) or unknown
    public int channels;
    public long totalFrames;        // 0 = unknown
    public boolean lossless;
    public boolean floatSamples;

    public String rateText() {
        return rateText(sampleRate);
    }

    public static String rateText(int hz) {
        if (hz <= 0) return "—";
        if (hz % 1000 == 0) return (hz / 1000) + " kHz";
        return String.format(Locale.US, "%.1f kHz", hz / 1000.0);
    }

    public String bitsText() {
        if (bits > 0) return bits + " bit" + (floatSamples ? " 浮點" : "");
        return lossless ? "—" : "有損壓縮";
    }

    public static String channelText(int ch) {
        if (ch <= 0) return "—";
        if (ch == 1) return "1 聲道（單聲道）";
        return ch + " 聲道";
    }

    /** Reads the headers. Returns null when the format isn't recognised. */
    public static AudioFileInfo read(ByteSource s) throws IOException {
        long id3 = ByteSource.id3Size(s, 0);
        byte[] h = s.bytes(id3, 64);
        if (h.length < 12) return null;
        String m4 = ByteSource.ascii(h, 0, 4);
        if (m4.equals("fLaC")) return flac(s, id3 + 4);
        if ((m4.equals("RIFF") || m4.equals("RF64")) && ByteSource.ascii(h, 8, 4).equals("WAVE")) return wav(s, id3);
        if (m4.equals("FORM") && (ByteSource.ascii(h, 8, 4).equals("AIFF") || ByteSource.ascii(h, 8, 4).equals("AIFC")))
            return aiff(s, id3);
        if (m4.equals("OggS")) return ogg(s, id3);
        if (ByteSource.ascii(h, 4, 4).equals("ftyp")) return null;     // MP4 family: left to the platform
        return mp3(s, id3);
    }

    static AudioFileInfo flac(ByteSource s, long pos) throws IOException {
        byte[] b = s.bytes(pos, 4 + 34);
        if (b.length < 38 || (b[0] & 0x7F) != 0) return null;   // first block must be STREAMINFO
        int p = 4 + 10;
        long v = ((long) (b[p] & 0xFF) << 56) | ((long) (b[p + 1] & 0xFF) << 48) | ((long) (b[p + 2] & 0xFF) << 40)
                | ((long) (b[p + 3] & 0xFF) << 32) | ((long) (b[p + 4] & 0xFF) << 24) | ((b[p + 5] & 0xFF) << 16)
                | ((b[p + 6] & 0xFF) << 8) | (b[p + 7] & 0xFF);
        AudioFileInfo i = new AudioFileInfo();
        i.format = "FLAC";
        i.lossless = true;
        i.sampleRate = (int) (v >>> 44);
        i.channels = (int) ((v >>> 41) & 0x7) + 1;
        i.bits = (int) ((v >>> 36) & 0x1F) + 1;
        i.totalFrames = v & 0xFFFFFFFFFL;
        return i;
    }

    static AudioFileInfo wav(ByteSource s, long base) throws IOException {
        long len = s.length();
        long pos = base + 12;
        AudioFileInfo i = null;
        long dataSize = -1, ds64Data = -1;
        for (int guard = 0; guard < 64 && pos + 8 <= len; guard++) {
            byte[] ch = s.bytes(pos, 8);
            String id = ByteSource.ascii(ch, 0, 4);
            long size = ByteSource.le32(ch, 4);
            if (id.equals("ds64")) {
                byte[] d = s.bytes(pos + 8, 28);
                if (d.length >= 16) ds64Data = ByteSource.le32(d, 8) | (ByteSource.le32(d, 12) << 32);
            } else if (id.equals("fmt ")) {
                byte[] f = s.bytes(pos + 8, (int) Math.min(size, 40));
                if (f.length < 16) return null;
                i = new AudioFileInfo();
                int tag = ByteSource.le16(f, 0);
                i.channels = ByteSource.le16(f, 2);
                i.sampleRate = (int) ByteSource.le32(f, 4);
                i.bits = ByteSource.le16(f, 14);
                if (tag == 0xFFFE && f.length >= 26) {      // WAVE_FORMAT_EXTENSIBLE
                    int valid = ByteSource.le16(f, 18);
                    if (valid > 0) i.bits = valid;
                    tag = ByteSource.le16(f, 24);           // first two bytes of the sub-format GUID
                }
                i.floatSamples = tag == 3;
                i.lossless = tag == 1 || tag == 3;
                i.format = "WAV";
                if (!i.lossless) {
                    i.bits = 0;
                    i.format = tag == 0x55 ? "MP3 (WAV)" : "WAV";
                }
            } else if (id.equals("data")) {
                dataSize = size == 0xFFFFFFFFL && ds64Data >= 0 ? ds64Data : size;
                break;
            }
            pos += 8 + size + (size & 1);
        }
        if (i != null && dataSize > 0 && i.bits > 0 && i.channels > 0)
            i.totalFrames = dataSize / ((i.bits + 7) / 8 * i.channels);
        return i;
    }

    static AudioFileInfo aiff(ByteSource s, long base) throws IOException {
        long len = s.length();
        long pos = base + 12;
        boolean aifc = ByteSource.ascii(s.bytes(base + 8, 4), 0, 4).equals("AIFC");
        for (int guard = 0; guard < 64 && pos + 8 <= len; guard++) {
            byte[] ch = s.bytes(pos, 8);
            String id = ByteSource.ascii(ch, 0, 4);
            long size = ByteSource.be32(ch, 4);
            if (id.equals("COMM")) {
                byte[] c = s.bytes(pos + 8, (int) Math.min(size, 64));
                if (c.length < 18) return null;
                AudioFileInfo i = new AudioFileInfo();
                i.format = aifc ? "AIFF-C" : "AIFF";
                i.channels = ByteSource.be16(c, 0);
                i.totalFrames = ByteSource.be32(c, 2);
                i.bits = ByteSource.be16(c, 6);
                i.sampleRate = (int) Math.round(extended(c, 8));
                i.lossless = true;
                if (aifc && c.length >= 22) {
                    String comp = ByteSource.ascii(c, 18, 4);
                    if (comp.equals("fl32") || comp.equals("FL32") || comp.equals("fl64")) i.floatSamples = true;
                    else if (!comp.equals("NONE") && !comp.equals("sowt") && !comp.equals("twos")) i.lossless = false;
                }
                return i;
            }
            pos += 8 + size + (size & 1);
        }
        return null;
    }

    /** IEEE 754 80-bit extended (AIFF sample rate). */
    static double extended(byte[] b, int p) {
        int exp = ((b[p] & 0x7F) << 8) | (b[p + 1] & 0xFF);
        long mant = 0;
        for (int i = 0; i < 8; i++) mant = (mant << 8) | (b[p + 2 + i] & 0xFF);
        if (exp == 0 && mant == 0) return 0;
        double m = (mant >>> 11) / (double) (1L << 52);   // top 53 bits as 1.xxx
        double v = m * Math.pow(2, exp - 16383);
        return (b[p] & 0x80) != 0 ? -v : v;
    }

    static AudioFileInfo ogg(ByteSource s, long base) throws IOException {
        byte[] page = s.bytes(base, 27 + 255 + 64);
        if (page.length < 28) return null;
        int segs = page[26] & 0xFF;
        int p = 27 + segs;
        if (p + 19 > page.length) return null;
        AudioFileInfo i = new AudioFileInfo();
        if (ByteSource.ascii(page, p, 8).equals("OpusHead")) {
            i.format = "Opus";
            i.channels = page[p + 9] & 0xFF;
            i.sampleRate = (int) ByteSource.le32(page, p + 12);   // the encoder's input rate; Opus decodes at 48 kHz
            if (i.sampleRate == 0) i.sampleRate = 48000;
            return i;
        }
        if (page[p] == 1 && ByteSource.ascii(page, p + 1, 6).equals("vorbis")) {
            i.format = "Vorbis";
            i.channels = page[p + 11] & 0xFF;
            i.sampleRate = (int) ByteSource.le32(page, p + 12);
            return i;
        }
        if (page[p] == 0x7F && ByteSource.ascii(page, p + 1, 4).equals("FLAC")) {
            AudioFileInfo f = flac(ByteSource.of(java.util.Arrays.copyOfRange(page, p + 13, page.length)), 0);
            if (f != null) f.format = "FLAC (Ogg)";
            return f;
        }
        return null;
    }

    private static final int[][] MP3_RATES = {
            {11025, 12000, 8000},   // MPEG 2.5
            {0, 0, 0},
            {22050, 24000, 16000},  // MPEG 2
            {44100, 48000, 32000},  // MPEG 1
    };

    static AudioFileInfo mp3(ByteSource s, long pos) throws IOException {
        byte[] b = s.bytes(pos, 16 * 1024);
        for (int p = 0; p + 4 <= b.length; p++) {
            if ((b[p] & 0xFF) != 0xFF || (b[p + 1] & 0xE0) != 0xE0) continue;
            int ver = (b[p + 1] >> 3) & 3, layer = (b[p + 1] >> 1) & 3;
            int br = (b[p + 2] >> 4) & 0xF, sr = (b[p + 2] >> 2) & 3, mode = (b[p + 3] >> 6) & 3;
            if (ver == 1 || layer == 0 || br == 0xF || br == 0 || sr == 3) continue;
            AudioFileInfo i = new AudioFileInfo();
            i.format = layer == 1 ? "MP3" : layer == 2 ? "MP2" : "MP1";
            i.sampleRate = MP3_RATES[ver][sr];
            i.channels = mode == 3 ? 1 : 2;
            return i;
        }
        return null;
    }
}
