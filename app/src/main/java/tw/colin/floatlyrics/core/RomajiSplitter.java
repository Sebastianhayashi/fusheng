package tw.colin.floatlyrics.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits the romanisation of a Japanese line at given points of its text — for when one romaji line
 * of a source covers two or more of our lines. The text is aligned to the romaji letter by letter:
 * kana must match their romanisation (Hepburn and the usual variants: si/shi, tu/tsu, wa for は,
 * っ as a doubled consonant, ー or う as a long vowel…), a kanji may take any 1–12 letters, Latin
 * letters and digits stand for themselves, punctuation for nothing. The less usual readings cost a
 * little (う or っ not written at all, ー as nothing, nn for ん, a digit read out as a word…) and
 * the reading that costs least is the one believed. A split is only made where that leaves no
 * doubt: exactly one place (in spaced romaji: one gap between syllables) gives the cheapest reading.
 */
public final class RomajiSplitter {

    private static final int INF = Integer.MAX_VALUE / 4;
    private static final int KANJI_MIN = 1, KANJI_MAX = 12;
    private static final Map<Character, String[]> KANA = new HashMap<Character, String[]>();
    private static final Map<Character, int[]> KANA_COST = new HashMap<Character, int[]>();
    private static final String[] SOKUON = {"", "t", "k", "s", "p", "c", "d", "g", "b", "h", "f", "j", "z", "m",
            "n", "r", "w", "y", "v", "tsu", "xtsu", "ltu"};
    private static final int[] SOKUON_COST = new int[SOKUON.length];
    private static final String[] CHOON = {"", "a", "i", "u", "e", "o"};
    private static final int[] CHOON_COST = {1, 0, 0, 0, 0, 0};

    static {
        kana('あ', "a"); kana('い', "i"); kana('う', "u", ""); kana('え', "e"); kana('お', "o");
        kana('か', "ka"); kana('き', "ki"); kana('く', "ku"); kana('け', "ke"); kana('こ', "ko");
        kana('が', "ga"); kana('ぎ', "gi"); kana('ぐ', "gu"); kana('げ', "ge"); kana('ご', "go");
        kana('さ', "sa"); kana('し', "shi", "si"); kana('す', "su"); kana('せ', "se"); kana('そ', "so");
        kana('ざ', "za"); kana('じ', "ji", "zi"); kana('ず', "zu"); kana('ぜ', "ze"); kana('ぞ', "zo");
        kana('た', "ta"); kana('ち', "chi", "ti"); kana('つ', "tsu", "tu"); kana('て', "te"); kana('と', "to");
        kana('だ', "da"); kana('ぢ', "ji", "di", "zi"); kana('づ', "zu", "du"); kana('で', "de"); kana('ど', "do");
        kana('な', "na"); kana('に', "ni"); kana('ぬ', "nu"); kana('ね', "ne"); kana('の', "no");
        kana('は', "ha", "wa"); kana('ひ', "hi"); kana('ふ', "fu", "hu"); kana('へ', "he", "e"); kana('ほ', "ho");
        kana('ば', "ba"); kana('び', "bi"); kana('ぶ', "bu"); kana('べ', "be"); kana('ぼ', "bo");
        kana('ぱ', "pa"); kana('ぴ', "pi"); kana('ぷ', "pu"); kana('ぺ', "pe"); kana('ぽ', "po");
        kana('ま', "ma"); kana('み', "mi"); kana('む', "mu"); kana('め', "me"); kana('も', "mo");
        kana('や', "ya"); kana('ゆ', "yu"); kana('よ', "yo");
        kana('ら', "ra", "la"); kana('り', "ri", "li"); kana('る', "ru", "lu"); kana('れ', "re", "le"); kana('ろ', "ro", "lo");
        kana('わ', "wa"); kana('ゐ', "i", "wi"); kana('ゑ', "e", "we"); kana('を', "wo", "o");
        kana('ん', "n", "m", "nn");
        kana('ゔ', "vu", "bu");
        kana('ぁ', "a"); kana('ぃ', "i"); kana('ぅ', "u"); kana('ぇ', "e"); kana('ぉ', "o"); kana('ゎ', "wa");
        kana('ゕ', "ka"); kana('ゖ', "ke", "ka", "ga", "ko");
        kana('ヷ', "va", "wa"); kana('ヸ', "vi", "i"); kana('ヹ', "ve", "e"); kana('ヺ', "vo", "o");
        KANA_COST.put('う', new int[]{0, 2});        // う not written (sō, so): possible, but only if nothing else fits
        KANA_COST.put('ん', new int[]{0, 0, 1});     // nn
        for (int i = 0; i < SOKUON.length; i++) {
            SOKUON_COST[i] = SOKUON[i].isEmpty() ? 2 : (SOKUON[i].length() > 1 ? 1 : 0);   // っ as nothing / as tsu
        }
    }

