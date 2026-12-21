package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Lyrics without timing — plain text, or every line at 00:00 — which is all some songs have. Rather
 * than showing nothing, their lines get times estimated from the song's length: after an intro and
 * before an outro, each line in proportion to how much there is to sing in it, with a pause between
 * verses; credit lines ("作詞：…") go into the intro. The result is marked {@code estimated} so the
 * screens can say the scrolling is a guess (the per-song time offset still applies).
 */
public final class PlainLyrics {

    /** Fewer sung lines than this is not worth showing ("暂无歌词", a lone credit line…). */
    static final int MIN_LINES = 3;

    private static final Pattern NO_LYRICS = Pattern.compile(
            "(?i)(暂无歌词|暫無歌詞|纯音乐|純音樂|没有填词|沒有填詞|歌词正在制作|歌詞正在製作|no lyrics|lyrics not available)");
    /** Weight of the pause between two verses, in the units of {@link #weight}. */
    private static final double PAUSE = 2.0;

    private PlainLyrics() {}

    /**
     * Unsynced lyrics as RawLyrics (lrc = the text as delivered, {@code plain} set; times come later from
     * {@link #estimate}), or null when there are fewer than {@link #MIN_LINES} sung lines.
     */
    public static RawLyrics raw(String source, String lrc, String tlrc, String rlrc, String title, String artist) {
        if (sungLines(LrcParser.plainRows(lrc)) < MIN_LINES) return null;
        RawLyrics r = RawLyrics.of(source, lrc, tlrc, title, artist);
        r.rlrc = rlrc == null ? "" : rlrc;
        r.plain = true;
        return r;
    }

    /** True for text that is only usable without its timing (see {@link #raw}). */
    public static boolean usable(String text) {
        return sungLines(LrcParser.plainRows(text)) >= MIN_LINES;
    }

    /** "此歌曲为没有填词的纯音乐，请您欣赏" on its own, with or without a time tag. */
    public static boolean pureMusic(String lrc) {
        List<String> rows = nonEmpty(LrcParser.plainRows(lrc));
        if (rows.isEmpty() || rows.size() > 3) return false;
        for (String r : rows) if (r.contains("纯音乐") || r.contains("純音樂")) return true;
        return false;
    }

    static int sungLines(List<String> rows) {
        int n = 0;
        for (String r : rows) {
            if (!r.isEmpty() && !TextNorm.isCreditLine(r) && !NO_LYRICS.matcher(r).find()) n++;
        }
        return n;
    }

    /**
     * Gives plain lyrics times estimated from the song's length (0 = unknown), and pairs a plain
     * translation / romaji with them line by line (dropped when the number of lines differs).
     */
    public static void estimate(RawLyrics r, long durMs) {
        if (r == null || !r.plain) return;
        List<Lyrics.Line> lines = times(LrcParser.plainRows(r.lrc), durMs);
        r.lrc = toLrc(lines);
        r.tlrc = pair(lines, r.tlrc);
        r.rlrc = pair(lines, r.rlrc);
        r.plain = false;
        r.estimated = true;
    }

    /** The rows (see {@link LrcParser#plainRows}) with estimated times; pauses ("") are not lines. */
    static List<Lyrics.Line> times(List<String> rows, long durMs) {
        List<String> text = new ArrayList<String>();
        List<Boolean> pauseBefore = new ArrayList<Boolean>();
        boolean pause = false;
        for (String row : rows) {
            if (row.isEmpty()) {
                pause = !text.isEmpty();
                continue;
            }
            text.add(row);
            pauseBefore.add(pause);
            pause = false;
        }
        int n = text.size();
        List<Lyrics.Line> out = new ArrayList<Lyrics.Line>(n);
        if (n == 0) return out;

        // credits (and a "Title - Artist" header above them) at the top, credits at the very end
        List<Lyrics.Line> probe = new ArrayList<Lyrics.Line>(n);
        for (String s : text) probe.add(new Lyrics.Line(0, s));
        boolean[] credit = LrcParser.creditLines(probe);
        int head = 0;
        while (head < n && credit[head]) head++;
        int tail = n;
        while (tail > head && credit[tail - 1]) tail--;
        if (head == n) {                       // nothing but credits: one after another
            for (int i = 0; i < n; i++) out.add(new Lyrics.Line(i * 2000L, text.get(i)));
            return out;
        }

        double[] w = new double[n];
        double total = 0;
        for (int i = head; i < tail; i++) {
            w[i] = weight(text.get(i));
            if (i > head && pauseBefore.get(i)) total += PAUSE;
            total += w[i];
        }
        long d = durMs > 0 ? durMs : Math.round(total * 1000) + 25000;
        long intro = clamp(Math.round(d * 0.08), 4000, 20000);
        long outro = clamp(Math.round(d * 0.06), 3000, 15000);
        if (d - intro - outro < (tail - head) * 1000L) {      // a very short track (or a preview)
            intro = Math.round(d * 0.03);
            outro = Math.round(d * 0.02);
        }
        double scale = (d - intro - outro) / total;            // ms per unit of weight

        long step = head == 0 ? 0 : Math.max(1, Math.min(1500, intro / (head + 1)));
        long last = -1;
        for (int i = 0; i < head; i++) last = add(out, i * step, text.get(i), last);
        double t = intro;
        for (int i = head; i < tail; i++) {
            if (i > head && pauseBefore.get(i)) t += PAUSE * scale;
            last = add(out, Math.round(t), text.get(i), last);
            t += w[i] * scale;
        }
        for (int i = tail; i < n; i++) last = add(out, Math.round(t) + 1000 + (i - tail) * 1500L, text.get(i), last);
        return out;
    }

