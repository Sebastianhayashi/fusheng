package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NetEase Cloud Music public web endpoints (unofficial). Good coverage of Mandarin / Japanese songs,
 * and often ships a Chinese translation (tlyric) for foreign-language lyrics.
 */
public final class NeteaseSource implements LyricSource, TranslationProvider, WordSource {

    private static final String[][] HEADERS = {
            {"User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/128.0 Mobile Safari/537.36"},
            {"Referer", "https://music.163.com/"}
    };

    @Override
    public String id() {
        return "netease";
    }

    @Override
    public String label() {
        return "網易雲音樂";
    }

    @Override
    public RawLyrics find(TrackInfo t, SongMatcher m) throws IOException {
        List<String[]> qs = t.queries();
        RawLyrics instrumentalHit = null, plain = null;
        int searches = 0;
        for (int i = 0; i < qs.size() && searches < 3; i++) {
            String[] q = qs.get(i);
            String firstArtist = q[1].isEmpty() ? "" : TextNorm.splitArtists(q[1]).isEmpty()
                    ? q[1] : TextNorm.splitArtists(q[1]).get(0);
            String query = firstArtist.isEmpty() ? q[0] : q[0] + " " + firstArtist;
            List<Candidate> ranked = m.rank(search(query), q, t);
            searches++;
            if (ranked.isEmpty() && !firstArtist.isEmpty() && searches < 3) {
                ranked = m.rank(search(q[0]), q, t);
                searches++;
            }
            for (int k = 0; k < ranked.size() && k < 2; k++) {
                RawLyrics r = fetch(ranked.get(k));
                if (r == null) continue;
                if (r.instrumental) {
                    if (instrumentalHit == null) instrumentalHit = r;
                    continue;
                }
                if (r.plain) {                    // only if no version of the song has timing
                    if (plain == null) plain = r;
                    continue;
                }
                return r;
            }
            if (instrumentalHit != null) return instrumentalHit;
        }
        return instrumentalHit != null ? instrumentalHit : plain;
    }

    @Override
    public List<Candidate> search(String query) throws IOException {
        String url = "https://music.163.com/api/cloudsearch/pc?s=" + Http.enc(query)
                + "&type=1&offset=0&limit=10";
        return parseSearch(Http.get(url, HEADERS));
    }

    /** Search by a line of the lyrics (finds the song even when the title is written differently). */
    @Override
    public List<Candidate> searchLyrics(String lyricLine) throws IOException {
        String url = "https://music.163.com/api/cloudsearch/pc?s=" + Http.enc(lyricLine)
                + "&type=1006&offset=0&limit=10";
        return parseSearch(Http.get(url, HEADERS));
    }

    @Override
    public RawLyrics fetch(Candidate c) throws IOException {
        String url = "https://music.163.com/api/song/lyric?id=" + Http.enc(c.id) + "&lv=-1&kv=-1&tv=-1&rv=-1&yv=-1";
        RawLyrics r = parseLyric(Http.get(url, HEADERS), c);
        if (r != null) r.sid = c.id;       // lets the word-timing search ask for this very song
        return r;
    }

    /**
     * 逐字 (YRC) lyrics: only the app endpoint song/lyric/v1 has them, and it needs eapi signing.
     * Kept separate from fetch() so the ordinary lyrics never wait for (or break because of) it.
     */
    @Override
    public String fetchWords(Candidate c) throws IOException {
        if (c.id == null || c.id.isEmpty()) return "";
        Map<String, String> d = new LinkedHashMap<String, String>();
        d.put("id", c.id);
        d.put("cp", "false");
        d.put("lv", "0");
        d.put("kv", "0");
        d.put("tv", "0");
        d.put("rv", "0");
        d.put("yv", "0");
        d.put("ytv", "0");
        d.put("yrv", "0");
        d.put("csrf_token", "");
        IOException err;
        try {
            String body = NeteaseEapi.post("/api/song/lyric/v1", d);
            int code = codeOf(body);
            if (code == 200) return parseWords(body);
            err = new IOException("網易雲回應 " + (code == Integer.MIN_VALUE ? "無法解析" : "code " + code));
        } catch (IOException e) {
            err = e;
        }
        // the same endpoint without the app signing, as a second chance
        try {
            String body = Http.get("https://music.163.com/api/song/lyric/v1?id=" + Http.enc(c.id)
                    + "&cp=false&lv=0&kv=0&tv=0&rv=0&yv=0&ytv=0&yrv=0", HEADERS);
            if (codeOf(body) == 200) return parseWords(body);
        } catch (IOException ignored) {
        }
        throw err;
    }

