package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Copies translations and romaji from another copy of the song (e.g. NetEase's lyrics with tlyric /
 * romalrc) onto our lines. The two copies are compared character by character around each line's
 * time, so it does not matter how each one breaks its lines:
 * <ul>
 * <li>one of their lines = one of ours: copied as it is (a few characters may differ);</li>
 * <li>several of their lines inside one of ours: joined;</li>
 * <li>one of their lines spread over several of ours: the romaji is split where our lines break
 * (when the text and romaji leave no doubt, see {@link RomajiSplitter}); the translation is not
 * split: each of those lines gets all of it (shown under each of them, in the floating lyrics and
 * the fullscreen view alike).</li>
 * </ul>
 */
final class TranslationAligner {

    private static final long LEAD_MS = 3000;       // their words may be this much earlier than our line
    private static final long TAIL_MS = 2000;       // … or this much after our next line starts
    private static final long LAST_LINE_MS = 30000; // window of our last line
    private static final int MAX_WINDOW = 800;      // characters looked at for one line
    private static final int NEAR_ANCHORS = 5;

    private TranslationAligner() {}

    /** What one of our lines receives from one of their lines. */
    private static final class Part {
        final String trans, roma;
        final boolean transCarried, romaCarried;   // repeated from the previous line (one phrase over several lines)

        Part(String trans, String roma, boolean transCarried, boolean romaCarried) {
            this.trans = trans;
            this.roma = roma;
            this.transCarried = transCarried;
            this.romaCarried = romaCarried;
        }
    }

    /** Fills trans / roma of base lines that have none. Returns how many lines received something. */
    static int align(List<Lyrics.Line> base, List<Lyrics.Line> other, ChineseConverter conv) {
        int n = base == null ? 0 : base.size(), m = other == null ? 0 : other.size();
        if (n == 0 || m == 0) return 0;
        CharFold fold = new CharFold(conv);

        // their lines as one stream of characters: each knows its line, its place there and roughly when it is sung
        CharFold.Norm[] theirs = new CharFold.Norm[m];
        int total = 0;
        for (int j = 0; j < m; j++) {
            theirs[j] = fold.norm(other.get(j).text);
            total += theirs[j].n;
        }
        if (total == 0) return 0;
        char[] st = new char[total];
        long[] time = new long[total];
        int[] lineOf = new int[total], posOf = new int[total];
        int x = 0;
        for (int j = 0; j < m; j++) {
            CharFold.Norm nj = theirs[j];
            if (nj.n == 0) continue;
            long t0 = other.get(j).time, next = t0 + 4000;
            for (int k = j + 1; k < m; k++) {
                if (other.get(k).time > t0) {
                    next = other.get(k).time;
                    break;
                }
            }
            long span = Math.max(0, Math.min(next - t0, 15000));
            for (int k = 0; k < nj.n; k++) {
                st[x] = nj.ch[k];
                time[x] = t0 + span * k / nj.n;
                lineOf[x] = j;
                posOf[x] = k;
                x++;
            }
        }
        String stream = new String(st);

        // our lines
        CharFold.Norm[] ours = new CharFold.Norm[n];
        Map<String, Integer> seen = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            ours[i] = fold.norm(base.get(i).text);
            String k = ours[i].key();
            Integer c = seen.get(k);
            seen.put(k, c == null ? 1 : c + 1);
        }

        // anchors: lines that occur exactly once in both copies tell how far apart the two are in time
        List<long[]> anchors = new ArrayList<long[]>();      // {our time, our time - their time}
        for (int i = 0; i < n; i++) {
            String k = ours[i].key();
            if (k.length() < 4 || seen.get(k) != 1) continue;
            int at = stream.indexOf(k);
            if (at < 0 || stream.indexOf(k, at + 1) >= 0) continue;
            anchors.add(new long[]{base.get(i).time, base.get(i).time - time[at]});
        }
        if (anchors.isEmpty()) {                             // nothing unique: equal whole lines, in order
            int used = -1;
            for (int i = 0; i < n; i++) {
                String k = ours[i].key();
                if (k.isEmpty()) continue;
                for (int j = used + 1; j < m; j++) {
                    if (k.equals(theirs[j].key())) {
                        anchors.add(new long[]{base.get(i).time, base.get(i).time - other.get(j).time});
                        used = j;
                        break;
                    }
                }
            }
        }
        if (anchors.isEmpty()) anchors.add(new long[]{0, 0});
        CharFold.sortByTime(anchors);

