package tw.colin.floatlyrics.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Looks for an existing human translation of lyrics we already have (typically from LRCLIB)
 * on NetEase, even when the player shows a romanised / English title:
 * 1) search with the player's title, 2) search with the native title from iTunes,
 * 3) search NetEase by a line of the lyrics themselves.
 * A candidate is only accepted when its original lines actually match ours, so a wrong song
 * can never attach a wrong translation. The translation keeps our own timestamps.
 */
public class TranslationFinder {

    /** What was found for our lines (either may be null). */
    public static final class Found {
        public String tlrc;
        public String rlrc;
        /** Which provider it came from (netease / qq). */
        public String source = "";
    }

    private final List<TranslationProvider> providers;
    private final NativeTitleResolver resolver;
    private final SongMatcher matcher;
    private final ChineseConverter conv;

    public TranslationFinder(TranslationProvider provider, NativeTitleResolver resolver, SongMatcher matcher, ChineseConverter conv) {
        this(java.util.Collections.singletonList(provider), resolver, matcher, conv);
    }

    public TranslationFinder(List<TranslationProvider> providers, NativeTitleResolver resolver, SongMatcher matcher, ChineseConverter conv) {
        this.providers = new ArrayList<TranslationProvider>(providers);
        this.resolver = resolver;
        this.matcher = matcher;
        this.conv = conv;
    }

    /** Translation and/or romaji LRC aligned to {@code base}, or null when neither was found. */
    public Found find(TrackInfo t, List<Lyrics.Line> base, boolean wantTrans, boolean wantRoma) throws IOException {
        return find(t, base, wantTrans, wantRoma, true);
    }

    /**
     * @param timed false when the times of {@code base} were only estimated (lyrics without timing): the
     *              other copy is then matched to it by the text alone.
     */
    public Found find(TrackInfo t, List<Lyrics.Line> base, boolean wantTrans, boolean wantRoma, boolean timed)
            throws IOException {
        if (!wantTrans && !wantRoma) return null;
        int nonEmpty = 0;
        for (Lyrics.Line l : base) if (!l.text.isEmpty()) nonEmpty++;
        if (nonEmpty == 0) return null;
        int need = Math.max(3, (int) Math.ceil(nonEmpty * 0.3));
        Set<String> tried = new HashSet<String>();
        String title = TextNorm.cleanTitle(t.title), artist = TextNorm.cleanArtist(t.artist);
        boolean resolved = false;
        NativeTitleResolver.Result nt = null;
        IOException last = null;
        int ok = 0;

        for (TranslationProvider p : providers) {
            try {
                // 1. the player's own title / artist
                // loose artist check: a copy is only used when its lines match ours (alignment below)
                Found r = tryList(p, matcher.rank(p.search(query(title, artist)), title, artist, t.album, t.durationMs, true),
                        base, need, tried, wantTrans, wantRoma, timed);
                ok++;
                if (r != null) return r;

                // 2. native-script title (romanised Spotify names) — resolved once for all providers
                if (!resolved) {
                    resolved = true;
                    if (resolver != null) {
                        try {
                            nt = resolver.resolve(t);
                        } catch (IOException ignored) {        // iTunes down: carry on with the lyric search
                        }
                    }
                }
                if (nt != null) {
                    r = tryList(p, matcher.rank(p.search(query(nt.title, nt.artist)), nt.title, nt.artist, null,
                            t.durationMs, true), base, need, tried, wantTrans, wantRoma, timed);
                    if (r != null) return r;
                }

                // 3. a line of the lyrics
                for (String line : lyricQueries(base, 2)) {
                    List<Candidate> hits = p.searchLyrics(line);
                    if (hits.isEmpty()) break;
                    List<Candidate> keep = new ArrayList<Candidate>();
                    for (Candidate c : hits) {
                        if (t.durationMs > 0 && c.durationMs > 0 && Math.abs(c.durationMs - t.durationMs) > 8000) continue;
                        keep.add(c);
                    }
                    r = tryList(p, keep, base, need, tried, wantTrans, wantRoma, timed);
                    if (r != null) return r;
                }
            } catch (IOException e) {
                last = e;                               // this provider is down; try the next one
            }
        }
        if (ok == 0 && last != null) throw last;
        return null;
    }

    private Found tryList(TranslationProvider p, List<Candidate> list, List<Lyrics.Line> base, int need, Set<String> tried,
                          boolean wantTrans, boolean wantRoma, boolean timed) throws IOException {
        int fetched = 0;
        for (Candidate c : list) {
            if (fetched >= 3) break;
            if (!tried.add(p.id() + ":" + c.id)) continue;
            fetched++;
            RawLyrics raw = p.fetch(c);
            if (raw == null || raw.instrumental || raw.plain) continue;
            boolean hasT = wantTrans && raw.tlrc != null && !raw.tlrc.trim().isEmpty();
            boolean hasR = wantRoma && raw.rlrc != null && !raw.rlrc.trim().isEmpty();
            if (!hasT && !hasR) continue;
            List<Lyrics.Line> other = LrcParser.parse(raw.lrc);
            if (hasT) LrcParser.mergeTranslation(other, LrcParser.parse(raw.tlrc));
            if (hasR) LrcParser.mergeRomaji(other, LrcParser.parse(raw.rlrc));
            List<Lyrics.Line> copy = LrcParser.copyWithoutTranslations(base);
            if (LrcParser.alignTranslations(copy, other, conv, timed) < need) continue;
            Found f = new Found();
            f.source = p.id();
            if (hasT) {
                String s = LrcParser.buildTranslationLrc(copy);
                if (!s.isEmpty()) f.tlrc = s;
            }
            if (hasR) {
                String s = LrcParser.buildRomajiLrc(copy);
                if (!s.isEmpty()) f.rlrc = s;
            }
            if (f.tlrc != null || f.rlrc != null) return f;
        }
        return null;
    }

    private static String query(String title, String artist) {
        List<String> arts = TextNorm.splitArtists(artist);
        String a = arts.isEmpty() ? artist : arts.get(0);
        return (title + " " + (a == null ? "" : a)).trim();
    }

    /** Distinctive lines from the middle of the song (credits and very short lines skipped). */
    static List<String> lyricQueries(List<Lyrics.Line> base, int max) {
        List<String> pool = new ArrayList<String>();
        for (Lyrics.Line l : base) {
            String s = l.text.trim();
            int n = s.codePointCount(0, s.length());
            if (n < 6 || n > 40) continue;
            int colon = Math.max(s.indexOf(':'), s.indexOf('：'));
            if (colon >= 0 && colon < 10) continue;                // 作詞：… / Composer: …
            if (TextNorm.norm(s, null).length() < 5) continue;
            pool.add(s);
        }
        List<String> out = new ArrayList<String>();
        if (pool.isEmpty()) return out;
        int[] picks = {pool.size() * 2 / 5, pool.size() / 2 + 1, pool.size() / 4};
        for (int p : picks) {
            if (out.size() >= max) break;
            String s = pool.get(Math.min(pool.size() - 1, Math.max(0, p)));
            if (!out.contains(s)) out.add(s);
        }
        return out;
    }
}
