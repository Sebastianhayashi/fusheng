package tw.colin.floatlyrics.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Character-level text matching shared by the aligners (word timing, translations): per-character
 * normalisation with the folding of {@link TextNorm#norm} (case, width, punctuation and spaces,
 * simplified / traditional), and finding one line's characters in another copy's text.
 */
final class CharFold {

    /** Normalised characters of one string and where each came from in the original. */
    static final class Norm {
        char[] ch;
        int[] from, len;   // UTF-16 index / length of the original character
        int n;

        String key() {
            return new String(ch, 0, n);
        }
    }

    private final ChineseConverter conv;
    private final Map<Integer, String> cache = new HashMap<Integer, String>();
    private int[] dp = new int[0];

    CharFold(ChineseConverter conv) {
        this.conv = conv;
    }

    String fold(int cp) {
        if (cp < 0x80) {
            if ((cp >= 'a' && cp <= 'z') || (cp >= '0' && cp <= '9')) return String.valueOf((char) cp);
            if (cp >= 'A' && cp <= 'Z') return String.valueOf((char) (cp + 32));
            return "";
        }
        String r = cache.get(cp);
        if (r == null) {
            r = TextNorm.norm(new String(Character.toChars(cp)), conv);
            cache.put(cp, r);
        }
        return r;
    }

    Norm norm(String text) {
        if (text == null) text = "";
        Norm o = new Norm();
        int cap = text.length() + 8;
        o.ch = new char[cap];
        o.from = new int[cap];
        o.len = new int[cap];
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i), w = Character.charCount(cp);
            String f = fold(cp);
            for (int k = 0; k < f.length(); k++) {
                if (o.n == o.ch.length) {
                    o.ch = Arrays.copyOf(o.ch, o.n * 2);
                    o.from = Arrays.copyOf(o.from, o.n * 2);
                    o.len = Arrays.copyOf(o.len, o.n * 2);
                }
                o.ch[o.n] = f.charAt(k);
                o.from[o.n] = i;
                o.len[o.n] = w;
                o.n++;
            }
            i += w;
        }
        return o;
    }

    /**
     * Where the characters of line {@code a} are in {@code st[from..to]} (stream = the same chars as a
     * String, time = when each is sung in the other copy's clock, off = our time - their time):
     * 1. the line as it is, the occurrence nearest in time to {@code near};
     * 2. otherwise (lines of 3+ characters, unless exactOnly) the longest common subsequence with the
     *    window, when it covers enough of the line (all of a 3–4 character line, else 70%) and its
     *    characters sit together.
     * Returns the stream index of each character of a (-1 = not found), or null when it is not there.
     */
    int[] locate(Norm a, char[] st, long[] time, String stream, int from, int to, long off, long near, boolean exactOnly) {
        if (a.n == 0 || from < 0 || to < from) return null;
        String key = a.key();
        int best = -1;
        long bestGap = Long.MAX_VALUE;
        for (int at = stream.indexOf(key, from); at >= 0 && at + a.n - 1 <= to; at = stream.indexOf(key, at + 1)) {
            long gap = Math.abs(time[at] + off - near);
            if (gap < bestGap) {
                bestGap = gap;
                best = at;
            }
        }
        if (best >= 0) {
            int[] match = new int[a.n];
            for (int k = 0; k < a.n; k++) match[k] = best + k;
            return match;
        }
        if (exactOnly || a.n < 3) return null;

        int m = to - from + 1;
        int need = a.n <= 4 ? a.n : (int) Math.ceil(a.n * 0.7);
        int w = m + 1;
        if (dp.length < (a.n + 1) * w) dp = new int[(a.n + 1) * w];
        Arrays.fill(dp, 0, (a.n + 1) * w, 0);
        for (int x = 1; x <= a.n; x++) {
            for (int y = 1; y <= m; y++) {
                int v;
                if (a.ch[x - 1] == st[from + y - 1]) v = dp[(x - 1) * w + y - 1] + 1;
                else v = Math.max(dp[(x - 1) * w + y], dp[x * w + y - 1]);
                dp[x * w + y] = v;
            }
        }
        if (dp[a.n * w + m] < need) return null;
        int[] match = new int[a.n];
        Arrays.fill(match, -1);
        int x = a.n, y = m;
        while (x > 0 && y > 0) {
            if (a.ch[x - 1] == st[from + y - 1] && dp[x * w + y] == dp[(x - 1) * w + y - 1] + 1) {
                match[x - 1] = from + y - 1;
                x--;
                y--;
            } else if (dp[x * w + y - 1] >= dp[(x - 1) * w + y]) {
                y--;
            } else {
                x--;
            }
        }
        // That alignment sits as late as possible; keep its first character (so nothing is borrowed
        // from the end of the previous line) and pull the rest forward (so nothing is borrowed from
        // the start of the next one).
        int prev = -1;
        boolean first = true;
        for (int k = 0; k < a.n; k++) {
            if (match[k] < 0) continue;
            if (!first) {
                for (int j = prev + 1; j < match[k]; j++) {
                    if (st[j] == a.ch[k]) {
                        match[k] = j;
                        break;
                    }
                }
            }
            first = false;
            prev = match[k];
        }
        // the characters must sit together, not be picked from all over the window
        int head = -1;
        for (int k = 0; k < a.n && head < 0; k++) head = match[k];
        if (prev - head + 1 > a.n * 2 + 4) return null;
        return match;
    }

    /** Median of (our time - their time) over the anchors ({our time, offset}, sorted) nearest to t. */
    static long localOffset(List<long[]> anchors, long t, int near) {
        int size = anchors.size();
        if (size == 0) return 0;
        int lo = 0, hi = size;                 // first anchor at or after t
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (anchors.get(mid)[0] < t) lo = mid + 1;
            else hi = mid;
        }
        int l = lo - 1, r = lo, k = 0;
        long[] d = new long[Math.min(near, size)];
        while (k < d.length) {
            boolean takeLeft;
            if (l < 0) takeLeft = false;
            else if (r >= size) takeLeft = true;
            else takeLeft = t - anchors.get(l)[0] <= anchors.get(r)[0] - t;
            d[k++] = takeLeft ? anchors.get(l--)[1] : anchors.get(r++)[1];
        }
        Arrays.sort(d);
        return d.length % 2 == 1 ? d[d.length / 2] : (d[d.length / 2 - 1] + d[d.length / 2]) / 2;
    }

    /** Sorts {time, …} rows by time. */
    static void sortByTime(List<long[]> rows) {
        java.util.Collections.sort(rows, new java.util.Comparator<long[]>() {
            @Override
            public int compare(long[] a, long[] b) {
                return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0);
            }
        });
    }
}
