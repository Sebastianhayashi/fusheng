package tw.colin.floatlyrics.core;

/** One search result from a lyric source. */
public final class Candidate {
    public String source = "";      // "netease" / "lrclib"
    public String id = "";
    public String numId = "";       // QQ Music numeric song id (word-timed lyrics need it)
    public String title = "";
    public String artist = "";
    public String album = "";
    public long durationMs;
    public int rank;                // position in the source's result list
    public String synced;           // LRCLIB returns the lyrics inline
    public String plain;            // … and the unsynced text, when that is all it has
    public boolean instrumental;
    public double score;
    public boolean durationMatch;
}
