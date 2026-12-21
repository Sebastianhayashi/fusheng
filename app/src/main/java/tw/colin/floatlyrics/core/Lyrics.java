package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.List;

/** Parsed, time-sorted lyrics for one track. */
public final class Lyrics {

    public static final class Line {
        public final long time;   // ms from track start
        public String text;       // original line ("" = interlude)
        public String trans;      // optional translation
        public String roma;       // optional romanisation (Japanese)
        /** Word timing (逐字): times (ms) and the filled fraction of the text at each time; null = none. */
        public long[] wt;
        public float[] wf;

        public Line(long time, String text) {
            this.time = time;
            this.text = text == null ? "" : text;
        }
    }

    public final List<Line> lines;
    public String source = "";       // netease / lrclib / manual
    public String matchTitle = "";
    public String matchArtist = "";
    public boolean instrumental;
    public boolean japanese;
    public boolean manual;
    /** "" = translation shipped with the lyrics, otherwise netease / google / ai. */
    public String transSource = "";
    /** Where the romaji came from: netease / google / ai ("" = none). */
    public String romaSource = "";
    /** Where the word timing (逐字) is from, and what the last search for it found per source. */
    public String wordSource = "";
    public String wordLog = "";
    /** Not Chinese (Japanese / Korean / English…): a candidate for translation. */
    public boolean foreign;
    /** The translation / romaji was matched to these lines by an older version: match it again. */
    public boolean needsRealign;
    /** The source had no timing: the line times are estimated from the song's length (see PlainLyrics). */
    public boolean estimated;

    public Lyrics(List<Line> lines) {
        this.lines = lines == null ? new ArrayList<Line>() : lines;
    }

    public static Lyrics instrumental(String source) {
        Lyrics l = new Lyrics(new ArrayList<Line>());
        l.instrumental = true;
        l.source = source == null ? "" : source;
        return l;
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /** Index of the last line whose time is <= t, or -1 when t is before the first line. */
    public int indexAt(long t) {
        int lo = 0, hi = lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).time <= t) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    public boolean hasRomaji() {
        for (Line l : lines) if (l.roma != null && !l.roma.isEmpty()) return true;
        return false;
    }

    /** Some lines carry word timing (逐字). */
    public boolean hasWords() {
        for (Line l : lines) if (l.wt != null) return true;
        return false;
    }

    /**
     * Line i has the same romaji as the line before although its text is different: one romaji line
     * for a phrase that spans both lines and could not be split. Shown once in a list of lines.
     */
    public boolean repeatsRomaji(int i) {
        if (i <= 0 || i >= lines.size()) return false;
        Line a = lines.get(i - 1), b = lines.get(i);
        if (a.roma == null || b.roma == null || b.roma.trim().isEmpty() || !a.roma.trim().equals(b.roma.trim())) return false;
        return !a.text.trim().equals(b.text.trim());
    }

    /** Lines with word timing / lines with text. */
    public int wordLineCount() {
        int c = 0;
        for (Line l : lines) if (l.wt != null) c++;
        return c;
    }

    public int textLineCount() {
        int c = 0;
        for (Line l : lines) if (l.text != null && !l.text.trim().isEmpty()) c++;
        return c;
    }

    /** Filled fraction (0..1) of line i from its word timing, or -1 when the line has none. */
    public float wordFraction(int i, long t) {
        if (i < 0 || i >= lines.size()) return -1f;
        return WordLyrics.fraction(lines.get(i), t);
    }

    public boolean hasTranslation() {
        for (Line l : lines) if (l.trans != null && !l.trans.isEmpty()) return true;
        return false;
    }

    /**
     * Karaoke fill progress (0..1) of line i at time t. The fill runs until the next line starts,
     * but is capped by a length-based estimate so a line followed by a long instrumental gap
     * does not crawl.
     */
    public float progress(int i, long t, long trackDurationMs) {
        if (i < 0 || i >= lines.size()) return 0f;
        Line l = lines.get(i);
        long end;
        if (i + 1 < lines.size()) end = lines.get(i + 1).time;
        else if (trackDurationMs > l.time) end = trackDurationMs;
        else end = l.time + 6000;
        long dur = end - l.time;
        long cap = 1500 + (long) l.text.codePointCount(0, l.text.length()) * 350L;
        if (dur > cap) dur = cap;
        if (dur <= 0) return 1f;
        float p = (float) (t - l.time) / (float) dur;
        return p < 0 ? 0 : (p > 1 ? 1 : p);
    }
}
