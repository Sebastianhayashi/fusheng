package tw.colin.floatlyrics.core;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Title/artist clean-up, normalisation and fuzzy similarity used for lyric matching. */
public final class TextNorm {

    private static final Pattern BRACKETS =
            Pattern.compile("[\\(（\\[【［〔〖][^\\)）\\]】］〕〗]*[\\)）\\]】］〕〗]");
    private static final Pattern FEAT =
            Pattern.compile("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$");
    private static final Pattern DASH_SUFFIX = Pattern.compile(
            "(?i)\\s+[-–—]\\s+[^-–—]*(remaster|remastered|live|version|ver\\.|mix|edit|mono|stereo|demo|"
                    + "acoustic|instrumental|single|radio|bonus|explicit|clean|anniversary)[^-–—]*$");
    private static final Pattern ARTIST_TITLE = Pattern.compile("^(.+?)\\s+[-–—|｜]\\s+(.+)$");
    private static final Pattern QUOTED = Pattern.compile("[「『“\"]([^」』”\"]{1,80})[」』”\"]");
    private static final Pattern MV_WORDS = Pattern.compile(
            "(?i)(official\\s*(music\\s*)?(video|audio|mv|lyric\\s*video)|music\\s*video|lyric\\s*video|"
                    + "\\bm/?v\\b|\\bmv\\b|\\bhd\\b|\\b4k\\b|官方|完整版|高音質|高音质|動態歌詞|动态歌词|中字|字幕)");
    private static final Pattern CHANNEL_SUFFIX = Pattern.compile(
            "(?i)(\\s*-\\s*topic|\\s*vevo|\\s+official(\\s+(youtube\\s+)?channel)?|\\s*官方頻道|\\s*官方频道|"
                    + "\\s*channel)\\s*$");
    private static final Pattern ARTIST_SPLIT = Pattern.compile(
            "(?i)\\s*(?:[,，、&＆/／;；]|\\s(?:feat\\.?|ft\\.?|x|×|with|and|vs\\.?)\\s)\\s*");
    // What a player writes after the artist about how the song came up — not part of the name:
    // Spotify's "RADWIMPS • Smart Shuffle", in its Japanese version "RADWIMPS・スマートシャッフル".
    private static final Pattern PLAY_CONTEXT = Pattern.compile(
            "(?i)\\s*(?:\u2022.*|[\u30FB\u00B7\uFF65]\\s*(?:smart\\s*shuffle|スマートシャッフル|智慧型?隨機播放|"
                    + "智能[随隨][机機]播放|스마트\\s*셔플).*)$");
    private static final Pattern INSTRUMENTAL_HINT = Pattern.compile(
            "(?i)(instrumental|off\\s*vocal|karaoke|伴奏|純音樂|纯音乐|inst\\.)");

    private TextNorm() {}

    public static String cleanTitle(String t) {
        if (t == null) return "";
        String s = BRACKETS.matcher(t).replaceAll(" ");
        s = FEAT.matcher(s).replaceAll("");
        s = DASH_SUFFIX.matcher(s).replaceAll("");
        s = s.replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? t.trim() : s;
    }

    public static String cleanArtist(String a) {
        if (a == null) return "";
        String s = CHANNEL_SUFFIX.matcher(a.trim()).replaceAll("").trim();
        return s.isEmpty() ? a.trim() : s;
    }

    /** "Artist - Title" → {artist, title}; null when the title does not look like that. */
    public static String[] splitArtistTitle(String title) {
        if (title == null) return null;
        if (DASH_SUFFIX.matcher(title).find()) return null;
        Matcher m = ARTIST_TITLE.matcher(title.trim());
        if (!m.matches()) return null;
        String a = m.group(1).trim(), t = m.group(2).trim();
        if (a.isEmpty() || t.isEmpty() || a.length() > 60) return null;
        String q = extractQuoted(t);
        if (q != null) t = q;
        t = MV_WORDS.matcher(cleanTitle(t)).replaceAll(" ").replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? null : new String[]{a, t};
    }

    /** Text inside 「」/『』/"" — typical for Japanese MV titles such as 歌手「曲名」MV. */
    public static String extractQuoted(String title) {
        if (title == null) return null;
        Matcher m = QUOTED.matcher(title);
        if (m.find()) {
            String q = m.group(1).trim();
            return q.isEmpty() ? null : q;
        }
        return null;
    }

