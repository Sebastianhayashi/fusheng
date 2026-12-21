package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Musixmatch "richsync" (逐字) lyrics — the catalogue behind Spotify's lyrics, strong on English,
 * K-pop and J-pop. Uses the app API with an anonymous user token (same flow as Lyricify Lyrics
 * Helper's Musixmatch provider, Apache-2.0). Only word timing is taken from here.
 */
public final class MusixmatchSource implements WordSource {

    private static final String BASE = "https://apic.musixmatch.com/ws/1.1/";
    private static final String APP_ID = "android-player-v1.0";
    private static final String[][] HEADERS = {
            {"User-Agent", "Dalvik/2.1.0 (Linux; U; Android 13)"},
            {"Cookie", "AWSELB=0; AWSELBCORS=0"}
    };

    private static final int ATTEMPTS = 3;           // the API often refuses the first try of a fresh token
    private static final long MIN_GAP_MS = 250;      // between two requests
    private static final long BLOCK_MS = 30L * 60 * 1000;

    /** Musixmatch asked for a captcha: stop asking for a while. */
    static final class Captcha extends IOException {
        Captcha() {
            super("musixmatch: captcha");
        }
    }

    private static String token;          // anonymous user token, shared for the process
    private static long blockedUntil;     // captcha: back off for a while
    private static long lastRequest;
    private static File tokenFile;        // the token is kept between runs (asking for new ones too often is what triggers the captcha)

    public MusixmatchSource() {
    }

    /** @param store where the anonymous token is kept between runs (may be null) */
    public MusixmatchSource(File store) {
        synchronized (MusixmatchSource.class) {
            tokenFile = store;
            if (token == null && store != null && store.isFile()) {
                try {
                    java.io.FileInputStream in = new java.io.FileInputStream(store);
                    try {
                        byte[] buf = new byte[512];
                        int n = in.read(buf);
                        String t = n > 0 ? new String(buf, 0, n, "UTF-8").trim() : "";
                        if (usable(t)) token = t;
                    } finally {
                        in.close();
                    }
                } catch (IOException ignored) {
                }
            }
        }
    }

    @Override
    public String id() {
        return "musixmatch";
    }

    @Override
    public List<Candidate> search(String query) throws IOException {
        return searchRequest("track.search?q=" + Http.enc(query) + "&page_size=10&page=1&s_track_rating=desc");
    }

    public List<Candidate> search(String title, String artist, long durMs) throws IOException {
        StringBuilder q = new StringBuilder("track.search?q_track=").append(Http.enc(title));
        if (artist != null && !artist.isEmpty()) q.append("&q_artist=").append(Http.enc(artist));
        if (durMs > 0) q.append("&q_duration=").append(durMs / 1000);
        q.append("&page_size=10&page=1&s_track_rating=desc");
        return searchRequest(q.toString());
    }

    /** An empty answer is sometimes just the API being flaky: ask once more before believing it. */
    private List<Candidate> searchRequest(String request) throws IOException {
        String body = call(request);
        if (trackCount(body) == 0) {
            pause(300);
            body = call(request);
        }
        return parseSearch(body);
    }

    @Override
    public String fetchWords(Candidate c) throws IOException {
        if (c.id == null || c.id.isEmpty()) return "";
        String request = "macro.subtitles.get?namespace=lyrics_richsynched&optional_calls=track.richsync"
                + "&subtitle_format=lrc&f_subtitle_length_max_deviation=40&track_id=" + Http.enc(c.id);
        String qrc = parseWords(call(request));
        if (qrc.isEmpty()) {          // the search said this track has richsync
            pause(300);
            qrc = parseWords(call(request));
        }
        return qrc;
    }

    /** An API call with the user token (fetched / renewed as needed), retried like the official clients do. */
    private String call(String request) throws IOException {
        synchronized (MusixmatchSource.class) {
            if (System.currentTimeMillis() < blockedUntil) throw new IOException("musixmatch: paused after a captcha");
        }
        IOException last = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                String tk = token();
                Http.Response r = get(BASE + request + "&usertoken=" + Http.enc(tk) + "&format=json&app_id=" + APP_ID
                        + "&t=" + rid());
                if (r.body.trim().isEmpty()) throw new IOException("musixmatch HTTP " + r.code);
                int st = status(r.body);
                String hint = hint(r.body);
                if (st == 404) return r.body;
                if (r.code < 200 || r.code >= 300) throw new IOException("musixmatch HTTP " + r.code);
                if (st == 200) return r.body;
                if (st == 401 && "renew".equalsIgnoreCase(hint)) {
                    invalidate();
                } else if (st == 401 && "captcha".equalsIgnoreCase(hint)) {
                    block();
                    throw new Captcha();
                }
                last = new IOException("musixmatch " + st + (hint.isEmpty() ? "" : " " + hint));
            } catch (Captcha e) {
                throw e;
            } catch (IOException e) {
                last = e;
            }
            if (attempt + 1 < ATTEMPTS) pause(Math.min(500L << attempt, 2000L));
        }
        throw last == null ? new IOException("musixmatch") : last;
    }

    /** One GET, at least MIN_GAP_MS after the previous one. */
    private static Http.Response get(String url) throws IOException {
        long wait;
        synchronized (MusixmatchSource.class) {
            long now = System.currentTimeMillis();
            wait = lastRequest + MIN_GAP_MS - now;
            lastRequest = Math.max(now, lastRequest + MIN_GAP_MS);
        }
        if (wait > 0) pause(wait);
        return Http.getAny(url, HEADERS, 6000, 8000);
    }

    private static void pause(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    private static String token() throws IOException {
        synchronized (MusixmatchSource.class) {
            if (usable(token)) return token;
        }
        Http.Response r = get(BASE + "token.get?user_language=en&app_id=" + APP_ID + "&t=" + rid());
        if (r.code < 200 || r.code >= 300) throw new IOException("musixmatch HTTP " + r.code);
        int st = status(r.body);
        String hint = hint(r.body);
        if (st == 401 && "captcha".equalsIgnoreCase(hint)) {
            block();
            throw new Captcha();
        }
        String t = parseToken(r.body);
        if (st != 200 || !usable(t)) throw new IOException("musixmatch token " + st + (hint.isEmpty() ? "" : " " + hint));
        synchronized (MusixmatchSource.class) {
            token = t;
            save(t);
        }
        return t;
    }

    private static void save(String t) {
        if (tokenFile == null) return;
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(tokenFile);
            try {
                out.write(t.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (IOException ignored) {
        }
    }

    private static synchronized void invalidate() {
        token = null;
        if (tokenFile != null) {
            //noinspection ResultOfMethodCallIgnored
            tokenFile.delete();
        }
    }

    private static synchronized void block() {
        blockedUntil = System.currentTimeMillis() + BLOCK_MS;
    }

    private static String rid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static boolean usable(String t) {
        if (t == null || t.trim().isEmpty() || "null".equals(t)) return false;
        if (t.startsWith("UpgradeOnly")) return false;
        for (int i = 0; i < t.length(); i++) if (t.charAt(i) != '0') return true;
        return false;
    }

    private static JSONObject header(String body) {
        try {
            JSONObject m = new JSONObject(body).optJSONObject("message");
            return m == null ? null : m.optJSONObject("header");
        } catch (JSONException e) {
            return null;
        }
    }

    static int status(String body) {
        JSONObject h = header(body);
        return h == null ? -1 : h.optInt("status_code", -1);
    }

    static String hint(String body) {
        JSONObject h = header(body);
        return h == null ? "" : h.optString("hint", "");
    }

    private static JSONObject body(JSONObject call) {
        JSONObject m = call == null ? null : call.optJSONObject("message");
        if (m == null) return null;
        JSONObject h = m.optJSONObject("header");
        if (h != null && h.optInt("status_code", 200) != 200) return null;
        return m.optJSONObject("body");
    }

    static String parseToken(String body) {
        try {
            JSONObject b = body(new JSONObject(body));
            return b == null ? null : b.optString("user_token", null);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Number of tracks in a track.search answer (before filtering). */
    static int trackCount(String body) {
        if (body == null) return 0;
        try {
            JSONObject b = body(new JSONObject(body));
            JSONArray list = b == null ? null : b.optJSONArray("track_list");
            return list == null ? 0 : list.length();
        } catch (JSONException e) {
            return 0;
        }
    }

    /** track.search → candidates that have richsync. */
    public static List<Candidate> parseSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (body == null) return out;
        try {
            JSONObject b = body(new JSONObject(body));
            JSONArray list = b == null ? null : b.optJSONArray("track_list");
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                JSONObject t = item == null ? null : item.optJSONObject("track");
                if (t == null || t.optInt("has_richsync", 0) != 1 || t.optInt("instrumental", 0) == 1) continue;
                Candidate c = new Candidate();
                c.source = "musixmatch";
                c.id = String.valueOf(t.optLong("track_id", 0));
                if ("0".equals(c.id)) continue;
                c.title = t.optString("track_name", "");
                c.artist = t.optString("artist_name", "");
                c.album = t.optString("album_name", "");
                c.durationMs = t.optLong("track_length", 0) * 1000;
                c.rank = out.size();
                out.add(c);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /** macro.subtitles.get (with track.richsync) → QRC text ("" when there is no richsync). */
    public static String parseWords(String body) {
        if (body == null) return "";
        try {
            JSONObject b = body(new JSONObject(body));
            JSONObject calls = b == null ? null : b.optJSONObject("macro_calls");
            JSONObject rb = body(calls == null ? null : calls.optJSONObject("track.richsync.get"));
            JSONObject rs = rb == null ? null : rb.optJSONObject("richsync");
            String rich = rs == null ? "" : rs.optString("richsync_body", "");
            return richsyncToQrc(rich);
        } catch (JSONException e) {
            return "";
        }
    }

    /** richsync_body: [{"ts":s,"te":s,"l":[{"c":"word","o":offsetSec}…],"x":"line"}…] → QRC text. */
    static String richsyncToQrc(String rich) {
        if (rich == null || rich.trim().isEmpty()) return "";
        List<WordLyrics.WLine> lines = new ArrayList<WordLyrics.WLine>();
        try {
            JSONArray arr = new JSONArray(rich);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject ln = arr.optJSONObject(i);
                JSONArray ws = ln == null ? null : ln.optJSONArray("l");
                if (ws == null || ws.length() == 0) continue;
                WordLyrics.WLine l = new WordLyrics.WLine();
                long ts = Math.round(ln.optDouble("ts", 0) * 1000), te = Math.round(ln.optDouble("te", 0) * 1000);
                l.start = ts;
                l.dur = Math.max(0, te - ts);
                for (int k = 0; k < ws.length(); k++) {
                    JSONObject w = ws.optJSONObject(k);
                    if (w == null) continue;
                    long s = ts + Math.round(w.optDouble("o", 0) * 1000);
                    JSONObject nx = k + 1 < ws.length() ? ws.optJSONObject(k + 1) : null;
                    long e = nx != null ? ts + Math.round(nx.optDouble("o", 0) * 1000) : Math.max(te, s);
                    l.words.add(w.optString("c", ""));
                    l.times.add(new long[]{s, Math.max(0, e - s)});
                }
                if (!l.text().trim().isEmpty()) lines.add(l);
            }
        } catch (JSONException e) {
            return "";
        }
        return lines.size() < 2 ? "" : WordLyrics.toQrc(lines);
    }
}
