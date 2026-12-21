package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Google Translate's public web endpoint (the one browser extensions use; no key, unofficial,
 * may be rate-limited). Lines are sent in small newline-joined chunks; if Google merges or splits
 * lines in a chunk, that chunk is redone line by line so the alignment stays exact.
 */
public final class GoogleTranslator implements Translator {

    private static final String[][] HEADERS = {
            {"User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Mobile Safari/537.36"}
    };
    private static final int CHUNK_CHARS = 450;
    private static final int CHUNK_LINES = 25;

    private final String target;

    public GoogleTranslator(String target) {
        this.target = target == null || target.isEmpty() ? "zh-TW" : target;
    }

    @Override
    public String id() {
        return "google";
    }

    @Override
    public List<String> translate(List<String> lines) throws IOException {
        return run(lines, false);
    }

    @Override
    public List<String> romanize(List<String> lines) throws IOException {
        List<String> out = run(lines, true);
        for (int i = 0; i < out.size(); i++) out.set(i, TextNorm.cleanRomaji(out.get(i)));
        return out;
    }

    private List<String> run(List<String> lines, boolean roma) throws IOException {
        List<String> out = new ArrayList<String>(Collections.nCopies(lines.size(), (String) null));
        int i = 0, singles = 0;
        while (i < lines.size()) {
            int j = i, chars = 0;
            while (j < lines.size() && (j == i || (chars + lines.get(j).length() < CHUNK_CHARS && j - i < CHUNK_LINES))) {
                chars += lines.get(j).length() + 1;
                j++;
            }
            List<String> chunk = lines.subList(i, j);
            List<String> tr = request(chunk, roma);
            if (tr == null || tr.size() != chunk.size()) {
                tr = new ArrayList<String>(chunk.size());
                for (String one : chunk) {
                    if (singles++ > 80) {
                        tr.add(null);
                        continue;
                    }
                    List<String> r = request(Collections.singletonList(one), roma);
                    tr.add(r == null || r.isEmpty() ? null : joinSpace(r));
                    pause();
                }
            }
            for (int k = 0; k < chunk.size(); k++) out.set(i + k, tr.get(k));
            i = j;
            if (i < lines.size()) pause();
        }
        return out;
    }

    private List<String> request(List<String> chunk, boolean roma) throws IOException {
        StringBuilder q = new StringBuilder();
        for (int k = 0; k < chunk.size(); k++) {
            if (k > 0) q.append('\n');
            q.append(chunk.get(k).replace('\n', ' '));
        }
        String url = roma
                ? "https://translate.googleapis.com/translate_a/single?client=gtx&sl=ja&tl=en&dt=rm&q=" + Http.enc(q.toString())
                : "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
                + Http.enc(target) + "&dt=t&q=" + Http.enc(q.toString());
        String body = Http.get(url, HEADERS);
        if (body == null) throw new IOException("Google 翻譯沒有回應");
        return roma ? parseRomaji(body) : parse(body);
    }

    /** dt=rm: the source transliteration sits at index 3 of the segment arrays. */
    public static List<String> parseRomaji(String body) {
        try {
            JSONArray segs = new JSONArray(body).optJSONArray(0);
            if (segs == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < segs.length(); i++) {
                JSONArray seg = segs.optJSONArray(i);
                if (seg == null || seg.length() < 4 || seg.isNull(3)) continue;
                String r = seg.optString(3, "");
                if (r.isEmpty()) continue;
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n' && !r.startsWith("\n")) sb.append(' ');
                sb.append(r);
            }
            if (sb.length() == 0) return null;
            String all = sb.toString();
            while (all.endsWith("\n")) all = all.substring(0, all.length() - 1);
            List<String> out = new ArrayList<String>();
            for (String s : all.split("\n", -1)) out.add(s.trim());
            return out;
        } catch (JSONException e) {
            return null;
        }
    }

    /** [[["譯文","原文",…],…],…,"ja",…] → one string per line of the request. */
    public static List<String> parse(String body) {
        try {
            JSONArray segs = new JSONArray(body).optJSONArray(0);
            if (segs == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < segs.length(); i++) {
                JSONArray seg = segs.optJSONArray(i);
                if (seg != null && !seg.isNull(0)) sb.append(seg.optString(0, ""));
            }
            String all = sb.toString();
            while (all.endsWith("\n")) all = all.substring(0, all.length() - 1);
            List<String> out = new ArrayList<String>();
            for (String s : all.split("\n", -1)) out.add(s.trim());
            return out;
        } catch (JSONException e) {
            return null;
        }
    }

    private static String joinSpace(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p);
        }
        return sb.toString();
    }

    private static void pause() {
        try {
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
