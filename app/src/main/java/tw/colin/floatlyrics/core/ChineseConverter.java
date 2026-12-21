package tw.colin.floatlyrics.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Simplified → Traditional (Taiwan) converter using a dictionary derived from OpenCC
 * (STCharacters + STPhrases + TWVariants, Apache-2.0). Phrases are matched with forward
 * maximum matching so ambiguous characters (发/后/干/面…) resolve correctly.
 */
public final class ChineseConverter {

    public interface Opener {
        InputStream open() throws IOException;
    }

    private final Opener opener;
    private final HashMap<Integer, String> chars = new HashMap<Integer, String>(8192);
    private final HashMap<String, String> phrases = new HashMap<String, String>(16384);
    private final HashSet<Integer> phraseStarts = new HashSet<Integer>(4096);
    private int maxPhraseLen = 1;
    private volatile boolean loaded;

    public ChineseConverter(Opener opener) {
        this.opener = opener;
    }

    public synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;                            // never retry a broken asset in a loop
        if (opener == null) return;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(opener.open(), Charset.forName("UTF-8")));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab == line.length() - 1) continue;
                String k = line.substring(0, tab);
                String v = line.substring(tab + 1);
                if (k.codePointCount(0, k.length()) == 1) {
                    chars.put(k.codePointAt(0), v);
                } else {
                    phrases.put(k, v);
                    phraseStarts.add(k.codePointAt(0));
                    if (k.length() > maxPhraseLen) maxPhraseLen = k.length();
                }
            }
        } catch (IOException ignored) {
        } finally {
            if (r != null) try {
                r.close();
            } catch (IOException ignored) {
            }
        }
    }

    public boolean isReady() {
        return loaded && !chars.isEmpty();
    }

    /** Full conversion with phrase matching. */
    public String convert(String s) {
        if (s == null || s.isEmpty()) return s;
        ensureLoaded();
        if (chars.isEmpty()) return s;
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            int cp = s.codePointAt(i);
            if (phraseStarts.contains(cp)) {
                int maxLen = Math.min(maxPhraseLen, n - i);
                boolean hit = false;
                for (int len = maxLen; len >= 2; len--) {
                    String v = phrases.get(s.substring(i, i + len));
                    if (v != null) {
                        sb.append(v);
                        i += len;
                        hit = true;
                        break;
                    }
                }
                if (hit) continue;
            }
            String v = chars.get(cp);
            if (v != null) sb.append(v);
            else sb.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    /** Character-only conversion; used to normalise titles before comparing them. */
    public String convertChars(String s) {
        if (s == null || s.isEmpty()) return s;
        ensureLoaded();
        if (chars.isEmpty()) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String v = chars.get(cp);
            if (v != null) sb.append(v);
            else sb.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return sb.toString();
    }
}
