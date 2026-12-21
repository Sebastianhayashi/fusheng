package tw.colin.floatlyrics.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;

/** Finds lyrics for a track (cache → sources), converts them and hands them back on the main thread. */
public final class LyricsRepository {

    public interface Poster {
        void post(Runnable r);
    }

    public interface Callback {
        void onResult(Result r);
    }

    public interface ListCallback {
        void onResult(List<Candidate> list, String error);
    }

    public static final class Options {
        public boolean neteaseFirst = true;
        /** Source tried first: netease / qq / kugou / lrclib (null = derived from neteaseFirst). */
        public String first;
        public boolean s2t = true;
        /** Romanised title → native title (iTunes), and look for existing translations on NetEase. */
        public boolean smartMatch = true;
        /** Machine translation when no human translation exists: off / google / ai. */
        public String mtMode = "google";
        public String aiBase = "";
        public String aiKey = "";
        public String aiModel = "";
        /** Japanese songs: fetch / generate romaji. */
        public boolean romaji = true;
    }

    /** Creates the machine translator for the current settings (null = off). Injectable for tests. */
    public interface TranslatorFactory {
        Translator create(Options o);
    }

    public static final class Result {
        public static final int FOUND = 1, NOT_FOUND = 2, INSTRUMENTAL = 3, ERROR = 4;
        public int status;
        public Lyrics lyrics;
        public String message = "";

        static Result of(int status, Lyrics l, String msg) {
            Result r = new Result();
            r.status = status;
            r.lyrics = l;
            r.message = msg == null ? "" : msg;
            return r;
        }
    }

    private static final long NEGATIVE_TTL_MS = 12L * 3600 * 1000;
    /**
     * "Not found" remembered by an older version is not believed (2 = 1.6.8: Japanese titles looked up
     * first; 3 = 1.7.1: lyrics without timing are used too).
     */
    private static final int NEGATIVE_VERSION = 3;
    /**
     * Version of the song matching that chose a saved result. Below 2 (before 1.7.1) a song of the same
     * name by another artist could be taken: such a saved match is checked once more (see recheck).
     */
    static final int MATCH_VERSION = 2;
    /** Lyrics without timing are looked up again after this long, in case a synced copy has appeared. */
    private static final long PLAIN_RETRY_MS = 7L * 24 * 3600 * 1000;
    private static final long TRANSLATION_RETRY_MS = 3L * 24 * 3600 * 1000;
    private static final int MAX_CACHE_FILES = 3000;

    private final File dir;
    private final Executor bg;
    private final Poster main;
    private final ChineseConverter conv;
    private final SongMatcher matcher;
    private final LyricSource lrclib;
    private final LyricSource netease;
    private LyricSource qq;
    private LyricSource kugou;
    private WordSource[] wordExtra = new WordSource[0];
    private final Executor enrichBg;
    private NativeTitleResolver resolver;
    private TranslationFinder finder;
    private TranslatorFactory translatorFactory = new TranslatorFactory() {
        @Override
        public Translator create(Options o) {
            if ("google".equals(o.mtMode)) return new GoogleTranslator("zh-TW");
            if ("ai".equals(o.mtMode)) return new OpenAiTranslator(o.aiBase, o.aiKey, o.aiModel);
            return null;
        }
    };

    public LyricsRepository(File dir, Executor bg, Executor enrichBg, Poster main, ChineseConverter conv,
                            LyricSource lrclib, LyricSource netease) {
        this.dir = dir;
        this.bg = bg;
        this.enrichBg = enrichBg;
        this.main = main;
        this.conv = conv;
        this.matcher = new SongMatcher(conv);
        this.lrclib = lrclib;
        this.netease = netease;
        this.resolver = new NativeTitleResolver(matcher);
        rebuildFinder();
    }

    /** Extra sources (QQ Music, Kugou). Either may be null. */
    /** Extra word-timing (逐字) sources that don't provide whole lyrics, e.g. Musixmatch. */
    public void setWordSources(WordSource... extra) {
        this.wordExtra = extra == null ? new WordSource[0] : extra;
    }

    public void setExtraSources(LyricSource qq, LyricSource kugou) {
        this.qq = qq;
        this.kugou = kugou;
        rebuildFinder();
    }

    private void rebuildFinder() {
        List<TranslationProvider> providers = new ArrayList<TranslationProvider>();
        if (netease instanceof TranslationProvider) providers.add((TranslationProvider) netease);
        if (qq instanceof TranslationProvider) providers.add((TranslationProvider) qq);
        finder = providers.isEmpty() ? null : new TranslationFinder(providers, resolver, matcher, conv);
    }

    /** All sources in the order to try: the preferred one first, then NetEase → QQ → Kugou → LRCLIB. */
    List<LyricSource> order(Options o) {
        String first = o.first != null ? o.first : (o.neteaseFirst ? "netease" : "lrclib");
        LyricSource[] defaults = {netease, qq, kugou, lrclib};
        List<LyricSource> out = new ArrayList<LyricSource>();
        for (LyricSource s : defaults) if (s != null && s.id().equals(first)) out.add(s);
        for (LyricSource s : defaults) if (s != null && !out.contains(s)) out.add(s);
        return out;
    }

    private LyricSource byId(String id) {
        LyricSource[] all = {netease, qq, kugou, lrclib};
        for (LyricSource s : all) if (s != null && s.id().equals(id)) return s;
        return netease;
    }

