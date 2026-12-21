package tw.colin.floatlyrics.core;

/** Unparsed lyrics as delivered by a source (what gets cached on disk). */
public final class RawLyrics {
    public String source = "";
    public String lrc = "";
    public String tlrc = "";
    public String title = "";
    public String artist = "";
    public boolean instrumental;
    /** Where tlrc came from when it was added afterwards: netease / google / ai ("" = came with the lyrics). */
    public String tsource = "";
    /** Romanised LRC (Japanese), same time tags as lrc. */
    public String rlrc = "";
    public String rsource = "";
    /** Word-timed lyrics (QRC syntax, see WordLyrics); "" = none. */
    public String wlrc = "";
    /** Which source the word timing is from ("" = the lyrics' own source). */
    public String wsource = "";
    /** Per-source outcome of the last word-timing search (see WordLyrics.describe). */
    public String wlog = "";
    /** Version of the matching that put a found translation / romaji on these lines (see LyricsRepository). */
    public int talign;
    /** The source's id of the song (NetEase id · QQ "mid|numeric id" · Kugou "id|accesskey"), "" = unknown. */
    public String sid = "";
    /** lrc has no usable timing (plain text): it gets estimated times before use (see PlainLyrics). */
    public boolean plain;
    /** The times in lrc were estimated from the song's length (the source had none). */
    public boolean estimated;

    public static RawLyrics of(String source, String lrc, String tlrc, String title, String artist) {
        RawLyrics r = new RawLyrics();
        r.source = source;
        r.lrc = lrc == null ? "" : lrc;
        r.tlrc = tlrc == null ? "" : tlrc;
        r.title = title == null ? "" : title;
        r.artist = artist == null ? "" : artist;
        return r;
    }

    public static RawLyrics instrumental(String source, String title, String artist) {
        RawLyrics r = of(source, "", "", title, artist);
        r.instrumental = true;
        return r;
    }
}
