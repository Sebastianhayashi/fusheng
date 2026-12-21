package tw.colin.floatlyrics.core;

import java.io.IOException;
import java.util.List;

/** A place lyrics can come from. All methods block; call them off the main thread. */
public interface LyricSource {

    String id();

    String label();

    /** Automatic lookup for the playing track. null = nothing suitable found. */
    RawLyrics find(TrackInfo t, SongMatcher m) throws IOException;

    /** Free-text search for the manual picker. */
    List<Candidate> search(String query) throws IOException;

    /** Lyrics of one search result. null = that result has no synced lyrics. */
    RawLyrics fetch(Candidate c) throws IOException;
}
