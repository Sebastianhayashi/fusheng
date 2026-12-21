package tw.colin.floatlyrics.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Metadata of the track currently playing in some media app. */
public final class TrackInfo {
    public final String title;
    public final String artist;
    public final String album;
    public final long durationMs;
    public final String pkg;

    public TrackInfo(String title, String artist, String album, long durationMs, String pkg) {
        this.title = title == null ? "" : title.trim();
        this.artist = TextNorm.stripPlayContext(artist);   // "RADWIMPS・スマートシャッフル" → "RADWIMPS"
        this.album = album == null ? "" : album.trim();
        this.durationMs = durationMs > 0 ? durationMs : 0;
        this.pkg = pkg == null ? "" : pkg;
    }

    /** Identity of the song (independent of which app plays it). */
    public String key() {
        return title.toLowerCase(Locale.ROOT) + "\n" + artist.toLowerCase(Locale.ROOT);
    }

    public String hash() {
        return TextNorm.md5(key());
    }

    public String display() {
        return artist.isEmpty() ? title : title + " — " + artist;
    }

    /** A video app: the "artist" it reports is the uploading channel's name, often a label's. */
    public boolean videoApp() {
        return pkg.equals("com.google.android.youtube") || pkg.contains("bilibili")
                || pkg.contains("vanced") || pkg.contains("newpipe");
    }

    /**
     * Search variants {title, artist, ""} best first, de-duplicated (max 3). The third element is
     * {@link SongMatcher#LOOSE} when the artist is only a video channel's name.
     */
    public List<String[]> queries() {
        List<String[]> out = new ArrayList<String[]>();
        String a = TextNorm.cleanArtist(artist);
        String[] split = TextNorm.splitArtistTitle(title);      // "Artist - Title" (video titles)
        String quoted = TextNorm.extractQuoted(title);           // 歌手「曲名」MV
        boolean videoApp = videoApp();
        boolean splitFirst = split != null && (a.isEmpty() || videoApp
                || TextNorm.sim(TextNorm.norm(split[0], null), TextNorm.norm(a, null)) >= 0.6);
        if (splitFirst) add(out, split[1], TextNorm.cleanArtist(split[0]), false);
        if (quoted != null && videoApp) add(out, quoted, a, true);
        add(out, TextNorm.cleanTitle(title), a, videoApp);
        if (split != null && !splitFirst) add(out, split[1], TextNorm.cleanArtist(split[0]), false);
        if (quoted != null && !videoApp) add(out, quoted, a, false);
        return out.size() > 3 ? new ArrayList<String[]>(out.subList(0, 3)) : out;
    }

    private static void add(List<String[]> out, String t, String a, boolean loose) {
        if (t == null) return;
        t = t.trim();
        a = a == null ? "" : a.trim();
        if (t.isEmpty()) return;
        for (String[] q : out) if (q[0].equalsIgnoreCase(t) && q[1].equalsIgnoreCase(a)) return;
        out.add(new String[]{t, a, loose ? SongMatcher.LOOSE : ""});
    }
}