    private static void kana(char c, String... alts) {
        KANA.put(c, alts);
    }

    private RomajiSplitter() {}

    /** One piece of the text and what it may be spelled as. */
    private static final class Unit {
        int start, end;                 // range in the text
        String[] alts = new String[0];  // fixed spellings ("" = nothing)
        int[] cost = new int[0];        // … and what each one costs (0 = the usual one)
        int wildMin = -1, wildMax = -1; // or any number of letters (kanji); -1 = no
        int wildCost;
        boolean kana;                   // a kana that small ゃ / ぁ… may combine with
    }

    /** The romaji reduced to letters (a–z, 0–9; accents and macrons dropped) and where each one is. */
    private static final class Letters {
        char[] ch;
        int[] at;
        int n;
        boolean spaced;
        String src;
    }

    // ------------------------------------------------------------------ public API

    /**
     * The romaji split into cuts.length + 1 pieces, one per part of the text (cuts are positions in
     * text where a new part begins, ascending). null when it can't be done with certainty.
     */
    public static String[] split(String text, String roma, int[] cuts) {
        if (text == null || roma == null || cuts == null) return null;
        List<Unit> units = units(text);
        Letters lt = letters(roma);
        int u = units.size(), l = lt.n;
        if (u == 0 || l == 0) return null;
        int[][] fwd = forward(units, lt, null, null);
        int best = fwd[u][l];
        if (best >= INF) return null;
        if (cuts.length == 0) return new String[]{roma.trim()};
        int[][] bwd = backward(units, lt);
        int[] cu = new int[cuts.length], cp = new int[cuts.length];
        for (int c = 0; c < cuts.length; c++) {
            int at = 0;
            while (at < u && units.get(at).start < cuts[c]) at++;
            if (at == 0 || at == u) return null;       // a part without any letters to give it
            cu[c] = at;
            int pick = -1, found = 0;
            for (int p = 1; p < l; p++) {
                if (lt.spaced && !gapHasSpace(lt, p)) continue;
                if (fwd[at][p] >= INF || bwd[at][p] >= INF || fwd[at][p] + bwd[at][p] != best) continue;
                found++;
                pick = p;
            }
            if (found != 1) return null;                // not where the best reading goes, or more than one way
            if (c > 0 && (cu[c] <= cu[c - 1] || pick <= cp[c - 1])) return null;
            cp[c] = pick;
        }
        // all the cuts together must still allow the best reading
        if (forward(units, lt, cu, cp)[u][l] != best) return null;

        String[] out = new String[cuts.length + 1];
        int prev = 0;
        for (int c = 0; c < cuts.length; c++) {
            int s = splitIndex(lt, cp[c]);
            out[c] = roma.substring(prev, s).trim();
            prev = s;
        }
        out[cuts.length] = roma.substring(prev).trim();
        for (String piece : out) if (piece.isEmpty()) return null;
        return out;
    }

    /** True when the romaji can be read as exactly this text (nothing more, nothing less). */
    public static boolean fits(String text, String roma) {
        if (text == null || roma == null) return false;
        List<Unit> units = units(text);
        Letters lt = letters(roma);
        if (units.isEmpty() || lt.n == 0) return false;
        return forward(units, lt, null, null)[units.size()][lt.n] < INF;
    }

    // ------------------------------------------------------------------ alignment

    /** f[k][p] = the cheapest reading of units 0..k-1 as letters 0..p-1 (INF = none). */
    private static int[][] forward(List<Unit> units, Letters lt, int[] onlyAtUnit, int[] onlyAtLetter) {
        int u = units.size(), l = lt.n;
        int[][] f = new int[u + 1][l + 1];
        for (int[] row : f) Arrays.fill(row, INF);
        f[0][0] = 0;
        int c = 0;
        for (int k = 0; k < u; k++) {
            if (onlyAtUnit != null && c < onlyAtUnit.length && onlyAtUnit[c] == k) {
                for (int p = 0; p <= l; p++) if (p != onlyAtLetter[c]) f[k][p] = INF;
                c++;
            }
            Unit un = units.get(k);
            int[] from = f[k], to = f[k + 1];
            for (int p = 0; p <= l; p++) {
                int base = from[p];
                if (base >= INF) continue;
                for (int a = 0; a < un.alts.length; a++) {
                    String s = un.alts[a];
                    int v = base + un.cost[a];
                    if (matches(lt, p, s) && v < to[p + s.length()]) to[p + s.length()] = v;
                }
                if (un.wildMin >= 0) {
                    int v = base + un.wildCost;
                    for (int q = p + un.wildMin; q <= Math.min(l, p + un.wildMax); q++) if (v < to[q]) to[q] = v;
                }
            }
        }
        return f;
    }

