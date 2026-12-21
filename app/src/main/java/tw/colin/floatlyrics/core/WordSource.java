package tw.colin.floatlyrics.core;

import java.io.IOException;
import java.util.List;

/** A source that also has word-timed (逐字) lyrics. */
public interface WordSource {
    String id();

    List<Candidate> search(String query) throws IOException;

    /** Word-timed lyrics of the candidate in QRC syntax (see WordLyrics), or "" when it has none. */
    String fetchWords(Candidate c) throws IOException;
}