    /** "code" of a NetEase JSON answer; Integer.MIN_VALUE when it is not JSON. */
    static int codeOf(String body) {
        if (body == null) return Integer.MIN_VALUE;
        try {
            return new JSONObject(body).optInt("code", 200);
        } catch (JSONException e) {
            return Integer.MIN_VALUE;
        }
    }

    /** song/lyric/v1 JSON → QRC text ("" when the song has no YRC). */
    public static String parseWords(String body) {
        if (body == null) return "";
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("code", 200) != 200) return "";
            String qrc = WordLyrics.yrcToQrc(lyricOf(o.optJSONObject("yrc")));
            return WordLyrics.parseQrc(qrc).size() < 2 ? "" : qrc;
        } catch (JSONException e) {
            return "";
        }
    }

    /** Parses /api/cloudsearch/pc (ar/al/dt) — also tolerates the older artists/album/duration names. */
    public static List<Candidate> parseSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (body == null) return out;
        try {
            JSONObject root = new JSONObject(body);
            if (root.optInt("code", 200) != 200) return out;
            JSONObject result = root.optJSONObject("result");   // a String here = region-locked reply
            if (result == null) return out;
            JSONArray songs = result.optJSONArray("songs");
            if (songs == null) return out;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject s = songs.optJSONObject(i);
                if (s == null) continue;
                Candidate c = new Candidate();
                c.source = "netease";
                long id = s.optLong("id", 0);
                if (id <= 0) continue;
                c.id = String.valueOf(id);
                c.title = s.optString("name", "");
                JSONArray ar = s.optJSONArray("ar");
                if (ar == null) ar = s.optJSONArray("artists");
                StringBuilder sb = new StringBuilder();
                if (ar != null) {
                    for (int k = 0; k < ar.length(); k++) {
                        JSONObject a = ar.optJSONObject(k);
                        if (a == null) continue;
                        String n = a.optString("name", "");
                        if (n.isEmpty() || "null".equals(n)) continue;
                        if (sb.length() > 0) sb.append(" / ");
                        sb.append(n);
                    }
                }
                c.artist = sb.toString();
                JSONObject al = s.optJSONObject("al");
                if (al == null) al = s.optJSONObject("album");
                c.album = al == null ? "" : al.optString("name", "");
                if ("null".equals(c.album)) c.album = "";
                c.durationMs = s.has("dt") ? s.optLong("dt", 0) : s.optLong("duration", 0);
                c.rank = out.size();
                if (!c.title.isEmpty()) out.add(c);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /** Parses /api/song/lyric. Unsynced lyrics come back marked {@code plain}; null when there are none. */
    public static RawLyrics parseLyric(String body, Candidate c) {
        if (body == null) return null;
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("code", 200) != 200) return null;
            if (o.optBoolean("nolyric", false)) return RawLyrics.instrumental("netease", c.title, c.artist);
            if (o.optBoolean("uncollected", false)) return null;
            String lrc = lyricOf(o.optJSONObject("lrc"));
            String tlrc = lyricOf(o.optJSONObject("tlyric"));
            String rlrc = lyricOf(o.optJSONObject("romalrc"));
            if (PlainLyrics.pureMusic(lrc)) return RawLyrics.instrumental("netease", c.title, c.artist);
            List<Lyrics.Line> lines = LrcParser.parse(lrc);
            if (lines.isEmpty() || !LrcParser.isSynced(lines)) {
                return PlainLyrics.raw("netease", lrc, tlrc, rlrc, c.title, c.artist);
            }
            RawLyrics r = RawLyrics.of("netease", lrc, tlrc, c.title, c.artist);
            if (!rlrc.trim().isEmpty()) r.rlrc = rlrc;   // rsource "" = shipped with the lyrics
            String yrc = WordLyrics.yrcToQrc(lyricOf(o.optJSONObject("yrc")));   // only some answers carry it
            if (WordLyrics.parseQrc(yrc).size() >= 2) {
                r.wlrc = yrc;
                r.wsource = "netease";
            }
            return r;
        } catch (JSONException e) {
            return null;
        }
    }

    private static String lyricOf(JSONObject o) {
        if (o == null || o.isNull("lyric")) return "";
        return o.optString("lyric", "");
    }
}