    /** b[k][p] = the cheapest reading of units k.. as letters p.. (INF = none). */
    private static int[][] backward(List<Unit> units, Letters lt) {
        int u = units.size(), l = lt.n;
        int[][] b = new int[u + 1][l + 1];
        for (int[] row : b) Arrays.fill(row, INF);
        b[u][l] = 0;
        for (int k = u - 1; k >= 0; k--) {
            Unit un = units.get(k);
            int[] next = b[k + 1], cur = b[k];
            for (int p = 0; p <= l; p++) {
                int v = INF;
                for (int a = 0; a < un.alts.length; a++) {
                    String s = un.alts[a];
                    if (matches(lt, p, s) && next[p + s.length()] < INF) v = Math.min(v, next[p + s.length()] + un.cost[a]);
                }
                if (un.wildMin >= 0) {
                    for (int q = p + un.wildMin; q <= Math.min(l, p + un.wildMax); q++) {
                        if (next[q] < INF) v = Math.min(v, next[q] + un.wildCost);
                    }
                }
                cur[p] = v;
            }
        }
        return b;
    }

    private static boolean matches(Letters lt, int p, String a) {
        if (p + a.length() > lt.n) return false;
        for (int i = 0; i < a.length(); i++) if (lt.ch[p + i] != a.charAt(i)) return false;
        return true;
    }

    /** Is there a space between letter p-1 and letter p of the romaji? */
    private static boolean gapHasSpace(Letters lt, int p) {
        for (int i = lt.at[p - 1] + 1; i < lt.at[p]; i++) if (Character.isWhitespace(lt.src.charAt(i))) return true;
        return false;
    }

    /** Where to cut the romaji string so that letter p starts the second piece. */
    private static int splitIndex(Letters lt, int p) {
        int a = lt.at[p - 1] + 1, b = lt.at[p];
        for (int i = a; i < b; i++) if (Character.isWhitespace(lt.src.charAt(i))) return i;
        // no space: opening brackets / quotes go with the next piece, anything else with the previous
        int s = b;
        while (s > a && "「『（(［[｛{〈《“‘\"'".indexOf(lt.src.charAt(s - 1)) >= 0) s--;
        return s;
    }

    // ------------------------------------------------------------------ text → units, romaji → letters

