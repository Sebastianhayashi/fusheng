package tw.colin.floatlyrics.core;

import java.io.IOException;
import java.util.List;

/** Machine translation of lyric lines into Traditional Chinese (Taiwan). Blocking. */
public interface Translator {

    /** "google" / "ai" — stored with the cached translation. */
    String id();

    /** One output per input line (same order); an element may be null if that line failed. */
    List<String> translate(List<String> lines) throws IOException;

    /** Japanese lines → romaji (Hepburn, lower case), one output per input line. */
    List<String> romanize(List<String> lines) throws IOException;
}
