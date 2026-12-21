package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns an English / romanised display name into the original-script title and artist — what
 * Spotify and Apple Music show for Japanese songs outside Japan, e.g. "We'll Be Alright" for
 * 大丈夫, or "Uma to Shika" by "Kenshi Yonezu". Uses the public iTunes Search API: find the track
 * under the displayed name in the US (then Taiwanese) storefront, then look the same track id up in
 * the Japanese storefront, which returns the native names.
 */
public class NativeTitleResolver {

    public static final class Result {
        public final String title;
        public final String artist;

        public Result(String title, String artist) {
            this.title = title;
            this.artist = artist;
        }
    }

    /** Where the iTunes answers come from (the network; tests give canned ones). */
    interface Fetcher {
        String get(String url) throws IOException;
    }

    private static final String[][] HEADERS = {{"User-Agent", "FloatLyrics/1.2 (Android)"}};
    private static final String SEARCH = "https://itunes.apple.com/search?media=music&entity=song&limit=10";
    private static final String LOOKUP = "https://itunes.apple.com/lookup?country=jp&id=";
    private static final String[] STOREFRONTS = {"us", "tw"};
    private static final Result NONE = new Result(null, null);

    private final SongMatcher matcher;
    private final Fetcher fetcher;
    private final Map<String, Result> memo = new LinkedHashMap<String, Result>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Result> e) {
            return size() > 64;
        }
    };

    public NativeTitleResolver(SongMatcher matcher) {
        this(matcher, new Fetcher() {
            @Override
            public String get(String url) throws IOException {
                return Http.get(url, HEADERS);
            }
        });
    }

    NativeTitleResolver(SongMatcher matcher, Fetcher fetcher) {
        this.matcher = matcher;
        this.fetcher = fetcher;
    }

    /** True when the title is written in Latin letters only, so it may be a localised name. */
    public static boolean worthResolving(TrackInfo t) {
        String title = TextNorm.cleanTitle(t.title);
        return !title.isEmpty() && TextNorm.isMostlyLatin(title);
    }

    /**
     * The native names, or null when the title is already in native script, the names are the same in
     * Japan (an English song), or nothing trustworthy was found. Answers are remembered for a while.
     */
    public Result resolve(TrackInfo t) throws IOException {
        if (!worthResolving(t)) return null;
        String title = TextNorm.cleanTitle(t.title);
        String artist = TextNorm.cleanArtist(t.artist);
        String key = title.toLowerCase(Locale.ROOT) + "\n" + artist.toLowerCase(Locale.ROOT) + "\n" + t.durationMs / 1000;
        synchronized (memo) {
            Result r = memo.get(key);
            if (r != null) return r == NONE ? null : r;
        }
        Result r = lookUp(title, artist, t.durationMs);     // a network failure is not remembered
        synchronized (memo) {
            memo.put(key, r == null ? NONE : r);
        }
        return r;
    }

    private Result lookUp(String title, String artist, long durationMs) throws IOException {
        List<String> arts = TextNorm.splitArtists(artist);
        String first = arts.isEmpty() ? artist : arts.get(0);
        // An artist shown in kana / kanji is written differently in those stores ("Yorushika"):
        // search by the title alone, and check the artist on the Japanese answer instead.
        boolean latinArtist = first.isEmpty() || !TextNorm.hasCjkOrKana(first);
        String term = latinArtist ? (title + " " + first).trim() : title;
        for (String country : STOREFRONTS) {
            List<Candidate> found = parse(fetcher.get(SEARCH + "&country=" + country + "&term=" + Http.enc(term)));
            Candidate best = matcher.best(found, title, latinArtist ? artist : "", durationMs);
            if (best == null) continue;
            List<Candidate> jp = parse(fetcher.get(LOOKUP + Http.enc(best.id)));
            if (jp.isEmpty()) continue;                       // not sold in Japan
            Candidate j = jp.get(0);
            if (!TextNorm.hasCjkOrKana(j.title + j.artist)) {
                if (latinArtist) return null;                 // the same names in Japan: nothing to resolve
                continue;
            }
            if (!latinArtist && TextNorm.artistSim(j.artist, artist, null) < 0.6) continue;   // another song of that name
            if (TextNorm.norm(j.title, null).equals(TextNorm.norm(title, null))
                    && TextNorm.norm(j.artist, null).equals(TextNorm.norm(artist, null))) return null;
            return new Result(j.title, j.artist);
        }
        return null;
    }

    /** Parses iTunes search / lookup JSON into candidates (songs only). */
    public static List<Candidate> parse(String body) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (body == null) return out;
        try {
            JSONArray arr = new JSONObject(body).optJSONArray("results");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (!"track".equals(o.optString("wrapperType", "track"))) continue;
                if (!"song".equals(o.optString("kind", "song"))) continue;
                long id = o.optLong("trackId", 0);
                String name = o.optString("trackName", "");
                if (id <= 0 || name.isEmpty()) continue;
                Candidate c = new Candidate();
                c.source = "itunes";
                c.id = String.valueOf(id);
                c.title = name;
                c.artist = o.optString("artistName", "");
                c.album = o.optString("collectionName", "");
                c.durationMs = o.optLong("trackTimeMillis", 0);
                c.rank = out.size();
                out.add(c);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }
}
