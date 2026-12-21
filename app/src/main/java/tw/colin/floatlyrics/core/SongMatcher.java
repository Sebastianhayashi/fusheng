package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Scores search results against the playing track (title, artist, duration). */
public final class SongMatcher {

    /** Third element of a {@link TrackInfo#queries()} entry whose artist is only a hint (a video channel's name). */
    public static final String LOOSE = "loose";

    /** How a candidate's artist compares with the one playing (see {@link #artistVerdict}). */
    static final int ARTIST_UNKNOWN = 0, ARTIST_SAME = 1, ARTIST_OTHER = 2, ARTIST_CROSS = 3;

    private static final double SAME_ARTIST = 0.5;

    // What players and stores write when they do not know the artist: says nothing about who sings.
    private static final Set<String> NO_ARTIST = new HashSet<String>(Arrays.asList(
            "unknown", "unknownartist", "artist", "variousartists", "various", "va", "群星", "群星演唱",
            "未知", "未知歌手", "未知艺人", "未知藝人", "未知艺术家", "未知藝術家", "未知的艺术家", "佚名",
            "不明", "不明なアーティスト", "アーティスト不明", "알수없는아티스트"));

    private final ChineseConverter conv;

    public SongMatcher(ChineseConverter conv) {
        this.conv = conv;
    }

    /**
     * Same as {@link #score(Candidate, String, String, long)} plus a small bonus for a matching album —
     * not for a single named after the song ("Something New" on the album "Something New"), which says
     * nothing that the title has not said already.
     */
    public double score(Candidate c, String qTitle, String qArtist, String qAlbum, long durMs) {
        double s = score(c, qTitle, qArtist, durMs);
        if (s >= 0 && qAlbum != null && !qAlbum.trim().isEmpty() && c.album != null && !c.album.isEmpty()
                && !namedAfter(c.album, c.title) && !namedAfter(qAlbum, qTitle)) {
            if (TextNorm.sim(TextNorm.norm(c.album, conv), TextNorm.norm(qAlbum, conv)) >= 0.8) s += 0.05;
        }
        return s;
    }

    private boolean namedAfter(String album, String title) {
        String a = TextNorm.norm(TextNorm.cleanTitle(album), conv), t = TextNorm.norm(TextNorm.cleanTitle(title), conv);
        return !a.isEmpty() && (a.equals(t) || TextNorm.sim(a, t) >= 0.8);
    }

    /** No usable artist name: empty, or a placeholder such as "<unknown>" / "Various Artists" / 群星. */
    static boolean noArtist(String a) {
        return a == null || NO_ARTIST.contains(TextNorm.norm(a, null)) || TextNorm.norm(a, null).isEmpty();
    }

    /**
     * SAME: the names match. OTHER: written in the same script and clearly different — another artist's
     * song of the same name. CROSS: written in different scripts (米津玄師 / Kenshi Yonezu), so the names
     * cannot be compared. UNKNOWN: one side has no artist.
     */
    int artistVerdict(String candidate, String query) {
        if (noArtist(candidate) || noArtist(query)) return ARTIST_UNKNOWN;
        if (TextNorm.artistSim(candidate, query, conv) >= SAME_ARTIST) return ARTIST_SAME;
        List<String> cs = names(candidate), qs = names(query);
        if (cs.isEmpty() || qs.isEmpty()) return ARTIST_UNKNOWN;
        for (String c : cs) {
            boolean comparable = false;
            for (String q : qs) if (TextNorm.hasCjkOrKana(c) == TextNorm.hasCjkOrKana(q)) comparable = true;
            if (!comparable) return ARTIST_CROSS;
        }
        return ARTIST_OTHER;
    }

    private static List<String> names(String artist) {
        List<String> out = new ArrayList<String>();
        for (String a : TextNorm.splitArtists(artist)) if (!noArtist(a)) out.add(a);
        return out;
    }

    /** Returns score (about 0..1), or -1 when the candidate is clearly a different recording. */
    public double score(Candidate c, String qTitle, String qArtist, long durMs) {
        String qt = TextNorm.norm(qTitle, conv);
        double ts = Math.max(TextNorm.sim(TextNorm.norm(c.title, conv), qt),
                TextNorm.sim(TextNorm.norm(TextNorm.cleanTitle(c.title), conv), qt));
        if (TextNorm.looksInstrumental(c.title) && !TextNorm.looksInstrumental(qTitle)) ts -= 0.35;

        double as;
        switch (artistVerdict(c.artist, qArtist)) {
            case ARTIST_UNKNOWN:
                as = 0.5;
                break;
            case ARTIST_CROSS:      // may well be the same artist: rank it above a clearly different one
                as = Math.max(0.25, TextNorm.artistSim(c.artist, qArtist, conv));
                break;
            default:
                as = TextNorm.artistSim(c.artist, qArtist, conv);
        }

        double ds = 0.5;
        c.durationMatch = false;
        if (durMs > 0 && c.durationMs > 0) {
            long d = Math.abs(c.durationMs - durMs);
            if (d > 20000) return -1;
            if (d <= 3000) {
                ds = 1;
                c.durationMatch = true;
            } else if (d <= 6000) ds = 0.6;
            else if (d <= 12000) ds = 0.3;
            else ds = 0;
        }
        // Search engines list the original recording before covers; use rank only as a tie-breaker.
        double rankBonus = c.rank == 0 ? 0.04 : (c.rank == 1 ? 0.02 : 0);
        return 0.5 * ts + 0.3 * as + 0.2 * ds + rankBonus;
    }