    public static boolean looksInstrumental(String title) {
        return title != null && INSTRUMENTAL_HINT.matcher(title).find();
    }

    /** The artist without what the player added after it (Spotify: "・スマートシャッフル", " • Smart Shuffle"). */
    public static String stripPlayContext(String a) {
        if (a == null) return "";
        String s = PLAY_CONTEXT.matcher(a.trim()).replaceAll("").trim();
        return s.isEmpty() ? a.trim() : s;
    }

    public static List<String> splitArtists(String a) {
        List<String> out = new ArrayList<String>();
        if (a == null) return out;
        for (String p : ARTIST_SPLIT.split(a)) {
            String s = p.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** NFKC, lower-case, optional S→T character folding, letters/digits only. */
    public static String norm(String s, ChineseConverter conv) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        if (conv != null) n = conv.convertChars(n);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); ) {
            int cp = n.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) sb.appendCodePoint(cp);
        }
        return sb.toString();
    }

    /** Similarity of two already-normalised strings, 0..1. */
    public static double sim(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 1;
        if (a.contains(b) || b.contains(a)) {
            double r = (double) Math.min(a.length(), b.length()) / Math.max(a.length(), b.length());
            return 0.75 + 0.2 * r;
        }
        return dice(a, b);
    }

    public static double artistSim(String candidate, String query, ChineseConverter conv) {
        double best = nameSim(candidate, query, conv);
        for (String c : splitArtists(candidate)) {
            for (String q : splitArtists(query)) {
                double s = nameSim(c, q, conv);
                if (s > best) best = s;
            }
        }
        return best;
    }

    private static final Pattern LEADING_THE = Pattern.compile("(?i)^the\\s+");

    /**
     * Like {@link #sim} for two names, but one name only "contains" the other word by word ("IU" in
     * "IU (아이유)", not "the Po" in "The Polar Lights"), and a leading "The" is not part of the name.
     */
    static double nameSim(String a, String b, ChineseConverter conv) {
        String a1 = LEADING_THE.matcher(a == null ? "" : a.trim()).replaceFirst("");
        String b1 = LEADING_THE.matcher(b == null ? "" : b.trim()).replaceFirst("");
        String na = norm(a1, conv), nb = norm(b1, conv);
        if (na.isEmpty() || nb.isEmpty()) return 0;
        if (na.equals(nb)) return 1;
        List<String> ta = words(a1, conv), tb = words(b1, conv);
        if (containsRun(ta, tb) || containsRun(tb, ta)) {
            double r = (double) Math.min(na.length(), nb.length()) / Math.max(na.length(), nb.length());
            return 0.75 + 0.2 * r;
        }
        if (na.contains(nb) || nb.contains(na)) return Math.min(dice(na, nb), 0.45);   // "ado" in "adora": a hint only
        return dice(na, nb);
    }

    /** Normalised words: split at spaces / punctuation and where the script changes (Latin ↔ CJK). */
    static List<String> words(String s, ChineseConverter conv) {
        List<String> out = new ArrayList<String>();
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        if (conv != null) n = conv.convertChars(n);
        StringBuilder w = new StringBuilder();
        int kind = 0;                                       // 1 Latin/digits, 2 CJK/kana/hangul
        for (int i = 0; i < n.length(); ) {
            int cp = n.codePointAt(i);
            i += Character.charCount(cp);
            int k = !Character.isLetterOrDigit(cp) ? 0 : (isHan(cp) || isKana(cp) || isHangul(cp) ? 2 : 1);
            if (k != kind && w.length() > 0) {
                out.add(w.toString());
                w.setLength(0);
            }
            kind = k;
            if (k != 0) w.appendCodePoint(cp);
        }
        if (w.length() > 0) out.add(w.toString());
        return out;
    }

    private static boolean containsRun(List<String> big, List<String> small) {
        if (small.isEmpty() || small.size() > big.size()) return false;
        for (int i = 0; i + small.size() <= big.size(); i++) {
            boolean all = true;
            for (int k = 0; k < small.size() && all; k++) all = big.get(i + k).equals(small.get(k));
            if (all) return true;
        }
        return false;
    }

    private static double dice(String a, String b) {
        int[] ca = cps(a), cb = cps(b);
        if (ca.length < 2 || cb.length < 2) return ca.length == 1 && cb.length == 1 && ca[0] == cb[0] ? 1 : 0;
        HashMap<Long, Integer> grams = new HashMap<Long, Integer>();
        for (int i = 0; i + 1 < ca.length; i++) {
            long g = ((long) ca[i] << 32) | (ca[i + 1] & 0xffffffffL);
            Integer c = grams.get(g);
            grams.put(g, c == null ? 1 : c + 1);
        }
        int inter = 0;
        for (int i = 0; i + 1 < cb.length; i++) {
            long g = ((long) cb[i] << 32) | (cb[i + 1] & 0xffffffffL);
            Integer c = grams.get(g);
            if (c != null && c > 0) {
                inter++;
                grams.put(g, c - 1);
            }
        }
        return 2.0 * inter / ((ca.length - 1) + (cb.length - 1));
    }

    private static int[] cps(String s) {
        int[] out = new int[s.codePointCount(0, s.length())];
        int k = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            out[k++] = cp;
            i += Character.charCount(cp);
        }
        return out;
    }

    public static boolean isKana(int cp) {
        if (cp == 0x30FB || cp == 0x30FC) return false;   // ・ and ー also appear in Chinese text
        return (cp >= 0x3040 && cp <= 0x30FF) || (cp >= 0x31F0 && cp <= 0x31FF) || (cp >= 0xFF66 && cp <= 0xFF9F);
    }

    public static int kanaCount(String s) {
        if (s == null) return 0;
        int n = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (isKana(cp)) n++;
        }
        return n;
    }

    public static boolean isHan(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)
                || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x20000 && cp <= 0x2FA1F);
    }

    public static boolean isHangul(int cp) {
        return (cp >= 0xAC00 && cp <= 0xD7AF) || (cp >= 0x1100 && cp <= 0x11FF) || (cp >= 0x3130 && cp <= 0x318F);
    }

    public static boolean isLatinLetter(int cp) {
        return cp < 0x250 && Character.isLetter(cp);
    }

    /** {han, kana, hangul, latin} letter counts. */
    public static int[] scriptCounts(String s) {
        int[] c = new int[4];
        if (s == null) return c;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (isHan(cp)) c[0]++;
            else if (isKana(cp)) c[1]++;
            else if (isHangul(cp)) c[2]++;
            else if (isLatinLetter(cp)) c[3]++;
        }
        return c;
    }

    /** True if the string has CJK ideographs, kana or hangul (i.e. it is not romanised). */
    // Credit lines ("作詞：…", "词：…", "編曲 : …", "Lyrics by …", "Composer: …"): a short label made
    // of credit words, then a colon. Each part of a CJK label must end with one of these words
    // (optionally followed by 師 / 人 / 者…), so a sung line such as 「歌って：…」 is not taken for one.
    private static final Pattern CREDIT_WORD_CJK = Pattern.compile(
            "(?:作?[词詞]|作?曲|[词詞]曲|[编編]曲|[编編]配|配器|配唱|[编編]写|[编編]寫|演唱|原唱|翻唱|合唱|歌|歌手|唄|"
                    + "[制製]作|[监監][制製]|出品|[发發]行|策[划劃]|企[划劃]|[统統][筹籌]|混音|混[缩縮]|母[带帶]|[录錄]音|"
                    + "和[声聲]|人[声聲]|伴奏|演奏|吉他|[贝貝]斯|[键鍵][盘盤]|弦[乐樂]|鼓|[乐樂][队隊]|[后後]期|工程|版[权權]|"
                    + "ボーカル|イラスト|動画|映像|ミックス|マスタリング|ギター|ベース|ドラム|ピアノ|キーボード|ストリングス|"
                    + "プロデューサー|プロデュース|コーラス|作家)[师師人者家员員手]?");
    private static final Pattern CREDIT_WORD_EN = Pattern.compile(
            "(?i)\\b(?:lyrics?|lyricist|words|music|composers?|composed|composition|arrangers?|arranged|arrangement|"
                    + "producers?|produced|production|vocals?|singers?|mix(?:ed|ing)?|master(?:ed|ing)?|guitars?|bass|"
                    + "drums?|piano|keyboards?|strings|recording|recorded|engineer(?:ed|ing)?|programming|illustration|"
                    + "movie|video|publisher|op|sp|written|performed)\\b");
    private static final Pattern CREDIT_BY = Pattern.compile(
            "(?i)^(?:lyrics?|music|words|composed|arranged|produced|written|mixed|mastered|performed)"
                    + "(?:\\s*(?:&|and|/)\\s*[a-z]+)?\\s+by\\s+\\S.*");

    /** A credit line such as "作詞：煮ル果実", "曲 : …" or "Lyrics by …" — nothing to translate. */
    public static boolean isCreditLine(String text) {
        if (text == null) return false;
        String s = text.trim();
        if (s.isEmpty()) return false;
        if (CREDIT_BY.matcher(s).matches()) return true;
        int colon = -1;
        for (int i = 0; i < s.length() && colon < 0; i++) if (s.charAt(i) == ':' || s.charAt(i) == '：') colon = i;
        if (colon <= 0) return false;
        String label = s.substring(0, colon).trim();
        int n = label.codePointCount(0, label.length());
        if (n == 0 || n > 24) return false;
        if (!hasCjkOrKana(label)) return label.split("\\s+").length <= 4 && CREDIT_WORD_EN.matcher(label).find();
        if (n > 12) return false;
        for (String part : label.split("[\\s/&・、,，]+")) {
            if (part.isEmpty()) continue;
            Matcher m = CREDIT_WORD_CJK.matcher(part);
            boolean ends = false;
            while (m.find()) if (m.end() == part.length()) ends = true;
            if (!ends) return false;
        }
        return true;
    }

    public static boolean hasCjkOrKana(String s) {
        int[] c = scriptCounts(s);
        return c[0] + c[1] + c[2] > 0;
    }

    /** Only Latin letters (romaji / English) — the typical Spotify display of a Japanese song. */
    public static boolean isMostlyLatin(String s) {
        int[] c = scriptCounts(s);
        return c[3] > 0 && c[0] + c[1] + c[2] == 0;
    }

    /** A single line that is already Chinese (Han only, no kana / hangul / Latin words). */
    public static boolean isChineseLine(String s) {
        int[] c = scriptCounts(s);
        return c[0] > 0 && c[1] == 0 && c[2] == 0 && c[3] == 0;
    }

    /** Lyrics that a Chinese reader would want translated: Japanese, Korean or Latin-script (English…). */
    public static boolean isForeignLyrics(List<Lyrics.Line> lines) {
        int han = 0, kana = 0, hangul = 0, latin = 0;
        for (Lyrics.Line l : lines) {
            int[] c = scriptCounts(l.text);
            han += c[0];
            kana += c[1];
            hangul += c[2];
            latin += c[3];
        }
        if (kana >= 6 || hangul >= 6) return true;
        return latin >= 20 && latin > 2 * (han + kana + hangul);
    }

    /** Lower-case Hepburn without macrons (ō → ou …), single spaces. */
    public static String cleanRomaji(String s) {
        if (s == null) return null;
        String r = s.replace("ā", "aa").replace("ī", "ii").replace("ū", "uu").replace("ē", "ee").replace("ō", "ou")
                .replace("Ā", "Aa").replace("Ī", "Ii").replace("Ū", "Uu").replace("Ē", "Ee").replace("Ō", "Ou")
                .replace("â", "aa").replace("î", "ii").replace("û", "uu").replace("ê", "ee").replace("ô", "ou");
        r = r.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        return r;
    }

    /** Has Japanese script (kana or kanji) — i.e. worth romanising. */
    public static boolean hasJapaneseScript(String s) {
        int[] c = scriptCounts(s);
        return c[0] + c[1] > 0;
    }

    /** "mm:ss.xx" for an LRC time tag. */
    public static String lrcTime(long ms) {
        if (ms < 0) ms = 0;
        long m = ms / 60000, s = (ms / 1000) % 60, cs = (ms % 1000) / 10;
        return String.format(Locale.ROOT, "%02d:%02d.%02d", m, s, cs);
    }

    public static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes(Charset.forName("UTF-8")));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    public static String formatDuration(long ms) {
        if (ms <= 0) return "--:--";
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