    private static long add(List<Lyrics.Line> out, long time, String text, long last) {
        long t = Math.max(time, last + 10);                    // equal times would read as a translation
        out.add(new Lyrics.Line(t, text));
        return t;
    }

    private static long clamp(long v, long lo, long hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** About how long a line takes to sing, in seconds: a breath plus ~3.7 syllables a second. */
    static double weight(String line) {
        return 0.6 + 0.27 * syllables(line);
    }

    /** CJK characters, kana and hangul count one each; a Latin word counts its vowel groups. */
    static double syllables(String s) {
        double n = 0;
        int word = 0;
        boolean inWord = false, vowel = false;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (TextNorm.isHan(cp) || TextNorm.isKana(cp) || TextNorm.isHangul(cp)) {
                if (inWord) n += Math.max(1, word);
                inWord = false;
                word = 0;
                n += 1;
            } else if (Character.isLetter(cp)) {
                boolean v = "aeiouyàáâãäåèéêëìíîïòóôõöùúûüAEIOUYÀÁÂÃÄÅÈÉÊËÌÍÎÏÒÓÔÕÖÙÚÛÜ".indexOf(cp) >= 0;
                if (v && !vowel) word++;
                vowel = v;
                inWord = true;
            } else if (Character.isDigit(cp)) {
                if (!inWord) word = 0;
                inWord = true;
                word++;
                vowel = false;
            } else {
                if (inWord) n += Math.max(1, word);
                inWord = false;
                word = 0;
                vowel = false;
            }
        }
        if (inWord) n += Math.max(1, word);
        return n;
    }

    /** A plain translation / romaji given the times of the lines it belongs to, or "" when it doesn't fit. */
    static String pair(List<Lyrics.Line> lines, String other) {
        if (other == null || other.trim().isEmpty()) return "";
        List<String> o = nonEmpty(LrcParser.plainRows(other));
        List<Lyrics.Line> target = lines;
        if (o.size() != target.size()) {      // a translation often leaves out the credit lines
            target = new ArrayList<Lyrics.Line>();
            boolean[] credit = LrcParser.creditLines(lines);
            for (int i = 0; i < lines.size(); i++) if (!credit[i]) target.add(lines.get(i));
            if (o.size() != target.size()) {
                List<String> sung = new ArrayList<String>();
                for (String s : o) if (!TextNorm.isCreditLine(s)) sung.add(s);
                if (sung.size() != target.size()) return "";
                o = sung;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < o.size(); i++) {
            sb.append('[').append(TextNorm.lrcTime(target.get(i).time)).append(']').append(o.get(i)).append('\n');
        }
        return sb.toString();
    }

    static String toLrc(List<Lyrics.Line> lines) {
        StringBuilder sb = new StringBuilder();
        for (Lyrics.Line l : lines) sb.append('[').append(TextNorm.lrcTime(l.time)).append(']').append(l.text).append('\n');
        return sb.toString();
    }

    private static List<String> nonEmpty(List<String> rows) {
        List<String> out = new ArrayList<String>(rows.size());
        for (String r : rows) if (!r.isEmpty()) out.add(r);
        return out;
    }
}
