package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QQ Music (QQ音樂) public web endpoints (unofficial). Big Mandarin / Japanese / Korean catalogue,
 * synced LRC plus a Chinese translation ("trans") for many foreign songs.
 */
public final class QqMusicSource implements LyricSource, TranslationProvider, WordSource {

    private static final String[][] HEADERS = {
            {"User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Mobile Safari/537.36"},
            {"Referer", "https://y.qq.com/portal/player.html"}
    };
    /** The desktop client's headers, used for its own endpoints (search, QRC download). */
    private static final String[][] PC_HEADERS = {
            {"User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/63.0.3239.132 Safari/537.36"},
            {"Referer", "https://c.y.qq.com/"}
    };
    private static final Pattern QRC_CONTENT = Pattern.compile(
            "<content\\b[^>]*>\\s*(?:<!\\[CDATA\\[)?\\s*([0-9A-Fa-f]{16,})");
    private static final Pattern ENTITY = Pattern.compile("&(#\\d+|#x[0-9a-fA-F]+|apos|quot|amp|lt|gt|nbsp);");

    @Override
    public String id() {
        return "qq";
    }

    @Override
    public String label() {
        return "QQ音樂";
    }

    @Override
    public RawLyrics find(TrackInfo t, SongMatcher m) throws IOException {
        List<String[]> qs = t.queries();
        RawLyrics plain = null;
        int searches = 0;
        for (int i = 0; i < qs.size() && searches < 3; i++) {
            String[] q = qs.get(i);
            List<String> arts = TextNorm.splitArtists(q[1]);
            String artist = arts.isEmpty() ? q[1] : arts.get(0);
            String query = artist.isEmpty() ? q[0] : q[0] + " " + artist;
            List<Candidate> ranked = m.rank(search(query), q, t);
            searches++;
            if (ranked.isEmpty() && !artist.isEmpty() && searches < 3) {
                ranked = m.rank(search(q[0]), q, t);
                searches++;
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

    /**
     * Song search. The desktop client's endpoint (musicu.fcg) is the one current clients use; the
     * old web search (client_search_cp) often answers with an empty list nowadays and is only the fallback.
     */
    @Override
    public List<Candidate> search(String query) throws IOException {
        IOException err = null;
        try {
            List<Candidate> found = searchDesktop(query);
            if (!found.isEmpty()) return found;
        } catch (IOException e) {
            err = e;
        }
        try {
            String url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&inCharset=utf8&outCharset=utf-8"
                    + "&new_json=1&cr=1&t=0&aggr=1&p=1&n=10&w=" + Http.enc(query);
            return parseSearch(Http.get(url, HEADERS));
        } catch (IOException e) {
            if (err == null) return new ArrayList<Candidate>();   // the desktop search answered: nothing found
            throw err;
        }
    }

    private List<Candidate> searchDesktop(String query) throws IOException {
        String body;
        try {
            JSONObject param = new JSONObject();
            param.put("num_per_page", "20");
            param.put("page_num", "1");
            param.put("query", query);
            param.put("search_type", 0);
            JSONObject req = new JSONObject();
            req.put("method", "DoSearchForQQMusicDesktop");
            req.put("module", "music.search.SearchCgiService");
            req.put("param", param);
            body = new JSONObject().put("req_1", req).toString();
        } catch (JSONException e) {
            throw new IOException(e.getMessage());
        }
        Http.Response r = Http.post("https://u6.y.qq.com/cgi-bin/musicu.fcg", PC_HEADERS, body,
                "application/json; charset=utf-8", 8000, 12000);
        if (r.code < 200 || r.code >= 300) throw new IOException("HTTP " + r.code);
        return parseDesktopSearch(r.body);
    }

    /** musicu.fcg: req_1.data.body.song.list[] (same song objects as the web search, plus "grp" = other versions). */
    public static List<Candidate> parseDesktopSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        JSONObject root = json(body);
        if (root == null || root.optInt("code", 0) != 0) return out;
        JSONObject req = root.optJSONObject("req_1");
        if (req == null || req.optInt("code", 0) != 0) return out;
        JSONObject data = req.optJSONObject("data");
        if (data == null || data.optInt("code", 0) != 0) return out;
        JSONObject b = data.optJSONObject("body");
        JSONObject song = b == null ? null : b.optJSONObject("song");
        JSONArray list = song == null ? null : song.optJSONArray("list");
        if (list == null && b != null) list = b.optJSONArray("item_song");   // the mobile variant's name
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject s = list.optJSONObject(i);
            if (s == null) continue;
            addSong(out, s);
            JSONArray grp = s.optJSONArray("grp");
            for (int k = 0; grp != null && k < grp.length(); k++) {
                JSONObject g = grp.optJSONObject(k);
                if (g != null) addSong(out, g);
            }
        }
        return out;
    }

    @Override
    public List<Candidate> searchLyrics(String lyricLine) {
        return new ArrayList<Candidate>();
    }

    @Override
    public RawLyrics fetch(Candidate c) throws IOException {
        String url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?format=json&inCharset=utf8"
                + "&outCharset=utf-8&g_tk=5381&loginUin=0&hostUin=0&notice=0&platform=yqq&needNewCode=0&songmid="
                + Http.enc(c.id);
        RawLyrics r = parseLyric(Http.get(url, HEADERS), c);
        if (r != null && !r.instrumental) {
            r.sid = c.id + "|" + c.numId;
            try {
                r.wlrc = fetchWords(c);             // word timing is a bonus: never fail the lyrics for it
                if (!r.wlrc.isEmpty()) r.wsource = "qq";
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return r;
    }

    /** QRC (逐字) lyrics: lyric_download.fcg returns them hex-encoded and encrypted. */
    @Override
    public String fetchWords(Candidate c) throws IOException {
        if (c.numId == null || c.numId.isEmpty()) return "";
        Http.Response resp = Http.post("https://c.y.qq.com/qqmusic/fcgi-bin/lyric_download.fcg", PC_HEADERS,
                "version=15&miniversion=82&lrctype=4&musicid=" + Http.enc(c.numId),
                "application/x-www-form-urlencoded", 10000, 15000);
        if (resp.code < 200 || resp.code >= 300) throw new IOException("HTTP " + resp.code);
        return parseWords(resp.body);
    }

    /** lyric_download.fcg XML → QRC text ("" when there is none or it cannot be decrypted). */
    public static String parseWords(String body) {
        if (body == null) return "";
        Matcher m = QRC_CONTENT.matcher(body.replace("<!--", "").replace("-->", ""));
        if (!m.find()) return "";
        String plain = QrcDecrypter.decrypt(m.group(1));
        if (plain == null) return "";
        List<WordLyrics.WLine> lines = WordLyrics.parseQrc(plain);
        return lines.size() < 2 ? "" : WordLyrics.toQrc(lines);
    }

    /** data.song.list[] — accepts both the new_json (mid/name/album.name) and the legacy field names. */
    public static List<Candidate> parseSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        JSONObject root = json(body);
        if (root == null || root.optInt("code", 0) != 0) return out;
        JSONObject data = root.optJSONObject("data");
        JSONObject song = data == null ? null : data.optJSONObject("song");
        JSONArray list = song == null ? null : song.optJSONArray("list");
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject s = list.optJSONObject(i);
            if (s != null) addSong(out, s);
        }
        return out;
    }

    /** One song object (new_json names mid/name/album.name, or the legacy songmid/songname/albumname). */
    private static void addSong(List<Candidate> out, JSONObject s) {
        String mid = first(s.optString("mid", ""), s.optString("songmid", ""));
        String name = first(first(s.optString("name", ""), s.optString("title", "")), s.optString("songname", ""));
        name = name.replace("<em>", "").replace("</em>", "");       // search highlighting
        if (mid.isEmpty() || name.isEmpty()) return;
        for (Candidate o : out) if (mid.equals(o.id)) return;
        Candidate c = new Candidate();
        c.source = "qq";
        c.id = mid;
        long num = s.optLong("id", 0);
        if (num <= 0) num = s.optLong("songid", 0);
        if (num > 0) c.numId = String.valueOf(num);
        c.title = name;
        StringBuilder sb = new StringBuilder();
        JSONArray singers = s.optJSONArray("singer");
        if (singers != null) {
            for (int k = 0; k < singers.length(); k++) {
                JSONObject a = singers.optJSONObject(k);
                if (a == null) continue;
                String n = a.optString("name", "").replace("<em>", "").replace("</em>", "");
                if (n.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" / ");
                sb.append(n);
            }
        }
        c.artist = sb.toString();
        JSONObject al = s.optJSONObject("album");
        c.album = al != null ? first(al.optString("name", ""), al.optString("title", "")) : s.optString("albumname", "");
        c.album = c.album.replace("<em>", "").replace("</em>", "");
        c.durationMs = s.optLong("interval", 0) * 1000L;
        c.rank = out.size();
        out.add(c);
    }

    /**
     * {"retcode":0,"lyric":"<base64>","trans":"<base64>"} (maybe JSONP-wrapped) → synced lyrics, unsynced
     * ones marked {@code plain}, or null.
     */
    public static RawLyrics parseLyric(String body, Candidate c) {
        JSONObject o = json(body);
        if (o == null) return null;
        if (o.optInt("retcode", o.optInt("code", 0)) != 0) return null;
        String lrc = decode(o.optString("lyric", ""));
        String trans = decode(o.optString("trans", ""));
        if (PlainLyrics.pureMusic(lrc)) return RawLyrics.instrumental("qq", c.title, c.artist);
        List<Lyrics.Line> lines = LrcParser.parse(lrc);
        if (lines.isEmpty() || !LrcParser.isSynced(lines)) return PlainLyrics.raw("qq", lrc, trans, "", c.title, c.artist);
        return RawLyrics.of("qq", lrc, trans, c.title, c.artist);
    }

    /** Lyric fields are base64 by default; plain (HTML-entity escaped) text when nobase64 was used. */
    static String decode(String v) {
        if (v == null || v.isEmpty()) return "";
        String s = v.trim();
        if (!s.contains("[") && s.matches("[A-Za-z0-9+/=\\s]+")) {
            try {
                s = new String(Base64.getMimeDecoder().decode(s), Charset.forName("UTF-8"));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return unescape(s);
    }

    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), rep;
            if (e.startsWith("#x")) rep = new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
            else if (e.startsWith("#")) rep = new String(Character.toChars(Integer.parseInt(e.substring(1))));
            else if (e.equals("apos")) rep = "'";
            else if (e.equals("quot")) rep = "\"";
            else if (e.equals("amp")) rep = "&";
            else if (e.equals("lt")) rep = "<";
            else if (e.equals("gt")) rep = ">";
            else rep = " ";
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Parses JSON, tolerating a JSONP wrapper such as MusicJsonCallback({...}). */
    static JSONObject json(String body) {
        if (body == null) return null;
        String b = body.trim();
        int open = b.indexOf('{'), close = b.lastIndexOf('}');
        if (open < 0 || close <= open) return null;
        try {
            return new JSONObject(b.substring(open, close + 1));
        } catch (JSONException e) {
            return null;
        }
    }

    private static String first(String a, String b) {
        return a != null && !a.isEmpty() ? a : (b == null ? "" : b);
    }
}