    private boolean accepted(Candidate c, String qTitle, String qArtist, long durMs, double score, boolean loose) {
        if (score < 0) return false;
        String qt = TextNorm.norm(qTitle, conv);
        double ts = Math.max(TextNorm.sim(TextNorm.norm(c.title, conv), qt),
                TextNorm.sim(TextNorm.norm(TextNorm.cleanTitle(c.title), conv), qt));
        int verdict = artistVerdict(c.artist, qArtist);
        if (!loose) {
            // Another artist's song of the same name ("Something New" by someone else) is never this one,
            // however well the title, the length or a single's album name agree.
            if (verdict == ARTIST_OTHER) return false;
            // Names in different scripts can't be compared: only the same title with the same length counts.
            if (verdict == ARTIST_CROSS) return ts >= 0.9 && c.durationMatch && durMs > 0;
        }
        double as = verdict == ARTIST_UNKNOWN ? 0.5 : TextNorm.artistSim(c.artist, qArtist, conv);
        if (ts >= 0.5 && score >= 0.55) return true;
        // Title written differently (romaji vs kanji, etc.): trust exact duration + artist + top rank.
        return c.durationMatch && durMs > 0 && c.rank <= 1 && as >= 0.6 && ts >= 0.2;
    }

    /** True when a match saved by an older version names a different artist than the one playing. */
    public boolean doubtful(String matchedArtist, String playingArtist) {
        int v = artistVerdict(matchedArtist, TextNorm.cleanArtist(playingArtist));
        return v == ARTIST_OTHER || v == ARTIST_CROSS;
    }

    /** Accepted candidates, best first. Also fills Candidate.score. */
    public List<Candidate> rank(List<Candidate> list, String qTitle, String qArtist, long durMs) {
        return rank(list, qTitle, qArtist, null, durMs);
    }

    public List<Candidate> rank(List<Candidate> list, String qTitle, String qArtist, String qAlbum, long durMs) {
        return rank(list, qTitle, qArtist, qAlbum, durMs, false);
    }

    /** One {@link TrackInfo#queries()} entry against the playing track. */
    public List<Candidate> rank(List<Candidate> list, String[] q, TrackInfo t) {
        return rank(list, q[0], q[1], t.album, t.durationMs, q.length > 2 && LOOSE.equals(q[2]));
    }

    /**
     * @param loose the artist is only a hint (a video channel's name, or the result is checked against our
     *              lyrics afterwards): a different artist lowers the score but does not rule a song out.
     */
    public List<Candidate> rank(List<Candidate> list, String qTitle, String qArtist, String qAlbum, long durMs,
                                boolean loose) {
        List<Candidate> out = new ArrayList<Candidate>();
        for (Candidate c : list) {
            double s = score(c, qTitle, qArtist, qAlbum, durMs);
            c.score = s;
            if (accepted(c, qTitle, qArtist, durMs, s, loose)) out.add(c);
        }
        sortByScore(out);
        return out;
    }

    public Candidate best(List<Candidate> list, String qTitle, String qArtist, long durMs) {
        return best(list, qTitle, qArtist, null, durMs);
    }

    public Candidate best(List<Candidate> list, String qTitle, String qArtist, String qAlbum, long durMs) {
        List<Candidate> r = rank(list, qTitle, qArtist, qAlbum, durMs);
        return r.isEmpty() ? null : r.get(0);
    }

    public Candidate best(List<Candidate> list, String[] q, TrackInfo t) {
        List<Candidate> r = rank(list, q, t);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Scores everything (for the manual picker) without filtering. */
    public void scoreAll(List<Candidate> list, String qTitle, String qArtist, long durMs) {
        for (Candidate c : list) c.score = score(c, qTitle, qArtist, durMs);
        sortByScore(list);
    }

    private static void sortByScore(List<Candidate> list) {
        Collections.sort(list, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Double.compare(b.score, a.score);
            }
        });
    }
}
