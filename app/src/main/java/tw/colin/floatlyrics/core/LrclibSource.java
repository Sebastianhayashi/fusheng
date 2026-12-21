package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** LRCLIB (https://lrclib.net) — free, open, community-maintained synced lyrics. */
public final class LrclibSource implements LyricSource {

    private static final String BASE = "https://lrclib.net/api";
    private static final String[][] HEADERS = {
            {"User-Agent", "FloatLyrics/1.0 (Android floating-lyrics app; personal use)"},
            {"Lrclib-Client", "FloatLyrics/1.0"}
    };

    @Override
    public String id() {
        return "lrclib";
    }

    @Override
    public String label() {
        return "LRCLIB";
    }

    @Override
    public RawLyrics find(TrackInfo t, SongMatcher m) throws IOException {
        RawLyrics plain = null, instrumental = null;    // plain: only if no version of the song has timing
        // 1. Exact signature lookup (title + artist + duration ±2 s on the server side).
        if (!t.title.isEmpty() && !t.artist.isEmpty()) {
            String url = BASE + "/get?track_name=" + Http.enc(t.title) + "&artist_name=" + Http.enc(t.artist);
            if (t.durationMs >= 1000 && t.durationMs <= 3600000L) url += "&duration=" + Math.round(t.durationMs / 1000.0);
            String body = Http.get(url, HEADERS);
            if (body != null) {
                try {
                    Candidate c = parseTrack(new JSONObject(body), 0);
                    if (c != null) {
                        if (c.instrumental) return RawLyrics.instrumental(id(), c.title, c.artist);
                        if (c.synced != null) return toRaw(c);
                        plain = fetch(c);
                    }
                } catch (JSONException ignored) {
                }
            }
        }
        // 2. Structured / free-text search with our own scoring.
        List<String[]> qs = t.queries();
        for (int i = 0; i < qs.size() && i < 2; i++) {
            String[] q = qs.get(i);
            String url = q[1].isEmpty()
                    ? BASE + "/search?q=" + Http.enc(q[0])
                    : BASE + "/search?track_name=" + Http.enc(q[0]) + "&artist_name=" + Http.enc(q[1]);
            List<Candidate> ranked = m.rank(parseSearch(Http.get(url, HEADERS)), q, t);
            if (ranked.isEmpty() && !q[1].isEmpty()) {
                String url2 = BASE + "/search?q=" + Http.enc(q[0] + " " + q[1]);
                ranked = m.rank(parseSearch(Http.get(url2, HEADERS)), q, t);
            }
            for (Candidate c : ranked) {
                if (c.synced != null) return toRaw(c);
                if (c.instrumental) {
                    if (instrumental == null) instrumental = RawLyrics.instrumental(id(), c.title, c.artist);
                } else if (plain == null) {
                    plain = fetch(c);
                }
            }
            if (instrumental != null && plain == null) return instrumental;
        }
        return plain != null ? plain : instrumental;
    }

    @Override
    public List<Candidate> search(String query) throws IOException {
        return parseSearch(Http.get(BASE + "/search?q=" + Http.enc(query), HEADERS));
    }

    @Override
    public RawLyrics fetch(Candidate c) {
        if (c.instrumental) return RawLyrics.instrumental(id(), c.title, c.artist);
        if (c.synced != null) return toRaw(c);
        return c.plain == null ? null : PlainLyrics.raw(id(), c.plain, "", "", c.title, c.artist);
    }

    private RawLyrics toRaw(Candidate c) {
        return RawLyrics.of(id(), c.synced, "", c.title, c.artist);
    }

    /** Parses /api/search output; keeps only entries with lyrics (synced, or plain text) or marked instrumental. */
    public static List<Candidate> parseSearch(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (body == null) return out;
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Candidate c = parseTrack(o, out.size());
                if (c != null && (c.synced != null || c.plain != null || c.instrumental)) out.add(c);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    static Candidate parseTrack(JSONObject o, int rank) {
        Candidate c = new Candidate();
        c.source = "lrclib";
        c.id = String.valueOf(o.optLong("id"));
        c.title = firstNonEmpty(o.optString("trackName", ""), o.optString("name", ""));
        c.artist = o.optString("artistName", "");
        c.album = o.optString("albumName", "");
        c.durationMs = Math.round(o.optDouble("duration", 0) * 1000.0);
        c.instrumental = o.optBoolean("instrumental", false);
        String synced = o.isNull("syncedLyrics") ? "" : o.optString("syncedLyrics", "");
        c.synced = synced.trim().isEmpty() || !LrcParser.isSynced(LrcParser.parse(synced)) ? null : synced;
        String plain = o.isNull("plainLyrics") ? "" : o.optString("plainLyrics", "");
        if (c.synced == null && PlainLyrics.usable(plain.trim().isEmpty() ? synced : plain)) {
            c.plain = plain.trim().isEmpty() ? synced : plain;
        }
        c.rank = rank;
        return c.title.isEmpty() ? null : c;
    }

    private static String firstNonEmpty(String a, String b) {
        return a != null && !a.isEmpty() && !"null".equals(a) ? a : (b == null || "null".equals(b) ? "" : b);
    }
}
