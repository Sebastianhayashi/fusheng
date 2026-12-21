package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Word-timed (逐字) lyrics. Stored in QRC syntax with absolute milliseconds:
 * <pre>[lineStart,lineDur]字(start,dur)字(start,dur)…</pre>
 * QQ Music delivers this format (QRC); Kugou's KRC, NetEase's YRC and Musixmatch's richsync are
 * converted to it. The words are attached to the ordinary LRC lines by matching text around each
 * line's time, so translations / romaji keep working unchanged.
 */
public final class WordLyrics {

    /** One word-timed line. */
    public static final class WLine {
        public long start, dur;
        public final List<String> words = new ArrayList<String>();
        public final List<long[]> times = new ArrayList<long[]>();   // {start, dur} per word

        public String text() {
            StringBuilder sb = new StringBuilder();
            for (String w : words) sb.append(w);
            return sb.toString();
        }
    }

    private static final Pattern LINE = Pattern.compile("^\\[(\\d+),(\\d+)\\](.*)$");
    private static final Pattern QRC_WORD = Pattern.compile("(.*?)\\((\\d+),(\\d+)\\)");
    private static final Pattern KRC_WORD = Pattern.compile("<(\\d+),(\\d+),\\d+>([^<]*)");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),-?\\d+\\)((?:(?!\\(\\d+,\\d+,-?\\d+\\)).)*)");
    private static final Pattern LYRIC_CONTENT = Pattern.compile("LyricContent=\"([\\s\\S]*?)\"\\s*/>");

    private WordLyrics() {}

    /** Parses QRC text (plain, or the XML document QQ wraps it in). */
    public static List<WLine> parseQrc(String qrc) {
        List<WLine> out = new ArrayList<WLine>();
        if (qrc == null) return out;
        String text = qrc;
        if (text.contains("LyricContent=")) {
            Matcher m = LYRIC_CONTENT.matcher(text);
            if (!m.find()) return out;
            text = QqMusicSource.unescape(m.group(1));
        }
        for (String raw : text.replace("\r", "").split("\n")) {
            Matcher lm = LINE.matcher(raw.trim());
            if (!lm.matches()) continue;
            WLine l = new WLine();
            l.start = Long.parseLong(lm.group(1));
            l.dur = Long.parseLong(lm.group(2));
            Matcher wm = QRC_WORD.matcher(lm.group(3));
            while (wm.find()) {
                l.words.add(wm.group(1));
                l.times.add(new long[]{Long.parseLong(wm.group(2)), Long.parseLong(wm.group(3))});
            }
            if (!l.words.isEmpty() && !l.text().trim().isEmpty()) out.add(l);
        }
        return out;
    }

    /** Kugou KRC ([start,dur]<offset,dur,0>word…, offsets relative to the line) → QRC text. */
    public static String krcToQrc(String krc) {
        if (krc == null) return "";
        List<WLine> lines = new ArrayList<WLine>();
        for (String raw : krc.replace("\r", "").split("\n")) {
            Matcher lm = LINE.matcher(raw.trim());
            if (!lm.matches()) continue;
            WLine l = new WLine();
            l.start = Long.parseLong(lm.group(1));
            l.dur = Long.parseLong(lm.group(2));
            Matcher wm = KRC_WORD.matcher(lm.group(3));
            while (wm.find()) {
                l.words.add(wm.group(3));
                l.times.add(new long[]{l.start + Long.parseLong(wm.group(1)), Long.parseLong(wm.group(2))});
            }
            if (!l.words.isEmpty() && !l.text().trim().isEmpty()) lines.add(l);
        }
        return toQrc(lines);
    }

    /** NetEase YRC ([start,dur](start,dur,0)word…, absolute times; "{…}" credit lines) → QRC text. */
    public static String yrcToQrc(String yrc) {
        if (yrc == null) return "";
        List<WLine> lines = new ArrayList<WLine>();
        for (String raw : yrc.replace("\r", "").split("\n")) {
            Matcher lm = LINE.matcher(raw.trim());
            if (!lm.matches()) continue;
            WLine l = new WLine();
            l.start = Long.parseLong(lm.group(1));
            l.dur = Long.parseLong(lm.group(2));
            Matcher wm = YRC_WORD.matcher(lm.group(3));
            while (wm.find()) {
                l.words.add(wm.group(3));
                l.times.add(new long[]{Long.parseLong(wm.group(1)), Long.parseLong(wm.group(2))});
            }
            if (!l.words.isEmpty() && !l.text().trim().isEmpty()) lines.add(l);
        }
        return toQrc(lines);
    }

    /** Serialises lines back to QRC text. Word text that ends in "(digits,digits)" cannot occur. */
    public static String toQrc(List<WLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (WLine l : lines) {
            sb.append('[').append(l.start).append(',').append(l.dur).append(']');
            for (int i = 0; i < l.words.size(); i++) {
                long[] t = l.times.get(i);
                sb.append(l.words.get(i)).append('(').append(t[0]).append(',').append(t[1]).append(')');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ alignment

    private static final int LEAD_MS = 700;        // a word may start this long before its LRC line
    private static final int TAIL_MS = 100;        // … or this long after the next line's time
    private static final int LAST_LINE_MS = 30000; // window of the last line
    private static final int MAX_WINDOW = 500;     // characters looked at for one line
    private static final int NEAR_ANCHORS = 5;     // anchors used for the local time offset

    /** The word source as one stream of normalised characters, each with its own time. */
    private static final class Stream {
        char[] ch = new char[1024];
        long[] s = new long[1024], e = new long[1024];
        int n;

        void add(char c, long start, long end) {
            if (n == ch.length) {
                ch = java.util.Arrays.copyOf(ch, n * 2);
                s = java.util.Arrays.copyOf(s, n * 2);
                e = java.util.Arrays.copyOf(e, n * 2);
            }
            ch[n] = c;
            s[n] = start;
            e[n] = end;
            n++;
        }
    }

    /**
     * Attaches word timing to the LRC lines. The word source is treated as one stream of characters
     * with times: the time difference between the two copies is estimated from lines that occur
     * exactly once in both, then each LRC line looks for its own characters among the words sung
     * around its time. So it does not matter if the other copy breaks its lines differently, has
     * extra ad-libs, writes a few characters differently, or starts a few seconds earlier / later.
     * Punctuation, spaces, case and simplified / traditional differences are ignored.
     * Returns the number of lines that got word timing.
     */
    public static int attach(List<Lyrics.Line> lines, List<WLine> words, ChineseConverter conv) {
        if (lines == null) return 0;
        for (Lyrics.Line l : lines) {
            l.wt = null;
            l.wf = null;
        }
        if (words == null || words.isEmpty() || lines.isEmpty()) return 0;
        CharFold folder = new CharFold(conv);

        // the word source as a character stream
        Stream st = new Stream();
        int[] lineAt = new int[words.size()];          // stream index where each word line starts
        for (int w = 0; w < words.size(); w++) {
            WLine wl = words.get(w);
            lineAt[w] = st.n;
            for (int i = 0; i < wl.words.size(); i++) {
                long[] t = wl.times.get(i);
                CharFold.Norm nw = folder.norm(wl.words.get(i));
                for (int k = 0; k < nw.n; k++) {
                    st.add(nw.ch[k], t[0] + t[1] * k / nw.n, t[0] + t[1] * (k + 1) / nw.n);
                }
            }
        }
        if (st.n == 0) return 0;
        String stream = new String(st.ch, 0, st.n);

        // our lines
        int n = lines.size();
        CharFold.Norm[] ours = new CharFold.Norm[n];
        String[] keys = new String[n];
        Map<String, Integer> seen = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            String text = lines.get(i).text == null ? "" : lines.get(i).text;
            ours[i] = folder.norm(text);
            keys[i] = ours[i].key();
            Integer c = seen.get(keys[i]);
            seen.put(keys[i], c == null ? 1 : c + 1);
        }

        // anchors: lines that occur exactly once on both sides tell how far apart the two copies are
        List<long[]> anchors = new ArrayList<long[]>();   // {our time, our time - their time}
        for (int i = 0; i < n; i++) {
            if (keys[i].length() < 4 || seen.get(keys[i]) != 1) continue;
            int at = stream.indexOf(keys[i]);
            if (at < 0 || stream.indexOf(keys[i], at + 1) >= 0) continue;
            anchors.add(new long[]{lines.get(i).time, lines.get(i).time - st.s[at]});
        }
        if (anchors.isEmpty()) {
            // nothing unique (e.g. only repeated lines): pair equal lines in order instead
            Map<String, LinkedList<Integer>> byKey = new HashMap<String, LinkedList<Integer>>();
            for (int w = 0; w < words.size(); w++) {
                int end = w + 1 < words.size() ? lineAt[w + 1] : st.n;
                if (end <= lineAt[w]) continue;
                String k = stream.substring(lineAt[w], end);
                LinkedList<Integer> q = byKey.get(k);
                if (q == null) byKey.put(k, q = new LinkedList<Integer>());
                q.add(w);
            }
            int used = -1;
            for (int i = 0; i < n; i++) {
                LinkedList<Integer> q = keys[i].isEmpty() ? null : byKey.get(keys[i]);
                if (q == null) continue;
                while (!q.isEmpty() && q.peekFirst() <= used) q.removeFirst();
                if (q.isEmpty()) continue;
                used = q.removeFirst();
                anchors.add(new long[]{lines.get(i).time, lines.get(i).time - st.s[lineAt[used]]});
            }
        }
        if (anchors.isEmpty()) return 0;
        CharFold.sortByTime(anchors);

        int count = 0;
        for (int i = 0; i < n; i++) {
            CharFold.Norm a = ours[i];
            if (a.n == 0) continue;
            Lyrics.Line line = lines.get(i);
            long off = CharFold.localOffset(anchors, line.time, NEAR_ANCHORS);
            long next = Long.MAX_VALUE;
            for (int k = i + 1; k < n; k++) {
                if (lines.get(k).time > line.time) {
                    next = lines.get(k).time;
                    break;
                }
            }
            long lo = line.time - LEAD_MS;
            long hi = next == Long.MAX_VALUE ? line.time + LAST_LINE_MS : next + TAIL_MS;
            int from = -1, to = -1;
            for (int j = 0; j < st.n; j++) {
                long t = st.s[j] + off;
                if (t >= lo && t < hi) {
                    if (from < 0) from = j;
                    to = j;
                }
            }
            if (from < 0) continue;
            if (to - from + 1 > MAX_WINDOW) to = from + MAX_WINDOW - 1;
            int[] match = folder.locate(a, st.ch, st.s, stream, from, to, off, line.time, false);
            if (match != null && setTiming(line, a, match, st, off)) count++;
        }
        return count;
    }

    /** Builds the time → filled-fraction curve of one line from its matched characters. */
    private static boolean setTiming(Lyrics.Line l, CharFold.Norm a, int[] match, Stream st, long off) {
        int total = l.text.length();
        if (total <= 0) return false;
        long[] t = new long[a.n * 2 + 1];
        float[] f = new float[a.n * 2 + 1];
        int k = 0;
        long last = Long.MIN_VALUE;
        float lastF = 0f;
        for (int i = 0; i < a.n; i++) {
            int j = match[i];
            if (j < 0) continue;
            long s = Math.max(st.s[j] + off, last), e = Math.max(st.e[j] + off, s);
            float f0 = Math.max(a.from[i] / (float) total, lastF);
            float f1 = Math.max((a.from[i] + a.len[i]) / (float) total, f0);
            if (k == 0 && f0 > 0f) {       // leading punctuation etc.: filled the moment the singing starts
                t[k] = s;
                f[k++] = 0f;
            }
            t[k] = s;
            f[k++] = f0;
            t[k] = e;
            f[k++] = f1;
            last = e;
            lastF = f1;
        }
        if (k == 0) return false;
        l.wt = java.util.Arrays.copyOf(t, k);
        l.wf = java.util.Arrays.copyOf(f, k);
        return true;
    }

    /** How many of the lines have text that word timing could be attached to. */
    public static int singable(List<Lyrics.Line> lines, ChineseConverter conv) {
        int c = 0;
        for (Lyrics.Line l : lines) if (!TextNorm.norm(l.text, conv).isEmpty()) c++;
        return c;
    }

    /** How many of the base lines the word lines can be attached to (the lines are not changed). */
    public static int coverage(List<Lyrics.Line> base, List<WLine> words, ChineseConverter conv) {
        List<Lyrics.Line> copy = new ArrayList<Lyrics.Line>();
        for (Lyrics.Line l : base) copy.add(new Lyrics.Line(l.time, l.text));
        return attach(copy, words, conv);
    }

    /**
     * One line for the status display: where the word timing is from, or what each source answered
     * when none was found (log = "netease=none;qq=nosong;kugou=diff:5/40;musixmatch=err:HTTP 401").
     * "" when there is nothing to say.
     */
    public static String describe(String source, int wordLines, int textLines, String log, boolean searching) {
        if (wordLines > 0) {
            String from = source == null || source.isEmpty() ? "有" : sourceName(source);
            return "逐字歌詞：" + from + "（" + wordLines + "/" + textLines + " 行）";
        }
        if (searching) return "逐字歌詞：尋找中…";
        if (log == null || log.trim().isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String part : log.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String st = part.substring(eq + 1), text;
            if (st.startsWith("ok")) text = "有";
            else if (st.equals("none")) text = "這首沒有逐字";
            else if (st.equals("nosong")) text = "找不到這首歌";
            else if (st.startsWith("diff:")) text = "歌詞對不上（" + st.substring(5) + " 行）";
            else if (st.startsWith("err:")) text = "連線失敗（" + st.substring(4) + "）";
            else text = st;
            if (sb.length() > 0) sb.append("、");
            sb.append(sourceName(part.substring(0, eq))).append(' ').append(text);
        }
        return sb.length() == 0 ? "" : "逐字歌詞：沒有（" + sb + "）";
    }

    private static String sourceName(String id) {
        if ("netease".equals(id)) return "網易雲";
        if ("qq".equals(id)) return "QQ音樂";
        if ("kugou".equals(id)) return "酷狗";
        if ("musixmatch".equals(id)) return "Musixmatch";
        if ("lrclib".equals(id)) return "LRCLIB";
        return id;
    }

    /** Filled fraction (0..1) of a line with word timing at time t. */
    public static float fraction(Lyrics.Line l, long t) {
        long[] wt = l.wt;
        float[] wf = l.wf;
        if (wt == null || wt.length == 0) return -1f;
        if (t <= wt[0]) return wf[0];
        int last = wt.length - 1;
        if (t >= wt[last]) return 1f;
        int lo = 0, hi = last;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (wt[mid] <= t) lo = mid;
            else hi = mid;
        }
        long span = wt[hi] - wt[lo];
        if (span <= 0) return wf[hi];
        return wf[lo] + (wf[hi] - wf[lo]) * (float) (t - wt[lo]) / (float) span;
    }
}
