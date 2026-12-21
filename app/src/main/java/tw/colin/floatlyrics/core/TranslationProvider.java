package tw.colin.floatlyrics.core;

import java.io.IOException;
import java.util.List;

/** A source that can also be searched for human translations / romaji of lyrics we already have. */
public interface TranslationProvider {

    String id();

    /** Title / artist search. */
    List<Candidate> search(String query) throws IOException;

    /** Search by a line of the lyrics; empty when the source cannot do that. */
    List<Candidate> searchLyrics(String lyricLine) throws IOException;

    /** Lyrics (with tlrc / rlrc when available) of one search result, or null. */
    RawLyrics fetch(Candidate c) throws IOException;
}