        // where each of our lines is in their text: per line of theirs {characters, first, last position}
        List<Map<Integer, int[]>> cover = new ArrayList<Map<Integer, int[]>>(n);
        for (int i = 0; i < n; i++) {
            Map<Integer, int[]> cv = new HashMap<Integer, int[]>();
            cover.add(cv);
            CharFold.Norm a = ours[i];
            if (a.n == 0) continue;
            long t = base.get(i).time;
            long off = CharFold.localOffset(anchors, t, NEAR_ANCHORS);
            long next = Long.MAX_VALUE;
            for (int k = i + 1; k < n; k++) {
                if (base.get(k).time > t) {
                    next = base.get(k).time;
                    break;
                }
            }
            long lo = t - LEAD_MS, hi = next == Long.MAX_VALUE ? t + LAST_LINE_MS : next + TAIL_MS;
            int from = -1, to = -1;
            for (int s = 0; s < total; s++) {
                long ts = time[s] + off;
                if (ts >= lo && ts < hi) {
                    if (from < 0) from = s;
                    to = s;
                }
            }
            if (from >= 0 && to - from + 1 > MAX_WINDOW) to = from + MAX_WINDOW - 1;
            int[] match = from < 0 ? null : fold.locate(a, st, time, stream, from, to, off, t, false);
            // not around its time (another version of the song?): the very same words anywhere
            if (match == null && a.n >= 4) match = fold.locate(a, st, time, stream, 0, total - 1, off, t, true);
            if (match == null) continue;
            for (int k = 0; k < a.n; k++) {
                int s = match[k];
                if (s < 0) continue;
                int[] e = cv.get(lineOf[s]);
                if (e == null) cv.put(lineOf[s], e = new int[]{0, posOf[s], posOf[s]});
                e[0]++;
                e[1] = Math.min(e[1], posOf[s]);
                e[2] = Math.max(e[2], posOf[s]);
            }
        }

        // their line → our lines (credit lines neither give nor take)
        boolean[] ourCredit = LrcParser.creditLines(base), theirCredit = LrcParser.creditLines(other);
        List<List<Part>> parts = new ArrayList<List<Part>>(n);
        for (int i = 0; i < n; i++) parts.add(new ArrayList<Part>());
        for (int j = 0; j < m; j++) {
            Lyrics.Line o = other.get(j);
            String tr = clean(o.trans), ro = clean(o.roma);
            int lenJ = theirs[j].n;
            if ((tr.isEmpty() && ro.isEmpty()) || lenJ == 0 || theirCredit[j]) continue;
            List<int[]> users = new ArrayList<int[]>();      // {our line, characters, first, last}
            for (int i = 0; i < n; i++) {
                int[] e = cover.get(i).get(j);
                if (e == null || ourCredit[i]) continue;
                // mostly made of this line of theirs, or holding most of it
                if (e[0] * 2 >= ours[i].n || e[0] * 10 >= lenJ * 6) users.add(new int[]{i, e[0], e[1], e[2]});
            }
            if (users.isEmpty()) continue;
            boolean spread = users.size() > 1;
            for (int u = 1; u < users.size() && spread; u++) {
                if (users.get(u)[2] <= users.get(u - 1)[3]) spread = false;   // the same words again (a repeat)
            }
            if (!spread) {
                for (int[] u : users) {
                    String r = ro;
                    if (!ro.isEmpty() && u[1] * 10 < lenJ * 6) {     // only part of their line: that part's romaji
                        String piece = slice(o.text, ro, theirs[j], u[2], u[3]);
                        if (piece != null) r = piece;
                    }
                    parts.get(u[0]).add(new Part(tr, r, false, false));
                }
                continue;
            }
            int[] cuts = new int[users.size() - 1];
            for (int u = 1; u < users.size(); u++) cuts[u - 1] = theirs[j].from[users.get(u)[2]];
            String[] pieces = ro.isEmpty() ? null : RomajiSplitter.split(o.text, ro, cuts);
            for (int u = 0; u < users.size(); u++) {
                boolean later = u > 0;
                parts.get(users.get(u)[0]).add(new Part(tr, pieces != null ? pieces[u] : ro, later, later && pieces == null));
            }
        }

        int got = 0;
        for (int i = 0; i < n; i++) {
            List<Part> ps = parts.get(i);
            if (ps.isEmpty()) continue;
            Lyrics.Line b = base.get(i);
            boolean any = false;
            String tr = join(ps, true), ro = join(ps, false);
            if ((b.trans == null || b.trans.isEmpty()) && !tr.isEmpty()) {
                b.trans = tr;
                any = true;
            }
            if ((b.roma == null || b.roma.isEmpty()) && !ro.isEmpty()) {
                b.roma = ro;
                any = true;
            }
            if (any) got++;
        }
        return got;
    }

    /** The romaji of characters first..last of one of their lines, or null when it can't be told. */
    private static String slice(String text, String roma, CharFold.Norm nj, int first, int last) {
        int start = first > 0 ? nj.from[first] : 0;
        int end = last < nj.n - 1 ? nj.from[last + 1] : text.length();
        List<Integer> cuts = new ArrayList<Integer>(2);
        if (start > 0) cuts.add(start);
        if (end < text.length() && end > start) cuts.add(end);
        if (cuts.isEmpty()) return roma;
        int[] c = new int[cuts.size()];
        for (int k = 0; k < c.length; k++) c[k] = cuts.get(k);
        String[] p = RomajiSplitter.split(text, roma, c);
        if (p == null) return null;
        return start > 0 ? p[1] : p[0];
    }

    /** What a line received, in their order; carried-over text only when it has nothing of its own. */
    private static String join(List<Part> ps, boolean trans) {
        StringBuilder own = new StringBuilder(), carried = new StringBuilder();
        for (Part p : ps) {
            String s = trans ? p.trans : p.roma;
            if (s == null || s.isEmpty()) continue;
            StringBuilder sb = (trans ? p.transCarried : p.romaCarried) ? carried : own;
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
        }
        return own.length() > 0 ? own.toString() : carried.toString();
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.equals("//") ? "" : s;
    }
}
