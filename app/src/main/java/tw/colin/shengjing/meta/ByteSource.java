package tw.colin.shengjing.meta;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/** Random-access bytes of an audio file (a local file, or a content URI's file descriptor). */
public abstract class ByteSource {
    public abstract long length() throws IOException;

    /** Reads up to len bytes at pos; returns the count read (0 at the end). */
    public abstract int read(long pos, byte[] b, int off, int len) throws IOException;

    /** Exactly len bytes at pos, or fewer if the file ends. */
    public byte[] bytes(long pos, int len) throws IOException {
        long total = length();
        if (pos >= total) return new byte[0];
        len = (int) Math.min(len, total - pos);
        byte[] b = new byte[len];
        int got = 0;
        while (got < len) {
            int n = read(pos + got, b, got, len - got);
            if (n <= 0) break;
            got += n;
        }
        if (got < len) {
            byte[] c = new byte[got];
            System.arraycopy(b, 0, c, 0, got);
            return c;
        }
        return b;
    }

    public static ByteSource of(final FileChannel ch) {
        return new ByteSource() {
            @Override
            public long length() throws IOException {
                return ch.size();
            }

            @Override
            public int read(long pos, byte[] b, int off, int len) throws IOException {
                int n = ch.read(ByteBuffer.wrap(b, off, len), pos);
                return Math.max(0, n);
            }
        };
    }

    public static ByteSource of(final RandomAccessFile f) {
        return new ByteSource() {
            @Override
            public long length() throws IOException {
                return f.length();
            }

            @Override
            public int read(long pos, byte[] b, int off, int len) throws IOException {
                f.seek(pos);
                return Math.max(0, f.read(b, off, len));
            }
        };
    }

    public static ByteSource of(final byte[] data) {
        return new ByteSource() {
            @Override
            public long length() {
                return data.length;
            }

            @Override
            public int read(long pos, byte[] b, int off, int len) {
                if (pos >= data.length) return 0;
                int n = (int) Math.min(len, data.length - pos);
                System.arraycopy(data, (int) pos, b, off, n);
                return n;
            }
        };
    }

    static int be16(byte[] b, int p) {
        return ((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF);
    }

    static int be24(byte[] b, int p) {
        return ((b[p] & 0xFF) << 16) | ((b[p + 1] & 0xFF) << 8) | (b[p + 2] & 0xFF);
    }

    static long be32(byte[] b, int p) {
        return ((long) (b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16) | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
    }

    static int le16(byte[] b, int p) {
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8);
    }

    static long le32(byte[] b, int p) {
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8) | ((b[p + 2] & 0xFF) << 16) | ((long) (b[p + 3] & 0xFF) << 24);
    }

    static String ascii(byte[] b, int p, int n) {
        if (p + n > b.length) return "";
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append((char) (b[p + i] & 0xFF));
        return sb.toString();
    }

    /** Size of an ID3v2 tag at pos (header included), or 0 if there is none. */
    static long id3Size(ByteSource s, long pos) throws IOException {
        byte[] h = s.bytes(pos, 10);
        if (h.length < 10 || !ascii(h, 0, 3).equals("ID3")) return 0;
        long size = ((h[6] & 0x7F) << 21) | ((h[7] & 0x7F) << 14) | ((h[8] & 0x7F) << 7) | (h[9] & 0x7F);
        boolean footer = (h[5] & 0x10) != 0;
        return 10 + size + (footer ? 10 : 0);
    }
}
