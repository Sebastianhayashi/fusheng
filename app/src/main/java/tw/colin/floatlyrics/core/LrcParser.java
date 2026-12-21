package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * LRC parser. Handles: multiple time tags per line, [mm:ss], [mm:ss.xx], [mm:ss.xxx], [mm:ss:xx],
 * [h:mm:ss.xx], [offset:±ms], enhanced word tags &lt;mm:ss.xx&gt;, NetEase JSON credit lines,
 * CRLF/BOM, and bilingual files that repeat a timestamp for the translation line.
 */
public final class LrcParser {

    private static final Pattern WORD_TAG = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    private LrcParser() {}

    public static List<Lyrics.Line> parse(String lrc) {
        List<Lyrics.Line> out = new ArrayList<Lyrics.Line>();
        if (lrc == null || lrc.isEmpty()) return out;
        long offset = 0;
        String[] rows = lrc.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String raw : rows) {
            String row = raw.trim();
            while (!row.isEmpty() && row.charAt(0) == '﻿') row = row.substring(1).trim();
            if (row.isEmpty()) continue;

            if (row.charAt(0) == '{') {           // NetEase credit line: {"t":0,"c":[{"tx":"..."}]}
                Lyrics.Line l = parseJsonLine(row);
                if (l != null) out.add(l);
                continue;
            }

            List<Long> times = new ArrayList<Long>(2);
            int i = 0;
            while (i < row.length() && row.charAt(i) == '[') {
                int close = row.indexOf(']', i);
                if (close < 0) break;
                String tag = row.substring(i + 1, close).trim();
                long t = parseTime(tag);
                if (t >= 0) {
                    times.add(t);
                } else {
                    int colon = tag.indexOf(':');
                    if (colon > 0) {
                        String key = tag.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                        if (key.equals("offset")) {
                            String v = tag.substring(colon + 1).trim().replace("+", "");
                            try {
                                offset = Long.parseLong(v);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
                i = close + 1;
            }
            if (times.isEmpty()) continue;
            String text = WORD_TAG.matcher(row.substring(i)).replaceAll("").trim();
            for (Long t : times) out.add(new Lyrics.Line(t, text));
        }

        if (offset != 0) {
            List<Lyrics.Line> shifted = new ArrayList<Lyrics.Line>(out.size());
            for (Lyrics.Line l : out) {
                long t = l.time - offset;           // positive offset = show lyrics earlier
                shifted.add(new Lyrics.Line(t < 0 ? 0 : t, l.text));
            }
            out = shifted;
        }

        // Stable sort keeps file order for equal timestamps.
        Collections.sort(out, new Comparator<Lyrics.Line>() {
            @Override
            public int compare(Lyrics.Line a, Lyrics.Line b) {
                return a.time < b.time ? -1 : (a.time == b.time ? 0 : 1);
            }
        });

        // Same timestamp twice in a row: second non-empty line is treated as the translation.
        List<Lyrics.Line> merged = new ArrayList<Lyrics.Line>(out.size());
        for (Lyrics.Line l : out) {
            Lyrics.Line prev = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (prev != null && prev.time == l.time) {
                if (l.text.isEmpty() || l.text.equals(prev.text)) continue;
                if (prev.text.isEmpty()) {
                    prev.text = l.text;
                    continue;
                }
                if (prev.trans == null) {
                    prev.trans = l.text;
                    continue;
                }
            }
            merged.add(l);
        }
        return merged;
    }

    /** Attach translation lines (e.g. NetEase tlyric) to the nearest original line (150 ms; up to 1 s when unambiguous). */
    public static void mergeTranslation(List<Lyrics.Line> base, List<Lyrics.Line> trans) {
        mergeByTime(base, trans, false);
    }

    /** Attach romanised lines (e.g. NetEase romalrc) to the nearest original line (150 ms; up to 1 s when unambiguous). */
    public static void mergeRomaji(List<Lyrics.Line> base, List<Lyrics.Line> roma) {
        mergeByTime(base, roma, true);
    }

    private static void mergeByTime(List<Lyrics.Line> base, List<Lyrics.Line> trans, boolean roma) {
        if (base == null || trans == null || trans.isEmpty()) return;
        Set<Integer> used = new HashSet<Integer>();
        int[] got = new int[base.size()];                 // translation line each base line took, -1 = none
        java.util.Arrays.fill(got, -1);
        boolean[] credit = creditLines(base);             // "作詞：…" and the like never take one
        for (int i = 0; i < base.size(); i++) {
            Lyrics.Line b = base.get(i);
            if (b.text.isEmpty() || credit[i]) continue;
            int best = -1;
            long bestDiff = Long.MAX_VALUE;
            int lo = 0, hi = trans.size() - 1, pos = trans.size();
            while (lo <= hi) {                    // first index with time >= b.time
                int mid = (lo + hi) >>> 1;
                if (trans.get(mid).time >= b.time) {
                    pos = mid;
                    hi = mid - 1;
                } else {
                    lo = mid + 1;
                }
            }
            for (int k = pos - 1; k <= pos + 1; k++) {
                if (k < 0 || k >= trans.size() || used.contains(k)) continue;
                long d = Math.abs(trans.get(k).time - b.time);
                if (d < bestDiff) {
                    bestDiff = d;
                    best = k;
                }
            }
            if (best >= 0 && bestDiff <= 150) {
                used.add(best);                   // taken by this line even when there is nothing to show
                String tr = trans.get(best).text.trim();
                if (tr.isEmpty() || tr.equals("//") || tr.equals(b.text)) continue;
                got[i] = best;
                if (roma) b.roma = tr;
                else b.trans = tr;
            }
        }
        // A translation line a little further off (up to 1 s, e.g. a translator's timing): attached when
        // it and the line are each other's nearest unmatched counterpart and the order is kept.
        List<Integer> freeB = new ArrayList<Integer>(), freeT = new ArrayList<Integer>();
        for (int i = 0; i < base.size(); i++) if (got[i] < 0 && !base.get(i).text.isEmpty() && !credit[i]) freeB.add(i);
        for (int k = 0; k < trans.size(); k++) {
            String tr = trans.get(k).text.trim();
            if (!used.contains(k) && !tr.isEmpty() && !tr.equals("//")) freeT.add(k);
        }
        if (freeB.isEmpty() || freeT.isEmpty()) return;
        for (int bi : freeB) {
            long tb = base.get(bi).time;
            int tk = nearest(freeT, trans, tb);
            if (tk < 0 || Math.abs(trans.get(tk).time - tb) > 1000) continue;
            long tt = trans.get(tk).time;
            int back = -1;                        // and the nearest free base line of that translation line is this one
            long backDiff = Long.MAX_VALUE;
            for (int bj : freeB) {
                if (got[bj] >= 0) continue;
                long d = Math.abs(base.get(bj).time - tt);
                if (d < backDiff) {
                    backDiff = d;
                    back = bj;
                }
            }
            if (back != bi) continue;
            boolean inOrder = true;               // matched lines before take earlier translation lines, after later
            for (int i = bi - 1; i >= 0 && inOrder; i--) if (got[i] >= 0) { inOrder = got[i] < tk; break; }
            for (int i = bi + 1; i < base.size() && inOrder; i++) if (got[i] >= 0) { inOrder = got[i] > tk; break; }
            String tr = trans.get(tk).text.trim();
            if (!inOrder || tr.equals(base.get(bi).text)) continue;
            got[bi] = tk;
            freeT.remove(Integer.valueOf(tk));
            if (roma) base.get(bi).roma = tr;
            else base.get(bi).trans = tr;
        }
        // A line of theirs timed on our credits (their copy spaces the credit block differently): it
        // belongs to the first sung line, when that one got nothing (up to 5 s away).
        int f = -1;
        long creditStart = Long.MAX_VALUE;
        for (int i = 0; i < base.size() && f < 0; i++) {
            if (base.get(i).text.isEmpty()) continue;
            if (credit[i]) creditStart = Math.min(creditStart, base.get(i).time);
            else f = i;
        }
        if (f <= 0 || creditStart == Long.MAX_VALUE || got[f] >= 0) return;
        long tf = base.get(f).time;
        int pick = -1;
        for (int k : freeT) {
            long tk = trans.get(k).time;
            if (tk < creditStart - 150 || tk > tf + 150 || tf - tk > 5000) continue;
            if (pick < 0 || tk >= trans.get(pick).time) pick = k;
        }
        if (pick < 0) return;
        String tr = trans.get(pick).text.trim();
        if (TextNorm.isCreditLine(tr) || tr.equals(base.get(f).text)) return;
        for (int i = f + 1; i < base.size(); i++) if (got[i] >= 0) { if (got[i] < pick) return; break; }
        if (roma) base.get(f).roma = tr;
        else base.get(f).trans = tr;
    }

    /**
     * Which lines are credits rather than lyrics: "作詞：…", "曲：…", "Lyrics by …", and a "title -
     * artist" line heading such credits (QQ Music / Kugou start their lyrics with one).
     */
    static boolean[] creditLines(List<Lyrics.Line> lines) {
        boolean[] c = new boolean[lines.size()];
        int first = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).text;
            if (TextNorm.isCreditLine(t)) c[i] = true;
            if (first < 0 && !t.trim().isEmpty()) first = i;
        }
        if (first >= 0 && !c[first] && lines.get(first).text.contains(" - ")) {
            for (int i = first + 1; i < lines.size() && i <= first + 2; i++) if (c[i]) c[first] = true;
        }
        return c;
    }

    private static int nearest(List<Integer> idx, List<Lyrics.Line> lines, long t) {
        int best = -1;
        long bestDiff = Long.MAX_VALUE;
        for (int k : idx) {
            long d = Math.abs(lines.get(k).time - t);
            if (d < bestDiff) {
                bestDiff = d;
                best = k;
            }
        }
        return best;
    }

    /**
     * Copies translations and romaji from {@code other} (a different LRC of the same song, e.g. NetEase
     * with tlyric / romalrc) onto {@code base}, which keeps its own timing and line breaks (see
     * {@link TranslationAligner}). Returns how many base lines received something.
     */
    public static int alignTranslations(List<Lyrics.Line> base, List<Lyrics.Line> other, ChineseConverter conv) {
        return alignTranslations(base, other, conv, true);
    }

    /** @param timed false when the times of {@code base} are only estimated: the text alone decides. */
    public static int alignTranslations(List<Lyrics.Line> base, List<Lyrics.Line> other, ChineseConverter conv,
                                        boolean timed) {
        if (base == null || other == null) return 0;
        int n = 0;
        if (timed && isSynced(base) && isSynced(other)) {
            n = TranslationAligner.align(base, other, conv);
            if (n >= 3) return n;
        }
        // no usable timing, or (almost) nothing around the right times: match the text alone
        List<Lyrics.Line> copy = new ArrayList<Lyrics.Line>(base.size());
        for (Lyrics.Line l : base) {
            Lyrics.Line c = new Lyrics.Line(l.time, l.text);
            c.trans = l.trans;
            c.roma = l.roma;
            copy.add(c);
        }
        int byText = alignByText(copy, other, conv);
        if (byText <= n) return n;
        for (int i = 0; i < base.size(); i++) {
            base.get(i).trans = copy.get(i).trans;
            base.get(i).roma = copy.get(i).roma;
        }
        return byText;
    }

    /**
     * One translation / romaji line that covers several of our lines (in older caches, or from a source
     * whose translation is broken into fewer lines than its lyrics): romaji repeated on consecutive
     * different lines, or one that runs on into the following lines that have none, is split where our
     * lines break when the text allows it; a translation that ran on with it is repeated on those lines
     * (a translation is never split: each line of the phrase shows all of it).
     */
    public static void tidySharedLines(List<Lyrics.Line> lines) {
        int n = lines.size(), i = 0;
        while (i < n) {
            Lyrics.Line a = lines.get(i);
            if (blank(a.roma) || a.text.trim().isEmpty()) {
                i++;
                continue;
            }
            int j = i + 1;                       // end of the run of the same romaji on different lines
            while (j < n && !lines.get(j).text.trim().isEmpty() && a.roma.equals(lines.get(j).roma)
                    && !lines.get(j).text.trim().equals(lines.get(j - 1).text.trim())) j++;
            if (j - i == 1 && RomajiSplitter.fits(a.text, a.roma)) {
                i = j;
                continue;
            }
            int end = -1;
            for (int k = j; k <= Math.min(n, j + 2); k++) {
                if (k > j) {                     // take in a following line that has no romaji of its own
                    Lyrics.Line nx = lines.get(k - 1);
                    if (nx.text.trim().isEmpty() || !blank(nx.roma) || !hasKanaOrLatin(nx.text)) break;
                }
                if (k - i >= 2 && splitRomaji(lines, i, k)) {
                    end = k;
                    break;
                }
            }
            if (end > j && !blank(a.trans)) {
                for (int k = j; k < end; k++) if (blank(lines.get(k).trans)) lines.get(k).trans = a.trans;
            }
            i = Math.max(j, end);
        }
    }

    private static boolean splitRomaji(List<Lyrics.Line> lines, int from, int to) {
        StringBuilder text = new StringBuilder();
        int[] cuts = new int[to - from - 1];
        for (int k = from; k < to; k++) {
            if (k > from) {
                text.append(' ');
                cuts[k - from - 1] = text.length();
            }
            text.append(lines.get(k).text.trim());
        }
        String[] p = RomajiSplitter.split(text.toString(), lines.get(from).roma, cuts);
        if (p == null) return false;
        for (int k = from; k < to; k++) lines.get(k).roma = p[k - from];
        return true;
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static boolean hasKanaOrLatin(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3041 && c <= 0x30FA) || (c < 0x80 && Character.isLetter(c))) return true;
        }
        return false;
    }

    /** The older way: each base line takes the other line with the same (or very similar) text. */
    static int alignByText(List<Lyrics.Line> base, List<Lyrics.Line> other, ChineseConverter conv) {
        java.util.HashMap<String, java.util.ArrayDeque<Lyrics.Line>> byText =
                new java.util.HashMap<String, java.util.ArrayDeque<Lyrics.Line>>();
        List<String> keys = new ArrayList<String>();
        for (Lyrics.Line o : other) {
            boolean hasT = o.trans != null && !o.trans.trim().isEmpty();
            boolean hasR = o.roma != null && !o.roma.trim().isEmpty();
            if (!hasT && !hasR) continue;
            String k = TextNorm.norm(o.text, conv);
            if (k.isEmpty()) continue;
            java.util.ArrayDeque<Lyrics.Line> q = byText.get(k);
            if (q == null) {
                q = new java.util.ArrayDeque<Lyrics.Line>();
                byText.put(k, q);
                keys.add(k);
            }
            q.add(o);
        }
        if (byText.isEmpty()) return 0;
        int matched = 0;
        for (Lyrics.Line b : base) {
            if (b.text.isEmpty() || TextNorm.isCreditLine(b.text)) continue;
            String k = TextNorm.norm(b.text, conv);
            if (k.isEmpty()) continue;
            Lyrics.Line src = null;
            java.util.ArrayDeque<Lyrics.Line> q = byText.get(k);
            if (q != null && !q.isEmpty()) {
                src = q.size() > 1 ? q.poll() : q.peek();   // keep the last one for later repeats (chorus)
            } else if (k.length() >= 4) {
                double best = 0.8;
                String bestKey = null;
                for (String cand : keys) {
                    double sim = TextNorm.sim(k, cand);
                    if (sim > best) {
                        best = sim;
                        bestKey = cand;
                    }
                }
                if (bestKey != null) src = byText.get(bestKey).peek();
            }
            if (src == null) continue;
            boolean got = false;
            if ((b.trans == null || b.trans.isEmpty()) && src.trans != null && !src.trans.trim().isEmpty()) {
                b.trans = src.trans.trim();
                got = true;
            }
            if ((b.roma == null || b.roma.isEmpty()) && src.roma != null && !src.roma.trim().isEmpty()) {
                b.roma = src.roma.trim();
                got = true;
            }
            if (got) matched++;
        }
        return matched;
    }

    /** LRC made of the romaji only, using each line's own time tag (cached as rlrc). */
    public static String buildRomajiLrc(List<Lyrics.Line> lines) {
        StringBuilder sb = new StringBuilder();
        for (Lyrics.Line l : lines) {
            if (l.roma == null || l.roma.trim().isEmpty()) continue;
            sb.append('[').append(TextNorm.lrcTime(l.time)).append(']')
                    .append(l.roma.replace('\n', ' ').trim()).append('\n');
        }
        return sb.toString();
    }

    /** LRC made of the translations only, using each line's own time tag (what gets cached as tlrc). */
    public static String buildTranslationLrc(List<Lyrics.Line> lines) {
        StringBuilder sb = new StringBuilder();
        for (Lyrics.Line l : lines) {
            if (l.trans == null || l.trans.trim().isEmpty()) continue;
            sb.append('[').append(TextNorm.lrcTime(l.time)).append(']')
                    .append(l.trans.replace('\n', ' ').trim()).append('\n');
        }
        return sb.toString();
    }

    public static List<Lyrics.Line> copyWithoutTranslations(List<Lyrics.Line> lines) {
        List<Lyrics.Line> out = new ArrayList<Lyrics.Line>(lines.size());
        for (Lyrics.Line l : lines) out.add(new Lyrics.Line(l.time, l.text));
        return out;
    }

    /** True when timestamps actually vary (some "LRC" files put every line at 00:00). */
    public static boolean isSynced(List<Lyrics.Line> lines) {
        if (lines.size() < 2) return !lines.isEmpty() && lines.get(0).time > 0;
        Set<Long> distinct = new HashSet<Long>();
        for (Lyrics.Line l : lines) distinct.add(l.time);
        return distinct.size() >= Math.max(2, lines.size() / 3);
    }

    // A whole row that only names a part of the song: "[Chorus]", "(Verse 2)", "【間奏】".
    private static final Pattern SECTION_ROW = Pattern.compile(
            "(?i)^[\\[(（【]\\s*(?:pre-?\\s*chorus|chorus|verse|bridge|hook|intro|outro|refrain|interlude|break|"
                    + "instrumental|間奏|间奏|前奏|後奏|后奏|尾奏|副歌|主歌|橋段|桥段|サビ|Aメロ|Bメロ|Cメロ)"
                    + "[^\\])）】]{0,12}[\\])）】]$");

    /**
     * The lines of lyrics that have no usable timing (plain text, or every line at 00:00), in order.
     * Tags are dropped ([ti:…], time tags, &lt;word&gt; tags); "" marks a pause between verses (a blank
     * row, or a "[Chorus]"-style heading).
     */
    public static List<String> plainRows(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.isEmpty()) return out;
        for (String raw : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String row = raw.trim();
            while (!row.isEmpty() && row.charAt(0) == '\uFEFF') row = row.substring(1).trim();
            if (!row.isEmpty() && row.charAt(0) == '{') {             // NetEase credit line
                Lyrics.Line l = parseJsonLine(row);
                if (l == null) continue;
                row = l.text;
            }
            boolean meta = false;
            int i = 0;
            while (i < row.length() && row.charAt(i) == '[') {
                int close = row.indexOf(']', i);
                if (close < 0) break;
                String tag = row.substring(i + 1, close).trim();
                if (parseTime(tag) < 0) {
                    if (tag.indexOf(':') <= 0) break;                 // "[Chorus]": text, not a tag
                    meta = true;
                }
                i = close + 1;
            }
            String t = WORD_TAG.matcher(row.substring(i)).replaceAll("").trim();
            if (t.isEmpty() && meta) continue;                        // [ti:…], [by:…]
            if (t.isEmpty() || SECTION_ROW.matcher(t).matches()) {
                if (!out.isEmpty() && !out.get(out.size() - 1).isEmpty()) out.add("");
                continue;
            }
            out.add(t);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
        return out;
    }

    /** Parses a time tag body; returns -1 if it is not a time (e.g. "ti:Title"). */
    public static long parseTime(String tag) {
        if (tag == null || tag.isEmpty() || !Character.isDigit(tag.charAt(0))) return -1;
        String[] p = tag.split(":");
        try {
            if (p.length == 2) {
                long m = Long.parseLong(p[0].trim());
                double s = Double.parseDouble(p[1].trim());
                if (s < 0 || s >= 60.5) return -1;
                return m * 60000L + Math.round(s * 1000.0);
            }
            if (p.length == 3) {
                String f = p[2].trim();
                if (f.contains(".")) {            // h:mm:ss.xx
                    long h = Long.parseLong(p[0].trim());
                    long m = Long.parseLong(p[1].trim());
                    double s = Double.parseDouble(f);
                    return h * 3600000L + m * 60000L + Math.round(s * 1000.0);
                }
                long m = Long.parseLong(p[0].trim()); // mm:ss:xx (xx = fraction digits)
                long s = Long.parseLong(p[1].trim());
                long frac = Long.parseLong(f);
                long ms = f.length() == 1 ? frac * 100 : (f.length() == 2 ? frac * 10 : frac);
                return m * 60000L + s * 1000L + ms;
            }
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    private static Lyrics.Line parseJsonLine(String row) {
        try {
            JSONObject o = new JSONObject(row);
            long t = o.optLong("t", -1);
            JSONArray c = o.optJSONArray("c");
            if (t < 0 || c == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < c.length(); i++) {
                JSONObject part = c.optJSONObject(i);
                if (part != null) sb.append(part.optString("tx", ""));
            }
            String text = sb.toString().trim();
            return text.isEmpty() ? null : new Lyrics.Line(t, text);
        } catch (JSONException e) {
            return null;
        }
    }
}