    public void setResolver(NativeTitleResolver r) {
        resolver = r;
        rebuildFinder();
    }

    public void setTranslationFinder(TranslationFinder f) {
        finder = f;
    }

    public void setTranslatorFactory(TranslatorFactory f) {
        translatorFactory = f;
    }

    public SongMatcher matcher() {
        return matcher;
    }

    // ---------------------------------------------------------------- async API

    public void load(final TrackInfo t, final Options o, final Callback cb) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final Result r = safeLoad(t, o);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(r);
                    }
                });
            }
        });
    }

    public void search(final String query, final TrackInfo t, final ListCallback cb) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final List<Candidate> all = new ArrayList<Candidate>();
                String err = null;
                List<LyricSource> sources = order(new Options());
                int failures = 0;
                for (LyricSource s : sources) {
                    try {
                        all.addAll(s.search(query));
                    } catch (Exception e) {
                        failures++;
                    }
                }
                if (failures == sources.size()) err = "網路連線失敗";
                if (t != null) matcher.scoreAll(all, TextNorm.cleanTitle(t.title), TextNorm.cleanArtist(t.artist), t.durationMs);
                final String error = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(all, error);
                    }
                });
            }
        });
    }

    public void select(final Candidate c, final TrackInfo t, final Options o, final Callback cb) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                Result r;
                try {
                    LyricSource s = byId(c.source);
                    RawLyrics raw = s.fetch(c);
                    if (raw == null) {
                        r = Result.of(Result.NOT_FOUND, null, "這個結果沒有歌詞，請選別的");
                    } else {
                        if (raw.plain) PlainLyrics.estimate(raw, t.durationMs);    // no timing: estimated
                        writeCache(t, raw, true);
                        r = build(raw, o, true);
                    }
                } catch (Exception e) {
                    r = Result.of(Result.ERROR, null, "網路連線失敗");
                }
                post(cb, r);
            }
        });
    }

    public void useManualLrc(final String lrc, final TrackInfo t, final Options o, final Callback cb) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                List<Lyrics.Line> lines = LrcParser.parse(lrc);
                Result r;
                RawLyrics raw = null;
                if (!lines.isEmpty() && LrcParser.isSynced(lines)) {
                    raw = RawLyrics.of("manual", lrc, "", t.title, t.artist);
                } else {
                    raw = PlainLyrics.raw("manual", lrc, "", "", t.title, t.artist);    // plain text: times estimated
                    if (raw != null) PlainLyrics.estimate(raw, t.durationMs);
                }
                if (raw == null) {
                    r = Result.of(Result.NOT_FOUND, null, "無法解析：請貼上 LRC 歌詞，或至少三行的歌詞文字");
                } else {
                    writeCache(t, raw, true);
                    r = build(raw, o, true);
                }
                post(cb, r);
            }
        });
    }

    public void forget(final TrackInfo t, final Runnable done) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                //noinspection ResultOfMethodCallIgnored
                file(t).delete();
                if (done != null) main.post(done);
            }
        });
    }

    public void clearAll(final Runnable done) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                File[] fs = dir.listFiles();
                if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
                    f.delete();
                if (done != null) main.post(done);
            }
        });
    }

    /**
     * Adds a Chinese translation to cached foreign-language lyrics that have none: first an existing
     * human translation from NetEase (see {@link TranslationFinder}), then machine translation.
     * Calls back with FOUND + the translated lyrics, or NOT_FOUND / ERROR with a message.
     */
    public void enrich(final TrackInfo t, final Options o, final boolean force, final Callback cb) {
        enrichBg.execute(new Runnable() {
            @Override
            public void run() {
                Result r;
                try {
                    r = enrichSync(t, o, force);
                } catch (RuntimeException e) {
                    r = Result.of(Result.ERROR, null, "翻譯時發生錯誤");
                }
                post(cb, r);
            }
        });
    }

    public interface TestCallback {
        void onResult(String translated, String error);
    }

    /** Translate one sample sentence with the current machine-translation settings (settings page). */
    public void testTranslator(final String sample, final Options o, final TestCallback cb) {
        enrichBg.execute(new Runnable() {
            @Override
            public void run() {
                String out = null, err = null;
                Translator tr = translatorFactory == null ? null : translatorFactory.create(o);
                if (tr == null) {
                    err = "目前設定為「不翻譯」";
                } else {
                    try {
                        List<String> r = tr.translate(java.util.Collections.singletonList(sample));
                        out = r.isEmpty() ? null : r.get(0);
                        if (out == null) err = "沒有收到翻譯結果";
                    } catch (IOException e) {
                        err = e.getMessage() == null ? "連線失敗" : e.getMessage();
                    } catch (RuntimeException e) {
                        err = "發生錯誤：" + e.getClass().getSimpleName();
                    }
                }
                final String fo = out, fe = err;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(fo, fe);
                    }
                });
            }
        });
    }

    /** Forget an added translation for this song and look again. */
    public void retranslate(final TrackInfo t, final Options o, final Callback cb) {
        enrichBg.execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LyricsRepository.this) {
                    JSONObject c = readCache(t);
                    if (c != null && c.optBoolean("found", false)) {
                        if (!c.optString("tsource", "").isEmpty()) {
                            c.remove("tlrc");
                            c.remove("tsource");
                        }
                        if (!c.optString("rsource", "").isEmpty()) {
                            c.remove("rlrc");
                            c.remove("rsource");
                        }
                        c.remove("tried");
                        c.remove("triedMode");
                        writeFile(file(t), c.toString());
                    }
                }
                Result r;
                try {
                    r = enrichSync(t, o, true);
                } catch (RuntimeException e) {
                    r = Result.of(Result.ERROR, null, "翻譯時發生錯誤");
                }
                post(cb, r);
            }
        });
    }

    /**
     * Version of the matching that puts a translation / romaji found elsewhere onto our lines.
     * 2: character level, copes with copies that break their lines differently (1.6.4).
     * 3: a translation spread over several of our lines is given whole to each of them again
     *    (1.6.5 split it at its spaces).
     */
    static final int TRANS_ALIGN_VERSION = 3;

    /** A translation / romaji found on another copy of the song (not shipped with ours, not machine-made). */
    static boolean foundElsewhere(String source) {
        return "netease".equals(source) || "qq".equals(source);
    }

    private static final long WORDS_RETRY_MS = 7L * 24 * 3600 * 1000;
    /** When a source could not be reached the search is repeated much sooner. */
    private static final long WORDS_RETRY_ERROR_MS = 30L * 60 * 1000;
    /** Bumped when the word search changes, so songs that found nothing before are searched again. */
    private static final int WORDS_VERSION = 3;
    /** Share of the lines that must get word timing before another copy of the song is trusted. */
    private static final double WORDS_NEED = 0.4;

    /**
     * Lyrics without word timing (逐字): look for it on the sources that have it — the very song
     * the lyrics came from first, then a search on NetEase, QQ Music, Kugou and Musixmatch — and
     * keep the first copy whose words fit our lines.
     */
    public void findWords(final TrackInfo t, final Options o, final Callback cb) {
        final String hash = t.hash();
        wordsWanted = hash;
        enrichBg.execute(new Runnable() {
            @Override
            public void run() {
                Result r;
                try {
                    // the song was skipped while this waited behind a translation: don't search for it now
                    r = hash.equals(wordsWanted) ? findWordsSync(t, o) : Result.of(Result.NOT_FOUND, null, "");
                } catch (RuntimeException e) {
                    r = Result.of(Result.NOT_FOUND, null, "");
                }
                post(cb, r);
            }
        });
    }

    private volatile String wordsWanted = "";

    /** FOUND = rebuilt lyrics with words. NOT_FOUND = none; the message is the per-source log (see WordLyrics.describe). */
    Result findWordsSync(TrackInfo t, Options o) {
        JSONObject cached;
        synchronized (this) {
            cached = readCache(t);
        }
        if (cached == null || !cached.optBoolean("found", false) || cached.optBoolean("instrumental", false)
                || !cached.optString("wlrc", "").isEmpty() || cached.optBoolean("est", false)) {
            return Result.of(Result.NOT_FOUND, null, "");   // estimated line times: word timing would not fit them
        }
        long tried = cached.optLong("wtried", 0);
        long retry = cached.optBoolean("werr", false) ? WORDS_RETRY_ERROR_MS : WORDS_RETRY_MS;
        if (tried > 0 && cached.optInt("wv", 1) >= WORDS_VERSION && System.currentTimeMillis() - tried < retry) {
            return Result.of(Result.NOT_FOUND, null, cached.optString("wlog", ""));
        }
        List<Lyrics.Line> base = LrcParser.parse(cached.optString("lrc", ""));
        if (base.isEmpty()) return Result.of(Result.NOT_FOUND, null, "");
        WordSearch ws = findWordsFor(base, cached.optString("title", ""), cached.optString("artist", ""), t,
                cached.optString("source", ""), cached.optString("sid", ""));
        if (ws.qrc.isEmpty() && ws.offline) return Result.of(Result.NOT_FOUND, null, ws.log);   // try again next time
        RawLyrics raw;
        boolean manual;
        synchronized (this) {
            JSONObject c = readCache(t);
            if (c == null || !c.optBoolean("found", false)) return Result.of(Result.NOT_FOUND, null, "");
            try {
                c.put("wtried", System.currentTimeMillis());
                c.put("wv", WORDS_VERSION);
                c.put("wlog", ws.log);
                c.put("werr", ws.qrc.isEmpty() && ws.failed);
                if (!ws.qrc.isEmpty()) {
                    c.put("wlrc", ws.qrc);
                    c.put("wsrc", ws.source);
                }
            } catch (JSONException ignored) {
            }
            writeFile(file(t), c.toString());
            if (ws.qrc.isEmpty()) return Result.of(Result.NOT_FOUND, null, ws.log);
            raw = rawOf(c);
            manual = c.optBoolean("manual", false);
        }
        return build(raw, o, manual);
    }

    /** Outcome of a word-timing search. */
    static final class WordSearch {
        String qrc = "", source = "", log = "";
        boolean failed;    // at least one source could not be reached
        boolean offline;   // none could
    }

    /**
     * Searches the word sources. Each source ends up as one entry of the log:
     * ok:n/m (used; n of m lines) · none (song found, no word timing) · nosong · diff:n/m (the
     * words did not fit our lines) · err:reason.
     */
    WordSearch findWordsFor(List<Lyrics.Line> base, String title, String artist, TrackInfo t,
                            String lyricSource, String sid) {
        WordSearch out = new WordSearch();
        int singable = WordLyrics.singable(base, conv);
        int need = Math.max(3, (int) Math.ceil(singable * WORDS_NEED));
        // the matched song's own title first (original script), then what the player shows
        List<String[]> matched = new ArrayList<String[]>();
        addQuery(matched, title, artist);
        if (t != null) addQuery(matched, t.title, t.artist);
        List<String[]> shown = new ArrayList<String[]>();
        if (t != null) addQuery(shown, t.title, t.artist);
        addQuery(shown, title, artist);
        long durMs = t == null ? 0 : t.durationMs;

        List<WordSource> sources = new ArrayList<WordSource>();
        for (Object s : new Object[]{netease, qq, kugou}) if (s instanceof WordSource) sources.add((WordSource) s);
        for (WordSource s : wordExtra) if (s != null) sources.add(s);
        StringBuilder log = new StringBuilder();
        int answered = 0, errors = 0;
        for (WordSource ws : sources) {
            String error = null;
            boolean anySong = false, anyWords = false;
            int best = 0;
            List<String> seen = new ArrayList<String>();
            List<Candidate> todo = new ArrayList<Candidate>();
            if (ws.id().equals(lyricSource) && sid != null && !sid.isEmpty()) {
                todo.add(fromSid(lyricSource, sid));          // the very song our lyrics came from
            }
            // Musixmatch is Spotify's lyric provider: there the player's own title is the better key
            List<String[]> queries = ws instanceof MusixmatchSource ? shown : matched;
            int q = 0;
            boolean hit = false;      // a search found the song: no need for the other spelling of the title
            while (out.qrc.isEmpty()) {
                if (todo.isEmpty()) {
                    if (hit || q >= queries.size()) break;
                    String[] query = queries.get(q++);
                    try {
                        // loose: whatever is found is checked against our lyrics anyway (coverage)
                        List<Candidate> ranked = matcher.rank(searchWords(ws, query[0], query[1], durMs),
                                query[0], query[1], "", durMs, true);
                        for (int k = 0; k < ranked.size() && k < 3; k++) todo.add(ranked.get(k));
                        hit = !ranked.isEmpty();
                    } catch (IOException e) {
                        error = shortError(e);
                        break;
                    }
                    continue;
                }
                Candidate c = todo.remove(0);
                String key = c.id + "|" + c.numId;
                if (seen.contains(key)) continue;
                seen.add(key);
                anySong = true;
                String qrc;
                try {
                    qrc = ws.fetchWords(c);
                } catch (IOException e) {
                    error = shortError(e);
                    continue;
                }
                if (qrc == null || qrc.isEmpty()) continue;
                anyWords = true;
                int n = WordLyrics.coverage(base, WordLyrics.parseQrc(qrc), conv);
                if (n > best) best = n;
                if (n >= need) {
                    out.qrc = qrc;
                    out.source = ws.id();
                }
            }
            String status;
            if (!out.qrc.isEmpty()) status = "ok:" + best + "/" + singable;
            else if (error != null) status = "err:" + error;
            else if (anyWords) status = "diff:" + best + "/" + singable;
            else if (anySong) status = "none";
            else status = "nosong";
            if (error != null && out.qrc.isEmpty()) errors++;
            else answered++;
            if (log.length() > 0) log.append(';');
            log.append(ws.id()).append('=').append(status);
            if (!out.qrc.isEmpty()) break;
        }
        out.log = log.toString();
        out.failed = errors > 0;
        out.offline = errors > 0 && answered == 0;
        return out;
    }

    private void addQuery(List<String[]> list, String title, String artist) {
        String qt = TextNorm.cleanTitle(title == null ? "" : title);
        String qa = TextNorm.cleanArtist(artist == null ? "" : artist);
        if (qt.isEmpty()) return;
        String k = TextNorm.norm(qt, conv) + "|" + TextNorm.norm(qa, conv);
        for (String[] e : list) if (e[2].equals(k)) return;
        list.add(new String[]{qt, qa, k});
    }

    /** A search in each source's own keyword style. */
    private List<Candidate> searchWords(WordSource ws, String title, String artist, long durMs) throws IOException {
        List<String> arts = TextNorm.splitArtists(artist);
        String first = arts.isEmpty() ? artist : arts.get(0);
        if (ws instanceof MusixmatchSource) return ((MusixmatchSource) ws).search(title, first, durMs);
        String kg = first.isEmpty() ? title : first + " - " + title;
        if (ws instanceof KugouSource) return ((KugouSource) ws).search(kg, durMs);
        if (ws == kugou) return ws.search(kg);
        return ws.search((title + " " + first).trim());
    }

    /** The candidate behind a cached "sid" (see RawLyrics.sid). */
    static Candidate fromSid(String source, String sid) {
        Candidate c = new Candidate();
        c.source = source;
        c.id = sid;
        if ("qq".equals(source)) {
            int bar = sid.indexOf('|');
            if (bar >= 0) {
                c.id = sid.substring(0, bar);
                c.numId = sid.substring(bar + 1);
            }
        }
        return c;
    }

    private static String shortError(IOException e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        m = m.replace(';', ',').replace('=', ' ').replace('\n', ' ').trim();
        return m.length() > 48 ? m.substring(0, 48) : m;
    }

    Result enrichSync(TrackInfo t, Options o, boolean force) {
        JSONObject cached;
        synchronized (this) {
            cached = readCache(t);
        }
        if (cached == null || !cached.optBoolean("found", false) || cached.optBoolean("instrumental", false)) {
            return Result.of(Result.NOT_FOUND, null, "");
        }
        RawLyrics raw = rawOf(cached);
        boolean manual = cached.optBoolean("manual", false);

        List<Lyrics.Line> base = LrcParser.parse(raw.lrc);
        if (base.isEmpty()) return Result.of(Result.NOT_FOUND, null, "");
        int kana = 0;
        for (Lyrics.Line l : base) kana += TextNorm.kanaCount(l.text);
        boolean needTrans = TextNorm.isForeignLyrics(base) && raw.tlrc.trim().isEmpty();
        boolean needRoma = o.romaji && kana >= 6 && raw.rlrc.trim().isEmpty();
        boolean hasSomething = !raw.tlrc.trim().isEmpty() || !raw.rlrc.trim().isEmpty();
        // a translation / romaji found elsewhere by an older version is matched to our lines once more
        boolean old = raw.talign < TRANS_ALIGN_VERSION && o.smartMatch && finder != null;
        boolean redoTrans = old && foundElsewhere(raw.tsource), redoRoma = old && foundElsewhere(raw.rsource);
        if (!needTrans && !needRoma && !redoTrans && !redoRoma) {
            return hasSomething ? build(raw, o, manual) : Result.of(Result.NOT_FOUND, null, "");
        }

        String mode = (o.mtMode == null ? "off" : o.mtMode) + (o.romaji ? "+r" : "");
        long tried = cached.optLong("tried", 0);
        if (!force && !redoTrans && !redoRoma && tried > 0 && System.currentTimeMillis() - tried < TRANSLATION_RETRY_MS
                && mode.equals(cached.optString("triedMode", ""))) {
            return hasSomething ? build(raw, o, manual) : Result.of(Result.NOT_FOUND, null, missing(needTrans, needRoma));
        }

        String tlrc = null, tsource = "", rlrc = null, rsource = "", error = null;
        boolean wantTrans = needTrans || redoTrans, wantRoma = needRoma || redoRoma, searched = false;
        if (o.smartMatch && finder != null && (wantTrans || wantRoma)) {
            try {
                // estimated line times: the other copy is matched to them by the text alone
                TranslationFinder.Found f = raw.estimated ? finder.find(t, base, wantTrans, wantRoma, false)
                        : finder.find(t, base, wantTrans, wantRoma);
                searched = true;
                if (f != null) {
                    String from = f.source == null || f.source.isEmpty() ? "netease" : f.source;
                    if (wantTrans && f.tlrc != null) {
                        tlrc = f.tlrc;
                        tsource = from;
                    }
                    if (wantRoma && f.rlrc != null) {
                        rlrc = f.rlrc;
                        rsource = from;
                    }
                }
            } catch (IOException e) {
                error = "網路連線失敗";
            }
        }
        Translator tr = ((needTrans && tlrc == null) || (needRoma && rlrc == null)) && translatorFactory != null
                ? translatorFactory.create(o) : null;
        if (tr != null && needTrans && tlrc == null) {
            try {
                tlrc = machineTranslate(tr, base);
                if (tlrc != null) tsource = tr.id();
                else error = "機器翻譯沒有回傳結果";
            } catch (IOException e) {
                error = "機器翻譯失敗：" + (e.getMessage() == null ? "連線錯誤" : e.getMessage());
            }
        }
        if (tr != null && needRoma && rlrc == null) {
            try {
                rlrc = machineRomanize(tr, base);
                if (rlrc != null) rsource = tr.id();
                else if (error == null) error = "羅馬音沒有回傳結果";
            } catch (IOException e) {
                if (error == null) error = "羅馬音產生失敗：" + (e.getMessage() == null ? "連線錯誤" : e.getMessage());
            }
        }

        synchronized (this) {
            JSONObject c = readCache(t);
            if (c != null && c.optBoolean("found", false)) {
                try {
                    if (tlrc != null) {
                        c.put("tlrc", tlrc);
                        c.put("tsource", tsource);
                    }
                    if (rlrc != null) {
                        c.put("rlrc", rlrc);
                        c.put("rsource", rsource);
                    }
                    if (searched) c.put("ta", TRANS_ALIGN_VERSION);
                    if (error == null) {                      // don't remember failures caused by the network
                        c.put("tried", System.currentTimeMillis());
                        c.put("triedMode", mode);
                    }
                    writeFile(file(t), c.toString());
                } catch (JSONException ignored) {
                }
            }
        }
        if (tlrc != null) {
            raw.tlrc = tlrc;
            raw.tsource = tsource;
        }
        if (rlrc != null) {
            raw.rlrc = rlrc;
            raw.rsource = rsource;
        }
        if (searched) raw.talign = TRANS_ALIGN_VERSION;
        if (tlrc == null && rlrc == null) {
            if (hasSomething) return build(raw, o, manual);
            return Result.of(error != null ? Result.ERROR : Result.NOT_FOUND, null,
                    error != null ? error : missing(needTrans, needRoma));
        }
        return build(raw, o, manual);
    }

    private static String missing(boolean trans, boolean roma) {
        if (trans && roma) return "沒有找到翻譯和羅馬音";
        return trans ? "沒有找到翻譯" : "沒有找到羅馬音";
    }

    /** Romanises unique Japanese lines once, returns a romaji LRC with the lyrics' own time tags. */
    static String machineRomanize(Translator tr, List<Lyrics.Line> base) throws IOException {
        List<String> src = new ArrayList<String>();
        java.util.HashMap<String, Integer> index = new java.util.HashMap<String, Integer>();
        for (Lyrics.Line l : base) {
            String s = l.text.trim();
            if (s.isEmpty() || !TextNorm.hasJapaneseScript(s) || index.containsKey(s)) continue;
            index.put(s, src.size());
            src.add(s);
        }
        if (src.isEmpty()) return null;
        List<String> out = tr.romanize(src);
        List<Lyrics.Line> copy = LrcParser.copyWithoutTranslations(base);
        int n = 0;
        for (Lyrics.Line l : copy) {
            Integer k = index.get(l.text.trim());
            if (k == null || k >= out.size()) continue;
            String v = out.get(k);
            if (v == null || v.trim().isEmpty()) continue;
            l.roma = v.trim();
            n++;
        }
        return n == 0 ? null : LrcParser.buildRomajiLrc(copy);
    }

    /** Translates unique foreign lines once, returns a translation LRC with the lyrics' own time tags. */
    static String machineTranslate(Translator tr, List<Lyrics.Line> base) throws IOException {
        List<String> src = new ArrayList<String>();
        java.util.HashMap<String, Integer> index = new java.util.HashMap<String, Integer>();
        for (Lyrics.Line l : base) {
            String s = l.text.trim();
            if (s.isEmpty() || TextNorm.isChineseLine(s) || index.containsKey(s)) continue;
            index.put(s, src.size());
            src.add(s);
        }
        if (src.isEmpty()) return null;
        List<String> out = tr.translate(src);
        List<Lyrics.Line> copy = LrcParser.copyWithoutTranslations(base);
        int n = 0;
        for (Lyrics.Line l : copy) {
            Integer k = index.get(l.text.trim());
            if (k == null || k >= out.size()) continue;
            String v = out.get(k);
            if (v == null || v.trim().isEmpty() || v.trim().equals(l.text.trim())) continue;
            l.trans = v.trim();
            n++;
        }
        return n == 0 ? null : LrcParser.buildTranslationLrc(copy);
    }

    /** Warm up the S→T dictionary off the main thread. */
    public void preload() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                conv.ensureLoaded();
            }
        });
    }

    private void post(final Callback cb, final Result r) {
        main.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(r);
            }
        });
    }

    // ---------------------------------------------------------------- sync core (bg thread)

    Result safeLoad(TrackInfo t, Options o) {
        try {
            return loadSync(t, o);
        } catch (RuntimeException e) {
            return Result.of(Result.ERROR, null, "發生錯誤：" + e.getClass().getSimpleName());
        }
    }

    /** Lyrics already saved for this song (no network), or null. Cheap enough to call when the track changes. */
    public Result cached(TrackInfo t, Options o) {
        try {
            JSONObject c = readCache(t);
            if (c == null || !c.optBoolean("found", false)) return null;
            if (c.optBoolean("instrumental", false) && !c.optBoolean("manual", false) && c.optInt("v", 1) < 2) return null;
            if (recheck(c, t) != KEEP) return null;      // loadSync looks again (and may still use it)
            Result r = build(rawOf(c), o, c.optBoolean("manual", false));
            return r.status == Result.FOUND || r.status == Result.INSTRUMENTAL ? r : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // What to do with a saved result (see recheck).
    static final int KEEP = 0, RETRY_PLAIN = 1, DOUBTFUL = 2, WRONG_ARTIST = 3;

    /**
     * KEEP: use it. RETRY_PLAIN: lyrics without timing that are due for another search (kept when
     * nothing better turns up). DOUBTFUL: chosen by an older version, the artist written in another
     * script (米津玄師 for "Kenshi Yonezu" is fine, 马思唯 for "the Po" is not) — searched again, kept
     * only when the search can't be done. WRONG_ARTIST: an older version's match whose artist is clearly
     * someone else — searched again, never shown.
     */
    int recheck(JSONObject c, TrackInfo t) {
        if (c.optBoolean("manual", false) || c.optBoolean("instrumental", false)) return KEEP;
        if (c.optInt("mv", 1) < MATCH_VERSION && !t.videoApp()) {
            int v = matcher.artistVerdict(c.optString("artist", ""), TextNorm.cleanArtist(t.artist));
            if (v == SongMatcher.ARTIST_OTHER) return WRONG_ARTIST;
            if (v == SongMatcher.ARTIST_CROSS) return DOUBTFUL;
        }
        if (c.optBoolean("est", false)) {
            long age = System.currentTimeMillis() - c.optLong("time", 0);
            if (age < 0 || age >= PLAIN_RETRY_MS) return RETRY_PLAIN;
        }
        return KEEP;
    }

    public Result loadSync(TrackInfo t, Options o) {
        JSONObject cached = readCache(t);
        JSONObject again = null;            // a saved result that is looked up once more (see recheck)
        int verdict = KEEP;
        if (cached != null) {
            boolean staleInstrumental = cached.optBoolean("instrumental", false)
                    && !cached.optBoolean("manual", false) && cached.optInt("v", 1) < 2;
            if (cached.optBoolean("found", false) && !staleInstrumental) {
                verdict = recheck(cached, t);
                if (verdict == KEEP) return build(rawOf(cached), o, cached.optBoolean("manual", false));
                again = cached;
            } else {
                long age = System.currentTimeMillis() - cached.optLong("time", 0);
                if (!staleInstrumental && cached.optInt("nv", 1) >= NEGATIVE_VERSION && age >= 0 && age < NEGATIVE_TTL_MS) {
                    return Result.of(Result.NOT_FOUND, null, "找不到歌詞");
                }
            }
        }

        List<LyricSource> order = order(o);
        // An English / romanised display title (Spotify, Apple Music outside Japan: "We'll Be Alright"
        // for 大丈夫): the original-script name is looked up first and searched before the shown one.
        List<TrackInfo> names = new ArrayList<TrackInfo>(2);
        boolean unresolved = false;
        if (o.smartMatch && resolver != null && NativeTitleResolver.worthResolving(t)) {
            try {
                NativeTitleResolver.Result nt = resolver.resolve(t);
                if (nt != null) names.add(new TrackInfo(nt.title, nt.artist, "", t.durationMs, t.pkg));
            } catch (IOException e) {
                unresolved = true;              // iTunes unreachable: the shown name is still searched
            } catch (RuntimeException ignored) {
            }
        }
        names.add(t);
        int ok = 0, failed = 0;
        // "Instrumental" is only believed when no source has real lyrics: an English display title
        // (Spotify) often matches some unrelated instrumental track of the same name.
        RawLyrics instrumental = null;
        // Lyrics without timing are only used when no source has a synced copy of the song.
        RawLyrics plain = null;
        for (TrackInfo q : names) {
            for (LyricSource s : order) {
                try {
                    RawLyrics raw = s.find(q, matcher);
                    ok++;
                    if (raw != null) {
                        if (raw.plain) {
                            if (plain == null) plain = raw;
                            continue;
                        }
                        Result r = build(raw, o, false);
                        if (r.status == Result.FOUND) {
                            // the doubted match found again (its translation and word timing are kept)
                            if (again != null && verdict != RETRY_PLAIN && sameSong(again, raw)) {
                                return keepAgain(t, again, o);
                            }
                            writeCache(t, raw, false);
                            return r;
                        }
                        if (r.status == Result.INSTRUMENTAL && instrumental == null) instrumental = raw;
                    }
                } catch (IOException e) {
                    failed++;                   // this source is unreachable; the others still count
                } catch (RuntimeException e) {
                    ok++;                       // malformed data from one source must not block the others
                }
            }
        }
        boolean networkError = ok == 0 && failed > 0;
        if (networkError) {
            // could not look again: a saved result is better than nothing, unless it is someone else's song
            if (again != null && verdict != WRONG_ARTIST) return build(rawOf(again), o, false);
            return Result.of(Result.ERROR, null, "網路連線失敗，稍後會再試");
        }
        // still no synced copy: the saved lyrics without timing stay (with the translation they have by now)
        if (again != null && verdict == RETRY_PLAIN) return keepAgain(t, again, o);
        if (plain != null) {
            PlainLyrics.estimate(plain, t.durationMs);
            writeCache(t, plain, false);
            return build(plain, o, false);
        }
        if (instrumental != null) {
            if (failed > 0) return build(instrumental, o, false);   // a source was down: do not remember it
            writeCache(t, instrumental, false);
            return build(instrumental, o, false);
        }
        // a source that may have had it was down, or the original-script name could not be looked up
        // (how such a match was found): don't throw a possibly right match away
        if (again != null && verdict == DOUBTFUL && (failed > 0 || unresolved)) return build(rawOf(again), o, false);
        if (!unresolved) writeNegative(t);     // without the Japanese name it is worth another try next time
        return Result.of(Result.NOT_FOUND, null, "找不到歌詞");
    }

    /** Same source, title and artist: the saved result is the song the search just found again. */
    private static boolean sameSong(JSONObject saved, RawLyrics found) {
        return saved.optString("source", "").equals(found.source)
                && saved.optString("title", "").equals(found.title)
                && saved.optString("artist", "").equals(found.artist);
    }

    /** Keeps a saved result after looking again: marked as checked by this version, its clock restarted. */
    private Result keepAgain(TrackInfo t, JSONObject saved, Options o) {
        synchronized (this) {
            JSONObject c = readCache(t);
            if (c != null && c.optBoolean("found", false)) {
                try {
                    c.put("mv", MATCH_VERSION);
                    c.put("time", System.currentTimeMillis());
                    writeFile(file(t), c.toString());
                    saved = c;
                } catch (JSONException ignored) {
                }
            }
        }
        return build(rawOf(saved), o, saved.optBoolean("manual", false));
    }

    Result build(RawLyrics raw, Options o, boolean manual) {
        if (raw.instrumental) {
            Lyrics l = Lyrics.instrumental(raw.source);
            l.matchTitle = raw.title;
            l.matchArtist = raw.artist;
            return Result.of(Result.INSTRUMENTAL, l, "純音樂");
        }
        if (raw.plain) PlainLyrics.estimate(raw, 0);       // not expected: the callers estimate with the song's length
        List<Lyrics.Line> lines = LrcParser.parse(raw.lrc);
        if (lines.isEmpty() || !LrcParser.isSynced(lines)) return Result.of(Result.NOT_FOUND, null, "找不到歌詞");
        if (raw.tlrc != null && !raw.tlrc.isEmpty()) LrcParser.mergeTranslation(lines, LrcParser.parse(raw.tlrc));
        if (raw.rlrc != null && !raw.rlrc.isEmpty()) LrcParser.mergeRomaji(lines, LrcParser.parse(raw.rlrc));
        LrcParser.tidySharedLines(lines);
        if (raw.wlrc != null && !raw.wlrc.isEmpty()) WordLyrics.attach(lines, WordLyrics.parseQrc(raw.wlrc), conv);

        Lyrics ly = new Lyrics(lines);
        ly.wordSource = ly.hasWords() ? (raw.wsource == null ? "" : raw.wsource) : "";
        ly.wordLog = raw.wlog == null ? "" : raw.wlog;
        ly.source = raw.source;
        ly.matchTitle = raw.title;
        ly.matchArtist = raw.artist;
        ly.manual = manual;
        ly.estimated = raw.estimated;
        ly.transSource = raw.tsource == null ? "" : raw.tsource;
        ly.romaSource = raw.rsource == null ? "" : raw.rsource;
        ly.needsRealign = raw.talign < TRANS_ALIGN_VERSION
                && (foundElsewhere(ly.transSource) || foundElsewhere(ly.romaSource));
        ly.foreign = TextNorm.isForeignLyrics(lines);
        boolean machine = "google".equals(ly.transSource) || "ai".equals(ly.transSource);
        int kana = 0;
        for (Lyrics.Line l : lines) kana += TextNorm.kanaCount(l.text);
        ly.japanese = kana >= 6;

        if (o.s2t) {
            for (Lyrics.Line l : lines) {
                if (!ly.japanese) l.text = conv.convert(l.text);
                if (l.trans != null && !machine) l.trans = conv.convert(l.trans);
            }
        }
        return Result.of(Result.FOUND, ly, "");
    }

    // ---------------------------------------------------------------- cache

    File file(TrackInfo t) {
        return new File(dir, t.hash() + ".json");
    }

    private synchronized JSONObject readCache(TrackInfo t) {
        File f = file(t);
        if (!f.isFile()) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new JSONObject(new String(bos.toByteArray(), "UTF-8"));
        } catch (IOException e) {
            return null;
        } catch (JSONException e) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    /** A cached entry as RawLyrics. */
    static RawLyrics rawOf(JSONObject c) {
        RawLyrics raw = RawLyrics.of(c.optString("source", ""), c.optString("lrc", ""), c.optString("tlrc", ""),
                c.optString("title", ""), c.optString("artist", ""));
        raw.instrumental = c.optBoolean("instrumental", false);
        raw.tsource = c.optString("tsource", "");
        raw.rlrc = c.optString("rlrc", "");
        raw.rsource = c.optString("rsource", "");
        raw.wlrc = c.optString("wlrc", "");
        raw.wsource = c.optString("wsrc", "");
        raw.wlog = c.optString("wlog", "");
        raw.sid = c.optString("sid", "");
        raw.talign = c.optInt("ta", 1);
        raw.estimated = c.optBoolean("est", false);
        return raw;
    }

    private synchronized void writeCache(TrackInfo t, RawLyrics raw, boolean manual) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 2);
            o.put("found", true);
            o.put("source", raw.source);
            o.put("lrc", raw.lrc);
            o.put("tlrc", raw.tlrc);
            o.put("title", raw.title);
            o.put("artist", raw.artist);
            o.put("instrumental", raw.instrumental);
            o.put("tsource", raw.tsource == null ? "" : raw.tsource);
            o.put("rlrc", raw.rlrc == null ? "" : raw.rlrc);
            o.put("rsource", raw.rsource == null ? "" : raw.rsource);
            if (raw.wlrc != null && !raw.wlrc.isEmpty()) {
                o.put("wlrc", raw.wlrc);
                o.put("wsrc", raw.wsource == null || raw.wsource.isEmpty() ? raw.source : raw.wsource);
            }
            if (raw.sid != null && !raw.sid.isEmpty()) o.put("sid", raw.sid);
            if (raw.estimated) o.put("est", true);
            o.put("mv", MATCH_VERSION);
            o.put("manual", manual);
            o.put("time", System.currentTimeMillis());
            writeFile(file(t), o.toString());
        } catch (JSONException ignored) {
        }
    }

    private synchronized void writeNegative(TrackInfo t) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("nv", NEGATIVE_VERSION);
            o.put("found", false);
            o.put("time", System.currentTimeMillis());
            writeFile(file(t), o.toString());
        } catch (JSONException ignored) {
        }
    }

    private void writeFile(File f, String content) {
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File tmp = new File(dir, f.getName() + ".tmp");
        OutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(content.getBytes("UTF-8"));
            out.close();
            out = null;
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(f);
            }
        } catch (IOException ignored) {
        } finally {
            closeQuietly(out);
        }
        trimCache();
    }

    private void trimCache() {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= MAX_CACHE_FILES) return;
        Arrays.sort(fs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (int i = 0; i < fs.length - MAX_CACHE_FILES + 200 && i < fs.length; i++) {
            //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) try {
            c.close();
        } catch (IOException ignored) {
        }
    }
}