    private static Letters letters(String roma) {
        Letters lt = new Letters();
        lt.src = roma;
        lt.ch = new char[roma.length() * 2 + 4];
        lt.at = new int[lt.ch.length];
        boolean sawSpace = false;
        for (int i = 0; i < roma.length(); ) {
            int cp = roma.codePointAt(i), w = Character.charCount(cp);
            if (Character.isWhitespace(cp)) {
                if (lt.n > 0) sawSpace = true;
            } else {
                String d = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKD);
                for (int k = 0; k < d.length(); k++) {
                    char c = Character.toLowerCase(d.charAt(k));
                    if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                        if (sawSpace) lt.spaced = true;
                        if (lt.n == lt.ch.length) {
                            lt.ch = Arrays.copyOf(lt.ch, lt.n * 2);
                            lt.at = Arrays.copyOf(lt.at, lt.n * 2);
                        }
                        lt.ch[lt.n] = c;
                        lt.at[lt.n] = i;
                        lt.n++;
                    }
                }
            }
            i += w;
        }
        return lt;
    }

    private static List<Unit> units(String text) {
        List<Unit> out = new ArrayList<Unit>();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i), w = Character.charCount(cp);
            String n = Normalizer.normalize(new String(Character.toChars(cp)), Normalizer.Form.NFKC);
            for (int k = 0; k < n.length(); ) {
                int c = n.codePointAt(k);
                k += Character.charCount(c);
                add(out, c, i, i + w);
            }
            i += w;
        }
        return out;
    }

    private static void add(List<Unit> out, int c, int start, int end) {
        Unit prev = out.isEmpty() ? null : out.get(out.size() - 1);
        if (c >= 0x30A1 && c <= 0x30F6) c -= 0x60;              // katakana → hiragana (ヷヸヹヺ are in KANA)
        if (c == 'ゃ' || c == 'ゅ' || c == 'ょ') {
            String v = c == 'ゃ' ? "a" : (c == 'ゅ' ? "u" : "o");
            if (prev != null && prev.kana) {
                Map<String, Integer> alts = new LinkedHashMap<String, Integer>();
                for (int k = 0; k < prev.alts.length; k++) {
                    String a = prev.alts[k];
                    int ca = prev.cost[k];
                    if (a.length() >= 2 && "aiueo".indexOf(a.charAt(a.length() - 1)) >= 0) {
                        String stem = a.substring(0, a.length() - 1);
                        boolean palatal = stem.endsWith("sh") || stem.endsWith("ch") || stem.endsWith("j");
                        if (palatal) put(alts, stem + v, ca);               // sha, cho, ju
                        put(alts, stem + "y" + v, palatal ? ca + 1 : ca);   // kya, ryo, dyu (shya: unusual)
                    }
                    put(alts, a + "y" + v, ca + 1);                         // kiya: spelt out
                }
                set(prev, alts);
                prev.end = end;
                prev.kana = false;
                return;
            }
            Unit u = fixed(start, end, "y" + v, v);
            u.cost = new int[]{0, 1};
            out.add(u);
            return;
        }
        if (c == 'ぁ' || c == 'ぃ' || c == 'ぅ' || c == 'ぇ' || c == 'ぉ' || c == 'ゎ') {
            String v = KANA.get((char) c)[0];
            if (prev != null && prev.kana) {
                Map<String, Integer> alts = new LinkedHashMap<String, Integer>();
                for (int k = 0; k < prev.alts.length; k++) {
                    String a = prev.alts[k];
                    int ca = prev.cost[k];
                    String stem = a.isEmpty() || "aiueo".indexOf(a.charAt(a.length() - 1)) < 0 ? a : a.substring(0, a.length() - 1);
                    if (stem.isEmpty()) {
                        put(alts, "w" + v, ca);                             // ウィ wi, ウォ wo
                        put(alts, v, ca + 1);
                    } else {
                        put(alts, stem + v, ca);                            // ファ fa, ティ ti
                        put(alts, stem + "w" + v, ca + 1);
                    }
                    put(alts, a + v, ca + 1);                               // fua, tei: spelt out
                }
                set(prev, alts);
                prev.end = end;
                prev.kana = false;
                return;
            }
            out.add(fixed(start, end, v));
            return;
        }
        if (c == 'っ') {
            Unit u = fixed(start, end, SOKUON);
            u.cost = SOKUON_COST;
            out.add(u);
            return;
        }
        if (c == 'ー') {
            Unit u = fixed(start, end, CHOON);
            u.cost = CHOON_COST;
            out.add(u);
            return;
        }
        if (c == 'ゝ' || c == 'ゞ' || c == 0x30FD || c == 0x30FE) {
            out.add(wild(start, end, 1, 3, 0));
            return;
        }
        String[] k = c <= 0xFFFF ? KANA.get((char) c) : null;
        if (k != null) {
            Unit u = fixed(start, end, k);
            int[] kc = KANA_COST.get((char) c);
            if (kc != null) u.cost = kc;
            u.kana = true;
            out.add(u);
            return;
        }
        if (isIdeograph(c)) {
            out.add(wild(start, end, KANJI_MIN, KANJI_MAX, 0));
            return;
        }
        if (c < 0x80 && Character.isLetter(c)) {
            out.add(fixed(start, end, String.valueOf((char) Character.toLowerCase(c))));
            return;
        }
        if (c < 0x80 && Character.isDigit(c)) {
            Unit u = wild(start, end, 1, 8, 1);                  // a digit as itself, or read out as a word
            u.alts = new String[]{String.valueOf((char) c)};
            u.cost = new int[]{0};
            out.add(u);
            return;
        }
        if (Character.isLetter(c)) {
            String d = Normalizer.normalize(new String(Character.toChars(c)), Normalizer.Form.NFKD);
            char b = d.isEmpty() ? 0 : Character.toLowerCase(d.charAt(0));
            if (b >= 'a' && b <= 'z') {                          // accented Latin
                out.add(fixed(start, end, String.valueOf(b)));
            } else if (c >= 0xAC00 && c <= 0xD7A3) {             // a Hangul syllable
                out.add(wild(start, end, 1, 7, 0));
            } else {
                out.add(wild(start, end, 0, 6, 1));
            }
        }
        // anything else (punctuation, spaces, symbols) is not in the romaji
    }

    private static void put(Map<String, Integer> alts, String s, int cost) {
        Integer old = alts.get(s);
        if (old == null || cost < old) alts.put(s, cost);
    }

    private static void set(Unit u, Map<String, Integer> alts) {
        u.alts = new String[alts.size()];
        u.cost = new int[alts.size()];
        int k = 0;
        for (Map.Entry<String, Integer> e : alts.entrySet()) {
            u.alts[k] = e.getKey();
            u.cost[k++] = e.getValue();
        }
    }

    private static boolean isIdeograph(int c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF) || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0x20000 && c <= 0x3134F) || c == '々' || c == '〆' || c == '〇';
    }

    private static Unit fixed(int start, int end, String... alts) {
        Unit u = new Unit();
        u.start = start;
        u.end = end;
        u.alts = alts;
        u.cost = new int[alts.length];
        return u;
    }

    private static Unit wild(int start, int end, int min, int max, int cost) {
        Unit u = new Unit();
        u.start = start;
        u.end = end;
        u.wildMin = min;
        u.wildMax = max;
        u.wildCost = cost;
        return u;
    }
}
