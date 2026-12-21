package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Kugou (酷狗) public lyric service. The search matches on "singer - title" plus the track length,
 * and returns lyric ids; the download returns the LRC as base64. Large Mandarin / Cantonese / Japanese
 * catalogue, no translation in LRC form.
 */
public final class KugouSource implements LyricSource, WordSource {

    private static final String[][] HEADERS = {
            {"User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Mobile Safari/537.36"}
    };

    @Override
    public String id() {
        return "kugou";
    }

    @Override
    public String label() {
        return "酷狗音樂";
    }

    @Override
    public RawLyrics find(TrackInfo t, SongMatcher m) throws IOException {
        List<String[]> qs = t.queries();
        RawLyrics plain = null;
        int requests = 0;
        for (int i = 0; i < qs.size() && requests < 3; i++) {
            String[] q = qs.get(i);
            List<String> arts = TextNorm.splitArtists(q[1]);
            String artist = arts.isEmpty() ? q[1] : arts.get(0);
            String keyword = artist.isEmpty() ? q[0] : artist + " - " + q[0];
            List<Candidate> ranked = m.rank(search(keyword, t.durationMs), q, t);
            requests++;
            if (ranked.isEmpty() && !artist.isEmpty() && requests < 3) {
                ranked = m.rank(search(q[0], t.durationMs), q, t);
                requests++;
            }
            for (int k = 0; k < ranked.size() && k < 2; k++) {
                RawLyrics r = fetch(ranked.get(k));
                if (r == null) continue;
                if (r.plain) {                    // only if no version of the song has timing
                    if (plain == null) plain = r;
                    continue;
                }
                return r;
            }
        }
        return plain;
    }

    @Override
    public List<Candidate> search(String query) throws IOException {
        return search(query, 0);
    }

    public List<Candidate> search(String keyword, long durationMs) throws IOException {
        String url = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=" + Http.enc(keyword)
                + "&duration=" + (durationMs > 0 ? String.valueOf(durationMs) : "") + "&hash=";
        return parseSearch(Http.get(url, HEADERS));
    }

    @Override
    public RawLyrics fetch(Candidate c) throws IOException {
        int bar = c.id.indexOf('|');
        if (bar <= 0) return null;
        String url = "https://lyrics.kugou.com/download?ver=1&client=pc&fmt=lrc&charset=utf8&id="
                + Http.enc(c.id.substring(0, bar)) + "&accesskey=" + Http.enc(c.id.substring(bar + 1));
        RawLyrics r = parseDownload(Http.get(url, HEADERS), c);
        if (r != null && !r.instrumental) {
            r.sid = c.id;
            try {
                r.wlrc = fetchWords(c);             // word timing is a bonus: never fail the lyrics for it
                if (!r.wlrc.isEmpty()) r.wsource = "kugou";
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return r;
    }

    /** KRC (逐字) lyrics: the same download API with fmt=krc, encrypted. */
    @Override
    public String fetchWords(Candidate c) throws IOException {
        int bar = c.id.indexOf('|');
        if (bar <= 0) return "";
        String url = "https://lyrics.kugou.com/download?ver=1&client=pc&fmt=krc&charset=utf8&id="
                + Http.enc(c.id.substring(0, bar)) + "&accesskey=" + Http.enc(c.id.substring(bar + 1));
        return parseWords(Http.get(url, HEADERS));
    }

    /** {"status":200,"fmt":"krc","content":"<base64>"} → QRC text ("" when none). */
    public static String parseWords(String body) {
        if (body == null) return "";
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("status", 200) != 200) return "";
            if (!"krc".equalsIgnoreCase(o.optString("fmt", "krc"))) return "";
            String krc = KrcDecrypter.decryptBase64(o.optString("content", ""));
            if (krc == null) return "";
            String qrc = WordLyrics.krcToQrc(krc);
            return WordLyrics.parseQrc(qrc).size() < 2 ? "" : qrc;
        } catch (JSONException e) {
            return "";
        }
    }

    /** candidates[] → Candidate (id = "id|accesskey"). */
    public static List<Candidate> parseSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (body == null) return out;
        try {
            JSONObject root = new JSONObject(body);
            if (root.optInt("status", 200) != 200) return out;
            JSONArray arr = root.optJSONArray("candidates");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", ""), key = o.optString("accesskey", "");
                String song = o.optString("song", "");
                if (id.isEmpty() || key.isEmpty() || song.isEmpty()) continue;
                Candidate c = new Candidate();
                c.source = "kugou";
                c.id = id + "|" + key;
                c.title = song;
                c.artist = o.optString("singer", "");
                c.durationMs = o.optLong("duration", 0);
                c.rank = out.size();
                out.add(c);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /** {"status":200,"fmt":"lrc","content":"<base64>"} → synced lyrics, unsynced ones marked {@code plain}, or null. */
    public static RawLyrics parseDownload(String body, Candidate c) {
        if (body == null) return null;
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("status", 200) != 200) return null;
            String fmt = o.optString("fmt", "lrc");
            if (!"lrc".equalsIgnoreCase(fmt)) return null;
            String content = o.optString("content", "");
            if (content.isEmpty()) return null;
            String lrc = new String(Base64.getMimeDecoder().decode(content), Charset.forName("UTF-8"));
            if (PlainLyrics.pureMusic(lrc)) return RawLyrics.instrumental("kugou", c.title, c.artist);
            List<Lyrics.Line> lines = LrcParser.parse(lrc);
            if (lines.isEmpty() || !LrcParser.isSynced(lines)) return PlainLyrics.raw("kugou", lrc, "", "", c.title, c.artist);
            return RawLyrics.of("kugou", lrc, "", c.title, c.artist);
        } catch (JSONException e) {
            return null;
        } catch (IllegalArgumentException e) {      // not base64
            return null;
        }
    }
}
