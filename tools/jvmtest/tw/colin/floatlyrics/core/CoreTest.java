package tw.colin.floatlyrics.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/** Plain-JVM tests for the platform-independent core (all sample text is invented). */
public final class CoreTest {

    private static int passed, failed;

    private static void check(boolean ok, String name) {
        if (ok) passed++;
        else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }

    private static void eq(Object exp, Object act, String name) {
        boolean ok = exp == null ? act == null : exp.equals(act);
        if (!ok) System.out.println("  expected <" + exp + "> got <" + act + ">");
        check(ok, name);
    }

    static ChineseConverter conv(final String assetPath) {
        return new ChineseConverter(new ChineseConverter.Opener() {
            @Override
            public InputStream open() throws IOException {
                return new FileInputStream(assetPath);
            }
        });
    }

    public static void main(String[] args) throws Exception {
        String asset = args[0];
        ChineseConverter cc = conv(asset);

        // ---------------- LRC parsing
        String lrc = "﻿[ti:測試]\r\n[ar:某人]\r\n[offset:+500]\r\n"
                + "[00:01.00]第一行測試\r\n"
                + "[00:05.50][01:05.50]重複的副歌測試\r\n"
                + "[00:03:25]冒號格式\n"
                + "[00:09.123]<00:09.123>逐<00:09.500>字<00:10.000>標籤\n"
                + "[00:12.00]\n"
                + "[00:15.00]Original line\n[00:15.00]翻譯行\n"
                + "{\"t\":0,\"c\":[{\"tx\":\"作詞: \"},{\"tx\":\"某某\"}]}\n"
                + "not a lyric line\n[bad:tag]text\n";
        List<Lyrics.Line> lines = LrcParser.parse(lrc);
        eq(8, lines.size(), "parse count");
        eq(0L, lines.get(0).time, "json credit at 0");
        eq("作詞: 某某", lines.get(0).text, "json credit text");
        eq(500L, lines.get(1).time, "offset applied (1000-500)");
        eq("第一行測試", lines.get(1).text, "first line text");
        eq(2750L, lines.get(2).time, "mm:ss:xx format with offset");
        eq(5000L, lines.get(3).time, "multi-tag #1");
        eq(65000L, lines.get(7).time, "multi-tag #2 sorted last");
        eq("逐字標籤", lines.get(4).text, "word tags stripped");
        eq(8623L, lines.get(4).time, "3-digit ms");
        eq("", lines.get(5).text, "blank interlude kept");
        eq("Original line", lines.get(6).text, "bilingual original");
        eq("翻譯行", lines.get(6).trans, "bilingual translation merged");
        check(LrcParser.isSynced(lines), "isSynced");

        eq(-1L, LrcParser.parseTime("ti:abc"), "meta not time");
        eq(83450L, LrcParser.parseTime("01:23.45"), "mm:ss.xx");
        eq(3723400L, LrcParser.parseTime("1:02:03.4"), "h:mm:ss.x");
        eq(5000L, LrcParser.parseTime("00:05"), "mm:ss");

        List<Lyrics.Line> flat = LrcParser.parse("[00:00.00]a\n[00:00.00]b\n[00:00.00]c\n[00:00.00]d");
        check(!LrcParser.isSynced(flat), "all-zero timestamps are not synced");

        // translation merge with small timestamp drift
        List<Lyrics.Line> base = LrcParser.parse("[00:10.345]こんにちはテスト\n[00:14.000]二行目のテスト\n[00:20.000]三行目");
        List<Lyrics.Line> tr = LrcParser.parse("[00:10.34]你好測試\n[00:14.00]//\n[00:20.050]第三行");
        LrcParser.mergeTranslation(base, tr);
        eq("你好測試", base.get(0).trans, "merge within tolerance");
        eq(null, base.get(1).trans, "'//' placeholder skipped");
        eq("第三行", base.get(2).trans, "merge 50ms drift");

        // ---------------- indexAt / progress
        Lyrics ly = new Lyrics(LrcParser.parse("[00:01.00]一\n[00:03.00]二二\n[00:10.00]三"));
        eq(-1, ly.indexAt(500), "before first");
        eq(0, ly.indexAt(1000), "exact first");
        eq(1, ly.indexAt(9999), "between");
        eq(2, ly.indexAt(999999), "after last");
        check(Math.abs(ly.progress(0, 1925, 0) - 0.5f) < 0.01f, "progress half (cap 1850ms)");
        check(ly.progress(1, 9000, 0) == 1f, "progress capped by length estimate");

        // ---------------- text normalisation
        eq("lemontest", TextNorm.norm("ＬＥＭＯＮ　Test!!", null), "NFKC + lower + strip");
        eq("Song Name", TextNorm.cleanTitle("Song Name (Official Music Video)"), "clean brackets");
        eq("Song Name", TextNorm.cleanTitle("Song Name【MV】"), "clean CJK brackets");
        eq("Song Name", TextNorm.cleanTitle("Song Name - Remastered 2011"), "clean remaster suffix");
        eq("Song Name", TextNorm.cleanTitle("Song Name feat. Someone"), "clean feat");
        eq("某歌手", TextNorm.cleanArtist("某歌手 - Topic"), "clean topic channel");
        eq("某歌手", TextNorm.cleanArtist("某歌手VEVO"), "clean vevo");
        String[] sp = TextNorm.splitArtistTitle("某歌手 - 測試歌名 (Official Video)");
        check(sp != null && sp[0].equals("某歌手") && sp[1].equals("測試歌名"), "split artist - title");
        check(TextNorm.splitArtistTitle("Song - Live at Somewhere") == null, "no split on live suffix");
        eq("テスト曲", TextNorm.extractQuoted("歌い手「テスト曲」MV"), "extract 「」");
        check(TextNorm.sim("abc", "abc") == 1.0, "sim equal");
        check(TextNorm.sim("測試歌", "測試歌名") > 0.8, "sim contains");
        check(TextNorm.sim("abcdef", "uvwxyz") < 0.1, "sim different");
        check(TextNorm.artistSim("A / B", "B", null) == 1.0, "artist split");
        check(TextNorm.kanaCount("テストのかな・ー") == 6, "kana count ignores ・ー");

        // ---------------- S→T
        eq("頭髮", cc.convert("头发"), "s2t phrase 头发");
        eq("然後", cc.convert("然后"), "s2t 然后");
        eq("乾杯", cc.convert("干杯"), "s2t 干杯");
        eq("麵條", cc.convert("面条"), "s2t 面条");
        eq("裡面", cc.convert("里面"), "s2t 里面 (TW variant)");
        eq("我們一起唱歌", cc.convert("我们一起唱歌"), "s2t sentence");
        eq("測試歌名", cc.convertChars("测试歌名"), "char-only");
        eq(TextNorm.norm("測試歌名", cc), TextNorm.norm("测试歌名", cc), "norm folds S/T");

        // ---------------- source JSON parsing (invented data)
        String lrclibJson = "[{\"id\":11,\"trackName\":\"測試歌名\",\"artistName\":\"某歌手\",\"albumName\":\"專輯\","
                + "\"duration\":201.5,\"instrumental\":false,\"plainLyrics\":\"x\",\"syncedLyrics\":\"[00:01.00]一\\n[00:02.00]二\"},"
                + "{\"id\":12,\"trackName\":\"Only Plain\",\"artistName\":\"X\",\"duration\":100,\"instrumental\":false,"
                + "\"plainLyrics\":\"x\",\"syncedLyrics\":null},"
                + "{\"id\":13,\"trackName\":\"Inst\",\"artistName\":\"Y\",\"duration\":100,\"instrumental\":true,"
                + "\"plainLyrics\":null,\"syncedLyrics\":null}]";
        List<Candidate> lc = LrclibSource.parseSearch(lrclibJson);
        eq(2, lc.size(), "lrclib keeps synced + instrumental");
        eq(201500L, lc.get(0).durationMs, "lrclib duration seconds→ms");
        eq("某歌手", lc.get(0).artist, "lrclib artist");
        check(lc.get(1).instrumental, "lrclib instrumental flag");

        String neSearch = "{\"result\":{\"songs\":[{\"id\":101,\"name\":\"测试歌名\",\"ar\":[{\"id\":1,\"name\":\"某歌手\"},"
                + "{\"id\":2,\"name\":\"合唱者\"}],\"al\":{\"id\":5,\"name\":\"专辑\"},\"dt\":202000},"
                + "{\"id\":102,\"name\":\"测试歌名 (伴奏)\",\"ar\":[{\"name\":\"某歌手\"}],\"al\":{\"name\":\"专辑\"},\"dt\":202000},"
                + "{\"id\":103,\"name\":\"别的歌\",\"ar\":[{\"name\":\"别人\"}],\"al\":{\"name\":\"x\"},\"dt\":150000}],"
                + "\"songCount\":3},\"code\":200}";
        List<Candidate> nc = NeteaseSource.parseSearch(neSearch);
        eq(3, nc.size(), "netease parse count");
        eq("某歌手 / 合唱者", nc.get(0).artist, "netease artists joined");
        eq(202000L, nc.get(0).durationMs, "netease dt");
        eq(0, NeteaseSource.parseSearch("{\"result\":\"8F3A…\",\"abroad\":true,\"code\":200}").size(),
                "region-locked reply ignored");
        eq(1, NeteaseSource.parseSearch("{\"result\":{\"songs\":[{\"id\":9,\"name\":\"A\",\"artists\":[{\"name\":\"B\"}],"
                + "\"album\":{\"name\":\"C\"},\"duration\":1000}]},\"code\":200}").size(), "old field names");

        Candidate neC = nc.get(0);
        RawLyrics rl = NeteaseSource.parseLyric("{\"lrc\":{\"version\":1,\"lyric\":\"[00:01.000]第一句测试\\n[00:03.000]第二句测试\\n"
                + "[00:05.000]第三句测试\\n\"},\"tlyric\":{\"version\":1,\"lyric\":\"\"},\"code\":200}", neC);
        check(rl != null && !rl.instrumental && rl.lrc.contains("第二句"), "netease lyric parse");
        RawLyrics inst = NeteaseSource.parseLyric("{\"lrc\":{\"lyric\":\"[00:00.000] 纯音乐，请欣赏\\n\"},\"code\":200}", neC);
        check(inst != null && inst.instrumental, "netease pure music");
        check(NeteaseSource.parseLyric("{\"nolyric\":true,\"code\":200}", neC).instrumental, "netease nolyric");
        check(NeteaseSource.parseLyric("{\"uncollected\":true,\"code\":200}", neC) == null, "netease uncollected");
        check(NeteaseSource.parseLyric("{\"lrc\":{\"lyric\":\"just plain text\\nno tags\"},\"code\":200}", neC) == null,
                "netease unsynced rejected");

        // ---------------- matching
        SongMatcher m = new SongMatcher(cc);
        Candidate best = m.best(nc, "測試歌名", "某歌手", 201000);
        check(best != null && best.id.equals("101"), "match: T/S title, skip 伴奏, right artist");
        check(m.best(nc, "測試歌名", "某歌手", 260000) == null, "match: duration off by >20s rejected");
        check(m.best(nc, "完全不同", "某人", 202000) == null, "match: unrelated rejected");
        Candidate roman = new Candidate();
        roman.title = "打上測試";
        roman.artist = "Some Artist";
        roman.durationMs = 200000;
        roman.rank = 0;
        List<Candidate> rl1 = new ArrayList<Candidate>();
        rl1.add(roman);
        check(m.best(rl1, "Uchiage Test", "Some Artist", 201000) == null, "romaji title w/o evidence rejected");

        // ---------------- repository (fake sources, temp cache dir)
        File tmp = new File(System.getProperty("java.io.tmpdir"), "fl-test-" + System.nanoTime());
        tmp.mkdirs();
        final int[] calls = {0};
        LyricSource fakeNe = new FakeSource("netease", calls,
                RawLyrics.of("netease", "[00:01.00]第一句测试\n[00:04.00]后来的歌词测试\n[00:08.00]第三句", "", "测试歌名", "某歌手"));
        LyricSource fakeLr = new FakeSource("lrclib", calls, null);
        Executor direct = new Executor() {
            @Override
            public void execute(Runnable r) {
                r.run();
            }
        };
        LyricsRepository.Poster poster = new LyricsRepository.Poster() {
            @Override
            public void post(Runnable r) {
                r.run();
            }
        };
        LyricsRepository repo = new LyricsRepository(tmp, direct, direct, poster, cc, fakeLr, fakeNe);
        LyricsRepository.Options opt = new LyricsRepository.Options();
        TrackInfo t = new TrackInfo("測試歌名", "某歌手", "", 201000, "com.example.player");
        LyricsRepository.Result r1 = repo.loadSync(t, opt);
        eq(LyricsRepository.Result.FOUND, r1.status, "repo found");
        eq("後來的歌詞測試", r1.lyrics.lines.get(1).text, "repo applies S→T");
        eq(1, calls[0], "one source call");
        LyricsRepository.Result r2 = repo.loadSync(t, opt);
        eq(1, calls[0], "second load served from cache");
        eq(LyricsRepository.Result.FOUND, r2.status, "cache found");

        opt.s2t = false;
        eq("后来的歌词测试", repo.loadSync(t, opt).lyrics.lines.get(1).text, "s2t off keeps original");

        TrackInfo jp = new TrackInfo("テスト", "歌手", "", 0, "x");
        LyricSource jpSrc = new FakeSource("netease", calls, RawLyrics.of("netease",
                "[00:01.00]これはテストです\n[00:02.00]会いたいテスト\n[00:03.00]東京",
                "[00:01.00]这是测试\n[00:02.00]想见面\n[00:03.00]东京", "テスト", "歌手"));
        LyricsRepository repo2 = new LyricsRepository(new File(tmp, "b"), direct, direct, poster, cc, fakeLr, jpSrc);
        LyricsRepository.Options o2 = new LyricsRepository.Options();
        Lyrics jl = repo2.loadSync(jp, o2).lyrics;
        check(jl.japanese, "japanese detected");
        eq("会いたいテスト", jl.lines.get(1).text, "japanese original untouched by S→T");
        eq("東京", jl.lines.get(2).text, "kanji-only japanese line untouched");
        eq("這是測試", jl.lines.get(0).trans, "translation converted");

        TrackInfo none = new TrackInfo("不存在", "無名", "", 0, "x");
        LyricsRepository repo3 = new LyricsRepository(new File(tmp, "c"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        eq(LyricsRepository.Result.NOT_FOUND, repo3.loadSync(none, o2).status, "not found");
        int before = calls[0];
        repo3.loadSync(none, o2);
        eq(before, calls[0], "negative cache avoids re-query");

        LyricsRepository repo4 = new LyricsRepository(new File(tmp, "d"), direct, direct, poster, cc,
                new FailingSource(), new FailingSource());
        eq(LyricsRepository.Result.ERROR, repo4.loadSync(none, o2).status, "network error reported");
        check(!new File(new File(tmp, "d"), none.hash() + ".json").exists(), "network error not cached");

        // ---------------- queries
        List<String[]> q = new TrackInfo("某歌手 - 測試歌名 (Official MV)", "某歌手官方頻道", "", 0, "yt").queries();
        check(q.size() >= 2 && q.get(0)[0].equals("測試歌名") && q.get(0)[1].equals("某歌手"), "youtube-style query first");

        // ---------------- v1.2: translations (all text invented)
        check(TextNorm.isMostlyLatin("Uchiage Test Kenshi Someone"), "romanised detected");
        check(!TextNorm.isMostlyLatin("打上測試 Someone"), "native not romanised");
        check(TextNorm.isForeignLyrics(LrcParser.parse("[00:01.00]これはテストの歌です\n[00:02.00]ふたつめの行")), "japanese is foreign");
        check(TextNorm.isForeignLyrics(LrcParser.parse("[00:01.00]this is only a test line\n[00:02.00]and another test line here")), "english is foreign");
        check(!TextNorm.isForeignLyrics(LrcParser.parse("[00:01.00]這是測試的第一行\n[00:02.00]第二行也是測試")), "chinese not foreign");
        check(TextNorm.isChineseLine("這是中文"), "chinese line");
        check(!TextNorm.isChineseLine("東京へ行く"), "japanese line not chinese");
        eq("01:02.34", TextNorm.lrcTime(62345), "lrc time format");

        // alignment keeps base timing, copies translation by text (incl. repeated chorus + small diffs)
        List<Lyrics.Line> jpBase = LrcParser.parse("[00:10.00]はじめのテスト行\n[00:15.00]サビのテスト行です\n"
                + "[00:20.00]おわりのテスト、行！\n[00:40.00]サビのテスト行です");
        List<Lyrics.Line> other = LrcParser.parse("[00:11.20]はじめのテスト行\n[00:16.30]サビのテスト行です\n[00:21.00]おわりのテスト行");
        LrcParser.mergeTranslation(other, LrcParser.parse("[00:11.20]最初的測試行\n[00:16.30]副歌測試行\n[00:21.00]最後的測試行"));
        List<Lyrics.Line> copy = LrcParser.copyWithoutTranslations(jpBase);
        eq(4, LrcParser.alignTranslations(copy, other, cc), "aligned 4 lines");
        eq("副歌測試行", copy.get(3).trans, "repeated chorus gets translation");
        eq("最後的測試行", copy.get(2).trans, "punctuation-insensitive match");
        String tl = LrcParser.buildTranslationLrc(copy);
        check(tl.startsWith("[00:10.00]最初的測試行"), "tlrc uses base timestamps");
        List<Lyrics.Line> wrongSong = LrcParser.parse("[00:01.00]まったく別の歌\n[00:02.00]関係ない行");
        LrcParser.mergeTranslation(wrongSong, LrcParser.parse("[00:01.00]完全不同\n[00:02.00]無關"));
        eq(0, LrcParser.alignTranslations(LrcParser.copyWithoutTranslations(jpBase), wrongSong, cc), "wrong song attaches nothing");
        check(!TranslationFinder.lyricQueries(jpBase, 2).isEmpty(), "lyric queries picked");
        check(TranslationFinder.lyricQueries(LrcParser.parse("[00:01.00]作詞：某人\n[00:02.00]短"), 2).isEmpty(), "credits/short skipped");

        // iTunes JSON
        String itunes = "{\"resultCount\":2,\"results\":[{\"wrapperType\":\"track\",\"kind\":\"song\",\"trackId\":123,"
                + "\"artistName\":\"Test Artist\",\"collectionName\":\"Test Album\",\"trackName\":\"Uchiage Test\",\"trackTimeMillis\":289000},"
                + "{\"wrapperType\":\"collection\",\"collectionId\":9}]}";
        List<Candidate> ic = NativeTitleResolver.parse(itunes);
        eq(1, ic.size(), "itunes songs only");
        eq("123", ic.get(0).id, "itunes id");
        eq(289000L, ic.get(0).durationMs, "itunes duration");

        // Google web endpoint JSON (newline kept inside segments)
        List<String> g = GoogleTranslator.parse("[[[\"第一行譯文\\n\",\"line one\\n\",null,null,10],[\"第二行譯文\",\"line two\",null,null,10]],null,\"en\"]");
        check(g != null && g.size() == 2 && g.get(0).equals("第一行譯文") && g.get(1).equals("第二行譯文"), "google parse");

        // OpenAI-compatible JSON
        String oa = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"```\\n1|第一句譯文\\n2｜第二句譯文\\n\\n3|\\n```\"}}]}";
        List<String> nums = OpenAiTranslator.parseNumbered(OpenAiTranslator.parseContent(oa), 3);
        check("第一句譯文".equals(nums.get(0)) && "第二句譯文".equals(nums.get(1)) && nums.get(2) == null, "openai numbered parse");
        eq("API key not valid", OpenAiTranslator.errorMessage("[{\"error\":{\"code\":400,\"message\":\"API key not valid\"}}]"), "gemini error message");
        eq("https://x/v1/chat/completions", OpenAiTranslator.endpoint("https://x/v1/"), "endpoint join");
        // a model that only takes its default temperature: asked again without it, and remembered
        final List<Boolean> withTemp = new ArrayList<Boolean>();
        com.sun.net.httpserver.HttpServer hs = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        hs.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            public void handle(com.sun.net.httpserver.HttpExchange ex) throws IOException {
                String reqBody = new String(ex.getRequestBody().readAllBytes(), "UTF-8");
                boolean has = reqBody.contains("\"temperature\"");
                withTemp.add(has);
                byte[] outB = (has ? "{\"error\":{\"message\":\"Unsupported value: 'temperature' does not support 0.3 with this model. Only the default (1) value is supported.\"}}"
                        : "{\"choices\":[{\"message\":{\"content\":\"1|你好\\n2|再見\"}}]}").getBytes("UTF-8");
                ex.sendResponseHeaders(has ? 400 : 200, outB.length);
                ex.getResponseBody().write(outB);
                ex.close();
            }
        });
        hs.start();
        String hsUrl = "http://127.0.0.1:" + hs.getAddress().getPort() + "/v1";
        List<String> tOut = new OpenAiTranslator(hsUrl, "k", "test-model").translate(java.util.Arrays.asList("こんにちは", "さようなら"));
        check("你好".equals(tOut.get(0)) && "再見".equals(tOut.get(1)), "asked again without temperature");
        eq("[true, false]", withTemp.toString(), "first with, then without");
        new OpenAiTranslator(hsUrl, "k", "test-model").translate(java.util.Arrays.asList("こんにちは", "さようなら"));
        eq("[true, false, false]", withTemp.toString(), "next time without trying the temperature again");
        hs.stop(0);

        // machine translation plumbing: unique lines translated once, mapped back by text
        final int[] mtCalls = {0};
        Translator fakeMt = new Translator() {
            public String id() {
                return "ai";
            }

            public List<String> translate(List<String> lines) {
                mtCalls[0]++;
                List<String> out = new ArrayList<String>();
                for (String l : lines) out.add("譯:" + l);
                return out;
            }

            public List<String> romanize(List<String> lines) {
                mtCalls[0]++;
                List<String> out = new ArrayList<String>();
                for (int i = 0; i < lines.size(); i++) out.add("roma " + (i + 1));
                return out;
            }
        };
        String mtl = LyricsRepository.machineTranslate(fakeMt, jpBase);
        check(mtl != null && mtl.contains("[00:40.00]譯:サビのテスト行です"), "machine translation keeps timing");

        // enrichment flow with a fake finder (human translation) and a fake translator
        File dirE = new File(tmp, "e");
        LyricSource lrcSrc = new FakeSource("lrclib", calls, RawLyrics.of("lrclib",
                "[00:10.00]はじめのテスト行\n[00:15.00]サビのテスト行です\n[00:20.00]おわりのテスト行", "", "テスト", "歌手"));
        LyricsRepository repo5 = new LyricsRepository(dirE, direct, direct, poster, cc, lrcSrc, new FakeSource("netease", calls, null));
        repo5.setResolver(null);
        final String humanTlrc = "[00:10.00]人工翻譯一\n[00:15.00]人工翻譯二\n";
        repo5.setTranslationFinder(new TranslationFinder(new NeteaseSource(), null, repo5.matcher(), cc) {
            @Override
            public Found find(TrackInfo t, List<Lyrics.Line> base, boolean wantTrans, boolean wantRoma) {
                Found f = new Found();
                f.tlrc = wantTrans ? humanTlrc : null;
                return f;
            }
        });
        repo5.setTranslatorFactory(new LyricsRepository.TranslatorFactory() {
            public Translator create(LyricsRepository.Options o) {
                return fakeMt;
            }
        });
        TrackInfo rom = new TrackInfo("Tesuto", "Kashu", "", 0, "com.spotify.music");
        LyricsRepository.Options o5 = new LyricsRepository.Options();
        o5.neteaseFirst = false;
        Lyrics first = repo5.loadSync(rom, o5).lyrics;
        check(first != null && !first.hasTranslation(), "lrclib lyrics without translation");
        LyricsRepository.Result en = repo5.enrichSync(rom, o5, false);
        check(en.status == LyricsRepository.Result.FOUND && en.lyrics.hasTranslation(), "enrich adds human translation");
        eq("netease", en.lyrics.transSource, "translation source recorded");
        eq("人工翻譯一", en.lyrics.lines.get(0).trans, "human translation line");
        int mtBefore = mtCalls[0];
        Lyrics cachedL = repo5.loadSync(rom, o5).lyrics;
        eq("人工翻譯二", cachedL.lines.get(1).trans, "translation cached with lyrics");
        check(cachedL.hasRomaji() && "ai".equals(cachedL.romaSource), "romaji generated for japanese and cached");
        eq(mtBefore, mtCalls[0], "nothing re-requested once cached");

        // no human translation → machine translation, cached, not repeated
        LyricsRepository repo6 = new LyricsRepository(new File(tmp, "f"), direct, direct, poster, cc, lrcSrc, new FakeSource("netease", calls, null));
        repo6.setResolver(null);
        repo6.setTranslationFinder(null);
        repo6.setTranslatorFactory(new LyricsRepository.TranslatorFactory() {
            public Translator create(LyricsRepository.Options o) {
                return fakeMt;
            }
        });
        repo6.loadSync(rom, o5);
        LyricsRepository.Result en6 = repo6.enrichSync(rom, o5, false);
        check(en6.status == LyricsRepository.Result.FOUND && "ai".equals(en6.lyrics.transSource), "machine translation used");
        eq("譯:サビのテスト行です", en6.lyrics.lines.get(1).trans, "machine translation not S→T converted");
        int after = mtCalls[0];
        repo6.enrichSync(rom, o5, false);
        eq(after, mtCalls[0], "machine translation cached");

        // chinese lyrics are never sent for translation
        LyricsRepository repo7 = new LyricsRepository(new File(tmp, "g"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, RawLyrics.of("lrclib", "[00:01.00]這是第一行\n[00:02.00]這是第二行\n[00:03.00]第三行", "", "a", "b")),
                new FakeSource("netease", calls, null));
        repo7.setResolver(null);
        repo7.setTranslationFinder(null);
        repo7.setTranslatorFactory(new LyricsRepository.TranslatorFactory() {
            public Translator create(LyricsRepository.Options o) {
                return fakeMt;
            }
        });
        TrackInfo zh = new TrackInfo("中文歌", "歌手", "", 0, "x");
        repo7.loadSync(zh, o5);
        int beforeZh = mtCalls[0];
        eq(LyricsRepository.Result.NOT_FOUND, repo7.enrichSync(zh, o5, false).status, "chinese not translated");
        eq(beforeZh, mtCalls[0], "no translator call for chinese");

        // ---------------- v1.3: romaji (all text invented)
        List<Lyrics.Line> rb = LrcParser.parse("[00:05.00]テストのうた\n[00:09.00]ふたつめ");
        LrcParser.mergeRomaji(rb, LrcParser.parse("[00:05.00]tesuto no uta\n[00:09.00]futatsume"));
        eq("tesuto no uta", rb.get(0).roma, "romalrc merged by time");
        check(rb.get(0).trans == null, "romaji does not touch translation");
        eq("[00:05.00]tesuto no uta\n[00:09.00]futatsume\n", LrcParser.buildRomajiLrc(rb), "romaji lrc build");

        // NetEase lyric JSON with romalrc: kept as shipped romaji (rsource "")
        RawLyrics nr = NeteaseSource.parseLyric("{\"lrc\":{\"lyric\":\"[00:01.000]テストいち\\n[00:03.000]テストに\\n[00:05.000]テストさん\\n\"},"
                + "\"tlyric\":{\"lyric\":\"\"},\"romalrc\":{\"lyric\":\"[00:01.000]tesuto ichi\\n[00:03.000]tesuto ni\\n\"},\"code\":200}", neC);
        check(nr != null && nr.rlrc.contains("tesuto ni") && nr.rsource.isEmpty(), "netease romalrc parsed");

        // alignment copies romaji from another version of the song
        List<Lyrics.Line> oth = LrcParser.parse("[00:30.00]テストのうた\n[00:34.00]ふたつめ");
        LrcParser.mergeRomaji(oth, LrcParser.parse("[00:30.00]tesuto no uta\n[00:34.00]futatsume"));
        List<Lyrics.Line> bb = LrcParser.parse("[00:05.00]テストのうた\n[00:09.00]ふたつめ");
        eq(2, LrcParser.alignTranslations(bb, oth, cc), "romaji aligned by text");
        eq("futatsume", bb.get(1).roma, "aligned romaji value");

        eq("kyou wa ii tenki", TextNorm.cleanRomaji("Kyō wa ī  tenki"), "macrons → double vowels, lower case");
        List<String> gr = GoogleTranslator.parseRomaji("[[[null,null,null,\"Tesuto ichi\\nTesuto ni\"]],null,\"ja\"]");
        check(gr != null && gr.size() == 2 && "Tesuto ni".equals(gr.get(1)), "google romanisation parse");

        // chinese / english-only songs never get romaji; english lines inside a japanese song are skipped
        String mr = LyricsRepository.machineRomanize(fakeMt, LrcParser.parse("[00:01.00]テストのうた\n[00:02.00]only english here"));
        check(mr != null && mr.contains("[00:01.00]") && !mr.contains("[00:02.00]"), "only japanese lines romanised");

        // romaji switch off → no romaji work
        LyricsRepository repo8 = new LyricsRepository(new File(tmp, "h"), direct, direct, poster, cc, lrcSrc, new FakeSource("netease", calls, null));
        repo8.setResolver(null);
        repo8.setTranslationFinder(null);
        repo8.setTranslatorFactory(new LyricsRepository.TranslatorFactory() {
            public Translator create(LyricsRepository.Options o) {
                return fakeMt;
            }
        });
        LyricsRepository.Options o8 = new LyricsRepository.Options();
        o8.romaji = false;
        repo8.loadSync(rom, o8);
        Lyrics l8 = repo8.enrichSync(rom, o8, false).lyrics;
        check(l8 != null && l8.hasTranslation() && !l8.hasRomaji(), "romaji off: translation only");

        // ---------------- v1.4: QQ Music + Kugou (all data invented)
        List<Candidate> kc = KugouSource.parseSearch("{\"status\":200,\"info\":\"OK\",\"candidates\":[{\"id\":\"111\","
                + "\"accesskey\":\"ABC\",\"singer\":\"某歌手\",\"song\":\"測試歌名\",\"duration\":201500,\"score\":60},"
                + "{\"id\":\"\",\"accesskey\":\"x\",\"song\":\"bad\"}]}");
        eq(1, kc.size(), "kugou candidates (invalid skipped)");
        eq("111|ABC", kc.get(0).id, "kugou id|accesskey");
        eq(201500L, kc.get(0).durationMs, "kugou duration ms");
        RawLyrics kr = KugouSource.parseDownload("{\"status\":200,\"info\":\"OK\",\"fmt\":\"lrc\",\"charset\":\"utf8\","
                + "\"content\":\"W3RpOua4rOippl0KWzAwOjAxLjAwXeWBh+eahOesrOS4gOihjApbMDA6MDQuMDBd5YGH55qE56ys5LqM6KGMClswMDowNy4wMF3lgYfnmoTnrKzkuInooYwK\"}", kc.get(0));
        check(kr != null && "kugou".equals(kr.source) && kr.lrc.contains("假的第二行"), "kugou base64 lrc decoded");
        check(KugouSource.parseDownload("{\"status\":200,\"fmt\":\"krc\",\"content\":\"AAAA\"}", kc.get(0)) == null, "kugou non-lrc ignored");

        String qqNew = "{\"code\":0,\"data\":{\"song\":{\"list\":[{\"mid\":\"003abc\",\"name\":\"測試歌名\","
                + "\"singer\":[{\"name\":\"某歌手\"},{\"name\":\"合唱\"}],\"album\":{\"name\":\"專輯\"},\"interval\":201}]}}}";
        List<Candidate> qc = QqMusicSource.parseSearch(qqNew);
        check(qc.size() == 1 && "003abc".equals(qc.get(0).id) && "某歌手 / 合唱".equals(qc.get(0).artist)
                && qc.get(0).durationMs == 201000L && "專輯".equals(qc.get(0).album), "qq new_json search parse");
        String qqOld = "callback({\"code\":0,\"data\":{\"song\":{\"list\":[{\"songmid\":\"004xyz\",\"songname\":\"舊格式\","
                + "\"singer\":[{\"name\":\"甲\"}],\"albumname\":\"乙\",\"interval\":100}]}}})";
        List<Candidate> qo = QqMusicSource.parseSearch(qqOld);
        check(qo.size() == 1 && "004xyz".equals(qo.get(0).id) && "乙".equals(qo.get(0).album), "qq legacy + JSONP search parse");
        RawLyrics qr = QqMusicSource.parseLyric("MusicJsonCallback({\"retcode\":0,\"code\":0,\"lyric\":\"W3RpOua4rOippl0KWzAwOjAxLjAwXeWBh+eahOesrOS4gOihjApbMDA6MDQuMDBd5YGH55qE56ys5LqM6KGMClswMDowNy4wMF3lgYfnmoTnrKzkuInooYwK\","
                + "\"trans\":\"WzAwOjAxLjAwXeitr+S4gApbMDA6MDQuMDBdLy8KWzAwOjA3LjAwXeitr+S4iQo=\"})", qc.get(0));
        check(qr != null && "qq".equals(qr.source) && qr.lrc.contains("假的第三行") && qr.tlrc.contains("譯三"), "qq base64 lyric + trans");
        RawLyrics qp = QqMusicSource.parseLyric("{\"retcode\":0,\"lyric\":\"[ti&#58;x]&#10;[00&#58;01.00]純文字一&#10;[00&#58;03.00]純文字二&#10;[00&#58;05.00]純文字三\"}", qc.get(0));
        check(qp != null && qp.lrc.contains("[00:03.00]純文字二"), "qq plain text with entities");
        check(QqMusicSource.parseLyric("{\"retcode\":-1901}", qc.get(0)) == null, "qq error code");

        // source order: preferred first, the rest NetEase → QQ → Kugou → LRCLIB
        LyricsRepository ro = new LyricsRepository(new File(tmp, "o"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        ro.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        LyricsRepository.Options oo = new LyricsRepository.Options();
        oo.first = "kugou";
        List<LyricSource> ord = ro.order(oo);
        eq("kugou,netease,qq,lrclib", ord.get(0).id() + "," + ord.get(1).id() + "," + ord.get(2).id() + "," + ord.get(3).id(), "order kugou first");
        oo.first = null;
        oo.neteaseFirst = false;
        eq("lrclib", ro.order(oo).get(0).id(), "legacy lrclib-first still honoured");

        // one dead source + others 'not found' → NOT_FOUND (cached), not a network error
        LyricsRepository rf = new LyricsRepository(new File(tmp, "p"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FailingSource());
        rf.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        rf.setResolver(null);
        eq(LyricsRepository.Result.NOT_FOUND, rf.loadSync(new TrackInfo("找不到", "誰", "", 0, "x"), new LyricsRepository.Options()).status,
                "partial outage is still not-found");
        // later sources are used when the first ones have nothing
        LyricsRepository rk = new LyricsRepository(new File(tmp, "q"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        rk.setExtraSources(new FailingSource(), new FakeSource("kugou", calls, RawLyrics.of("kugou", "[00:01.00]甲\n[00:02.00]乙\n[00:03.00]丙", "", "t", "a")));
        rk.setResolver(null);
        LyricsRepository.Result rkr = rk.loadSync(new TrackInfo("某歌", "某人", "", 0, "x"), new LyricsRepository.Options());
        check(rkr.status == LyricsRepository.Result.FOUND && "kugou".equals(rkr.lyrics.source), "falls through to kugou");

        // an "instrumental" hit must not hide real lyrics from a later source / the native-title pass
        RawLyrics instHit = RawLyrics.instrumental("netease", "The Test", "x");
        RawLyrics real = RawLyrics.of("kugou", "[00:01.00]甲\n[00:02.00]乙\n[00:03.00]丙", "", "t", "a");
        File dirI = new File(tmp, "inst");
        LyricsRepository ri = new LyricsRepository(dirI, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, instHit));
        ri.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, real));
        ri.setResolver(null);
        TrackInfo ti = new TrackInfo("The Test", "某人", "", 0, "x");
        LyricsRepository.Result rir = ri.loadSync(ti, new LyricsRepository.Options());
        check(rir.status == LyricsRepository.Result.FOUND && "kugou".equals(rir.lyrics.source), "lyrics beat an instrumental hit");
        LyricsRepository ro2 = new LyricsRepository(new File(tmp, "inst2"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, instHit));
        ro2.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        ro2.setResolver(null);
        check(ro2.loadSync(ti, new LyricsRepository.Options()).status == LyricsRepository.Result.INSTRUMENTAL, "instrumental when nothing else");
        // an old cached "instrumental" (v1) is searched again
        File dirO = new File(tmp, "inst3");
        LyricsRepository rold = new LyricsRepository(dirO, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, instHit));
        rold.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        rold.setResolver(null);
        rold.loadSync(ti, new LyricsRepository.Options());
        File[] fs = dirO.listFiles();
        String body = new String(java.nio.file.Files.readAllBytes(fs[0].toPath()), "UTF-8").replace("\"v\":2", "\"v\":1");
        java.nio.file.Files.write(fs[0].toPath(), body.getBytes("UTF-8"));
        LyricsRepository rnew = new LyricsRepository(dirO, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, instHit));
        rnew.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, real));
        rnew.setResolver(null);
        check(rnew.loadSync(ti, new LyricsRepository.Options()).status == LyricsRepository.Result.FOUND, "stale instrumental cache re-checked");


        // ---------------- 逐字 (word-timed) lyrics
        String qrcText = "[ti:x]\n[kana:1あ1い]\n[1000,2000]我(1000,500)愛(1500,500)你(2000,1000)\n"
                + "[4000,1000]((4000,200)嗯(4200,300))(4500,500)\n[6000,0]\n";
        List<WordLyrics.WLine> wl = WordLyrics.parseQrc(qrcText);
        eq(2, wl.size(), "qrc line count (tags/empty skipped)");
        eq("我愛你", wl.get(0).text(), "qrc words joined");
        eq(1500L, wl.get(0).times.get(1)[0], "qrc word start");
        eq("(嗯)", wl.get(1).text(), "qrc parentheses inside words");
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><QrcInfos><LyricInfo LyricCount=\"1\"><Lyric_1 LyricType=\"1\" LyricContent=\"[1000,2000]A&amp;B(1000,500)&quot;(1500,500)\n[3000,1000]C(3000,1000)\"/></LyricInfo></QrcInfos>";
        List<WordLyrics.WLine> wx = WordLyrics.parseQrc(xml);
        check(wx.size() == 2 && "A&B\"".equals(wx.get(0).text()), "qrc xml wrapper + entities");
        String krc = "[id:$0]\n[language:xx]\n[1000,2000]<0,500,0>我<500,500,0>愛<1000,1000,0>你\n[4000,800]<0,400,0>好<400,400,0>啊\n";
        String k2q = WordLyrics.krcToQrc(krc);
        eq("[1000,2000]我(1000,500)愛(1500,500)你(2000,1000)\n[4000,800]好(4000,400)啊(4400,400)\n", k2q, "krc → qrc absolute times");

        // encryption round trips (QQ triple-DES, Kugou XOR) with zlib
        byte[] plainBytes = ("﻿" + "[1000,2000]第一(1000,1000)句(2000,1000)\n[4000,1000]第二(4000,500)句(4500,500)\n").getBytes("UTF-8");
        java.util.zip.Deflater def = new java.util.zip.Deflater();
        def.setInput(plainBytes);
        def.finish();
        byte[] zbuf = new byte[4096];
        byte[] z = java.util.Arrays.copyOf(zbuf, def.deflate(zbuf));
        byte[] qenc = QrcDecrypter.encrypt(z);
        StringBuilder hex = new StringBuilder();
        for (byte b : qenc) hex.append(String.format("%02X", b & 0xFF));
        String qdec = QrcDecrypter.decrypt(hex.toString());
        check(qdec != null && qdec.startsWith("[1000,2000]第一"), "qrc decrypt round trip (BOM stripped)");
        check(QrcDecrypter.decrypt("ZZ") == null && QrcDecrypter.decrypt("0011223344556677") == null, "qrc decrypt rejects junk");
        String qqXml = "<!--?xml version=\"1.0\"?--><QrcInfos><lyric><content>" + hex + "</content><contentts></contentts></lyric></QrcInfos>";
        check(QqMusicSource.parseWords(qqXml).startsWith("[1000,2000]第一(1000,1000)"), "qq lyric_download parse");
        String kb64 = java.util.Base64.getEncoder().encodeToString(KrcDecrypter.encrypt(z));
        check(KrcDecrypter.decryptBase64(kb64).startsWith("[1000,2000]第一"), "krc decrypt round trip");
        java.util.zip.Deflater def2 = new java.util.zip.Deflater();
        def2.setInput(krc.getBytes("UTF-8"));
        def2.finish();
        byte[] kz = java.util.Arrays.copyOf(zbuf, def2.deflate(zbuf));
        String kgBody = "{\"status\":200,\"fmt\":\"krc\",\"content\":\"" + java.util.Base64.getEncoder().encodeToString(KrcDecrypter.encrypt(kz)) + "\"}";
        eq(k2q, KugouSource.parseWords(kgBody), "kugou download parse");
        eq("", KugouSource.parseWords("{\"status\":404}"), "kugou no krc");

        // attach to LRC lines: the words keep their own times, moved by the offset between the two copies
        List<Lyrics.Line> ll = new ArrayList<Lyrics.Line>();
        ll.add(new Lyrics.Line(0, "作詞：某人"));
        ll.add(new Lyrics.Line(1200, "我愛你！"));
        ll.add(new Lyrics.Line(4100, "好啊"));
        List<WordLyrics.WLine> ws = WordLyrics.parseQrc("[1000,2000]我(1000,500)爱(1500,500)你(2000,1000)\n[4000,800]好(4000,400)啊(4400,400)\n");
        eq(2, WordLyrics.attach(ll, ws, cc), "attach count");
        check(ll.get(0).wt == null, "credit line untouched");
        Lyrics.Line a1 = ll.get(1);
        eq(1150L, a1.wt[0], "words moved by the median offset (200 and 100 → 150)");
        check(Math.abs(WordLyrics.fraction(a1, 1150) - 0f) < 1e-4, "fraction at start 0");
        check(Math.abs(WordLyrics.fraction(a1, 1400) - 0.125f) < 1e-3, "fraction mid first word (4 characters with the ！)");
        check(Math.abs(WordLyrics.fraction(a1, 1650) - 0.25f) < 1e-3, "fraction after first word");
        check(Math.abs(WordLyrics.fraction(a1, 2650) - 0.625f) < 1e-3, "fraction mid last word");
        eq(1f, WordLyrics.fraction(a1, 9999), "fraction after the line");
        eq(-1f, WordLyrics.fraction(ll.get(0), 100), "no words → -1");
        eq(4150L, ll.get(2).wt[0], "second line on the same offset");
        // gap between words keeps the fill still
        List<Lyrics.Line> lg = new ArrayList<Lyrics.Line>();
        lg.add(new Lyrics.Line(0, "甲乙"));
        WordLyrics.attach(lg, WordLyrics.parseQrc("[0,3000]甲(0,500)乙(2000,500)"), cc);
        check(Math.abs(WordLyrics.fraction(lg.get(0), 1200) - 0.5f) < 1e-4, "pause between words");

        // another copy of the song: 5 s earlier, lines broken differently, one character written differently
        List<Lyrics.Line> ours = new ArrayList<Lyrics.Line>();
        ours.add(new Lyrics.Line(15000, "第一句歌詞在這裡"));
        ours.add(new Lyrics.Line(18000, "第二句歌詞也在這裡"));
        ours.add(new Lyrics.Line(21000, "第三句和第四句連在一起"));
        ours.add(new Lyrics.Line(25000, "第五句"));
        ours.add(new Lyrics.Line(26500, "分開寫"));
        ours.add(new Lyrics.Line(29000, "最後一句有個錯字喔"));
        StringBuilder their = new StringBuilder();
        their.append(wline(10000, "第一句歌词在这里", 300)).append(wline(13000, "第二句歌词也在这里", 300))
                .append(wline(16000, "第三句和", 300)).append(wline(17500, "第四句连在一起", 300))
                .append("[20000,3000]第(20000,300)五(20300,300)句(20600,300)分(21500,300)开(21800,300)写(22100,300)\n")
                .append(wline(24000, "最后一句有个错字哦", 300));
        List<WordLyrics.WLine> theirW = WordLyrics.parseQrc(their.toString());
        eq(6, WordLyrics.attach(ours, theirW, cc), "every line finds its words in the other copy");
        eq(15000L, ours.get(0).wt[0], "5 s offset between the copies");
        eq(21000L, ours.get(2).wt[0], "our line = two of their lines");
        check(Math.abs(WordLyrics.fraction(ours.get(2), 22500 + 150) - (4.5f / 11)) < 1e-3, "… and runs on into the second one");
        eq(25000L, ours.get(3).wt[0], "their line = two of ours (first half)");
        eq(26500L, ours.get(4).wt[0], "their line = two of ours (second half)");
        Lyrics.Line fz = ours.get(5);
        check(fz.wt != null && fz.wt[0] == 29000L, "a line with one different character still matches");
        check(Math.abs(WordLyrics.fraction(fz, 31400 - 1) - 8f / 9) < 5e-3 && WordLyrics.fraction(fz, 31400) == 1f, "… its last character just completes the line");
        eq(6, WordLyrics.coverage(ours, theirW, cc), "coverage counts without touching the lines");

        // repeated lines are told apart by time, not by order
        List<Lyrics.Line> rep = new ArrayList<Lyrics.Line>();
        rep.add(new Lyrics.Line(10000, "啦啦啦啦"));
        rep.add(new Lyrics.Line(12000, "啦啦啦啦"));
        rep.add(new Lyrics.Line(14000, "獨一無二的句子"));
        rep.add(new Lyrics.Line(16000, "啦啦啦啦"));
        String repW = wline(10000, "啦啦啦啦", 400) + wline(12000, "啦啦啦啦", 400) + wline(14000, "独一无二的句子", 200) + wline(16000, "啦啦啦啦", 400);
        eq(4, WordLyrics.attach(rep, WordLyrics.parseQrc(repW), cc), "repeated lines all attach");
        check(rep.get(0).wt[0] == 10000L && rep.get(1).wt[0] == 12000L && rep.get(3).wt[0] == 16000L, "each repetition takes its own words");
        // … also when the other copy leaves one repetition out
        String repW2 = wline(10000, "啦啦啦啦", 400) + wline(14000, "独一无二的句子", 200) + wline(16000, "啦啦啦啦", 400);
        eq(3, WordLyrics.attach(rep, WordLyrics.parseQrc(repW2), cc), "a repetition missing in the other copy");
        check(rep.get(1).wt == null && rep.get(3).wt[0] == 16000L, "… leaves that line alone and does not shift the rest");

        // a different song
        List<Lyrics.Line> base2 = new ArrayList<Lyrics.Line>();
        base2.add(new Lyrics.Line(10000, "第一句"));
        base2.add(new Lyrics.Line(12000, "第二句"));
        base2.add(new Lyrics.Line(14000, "第三句"));
        base2.add(new Lyrics.Line(16000, "不一樣"));
        eq(0, WordLyrics.coverage(base2, WordLyrics.parseQrc(wline(10000, "完全是", 300) + wline(12000, "别的歌", 300) + wline(14000, "没关系", 300)), cc), "a different song matches nothing");
        eq(3, WordLyrics.coverage(base2, WordLyrics.parseQrc(wline(9000, "第一句", 300) + wline(11000, "第二句", 300) + wline(13000, "第三句", 300) + wline(15000, "别的", 300)), cc), "short lines pair up in order when nothing is unique enough");
        eq(4, WordLyrics.singable(base2, cc), "singable lines");

        // status line
        eq("逐字歌詞：QQ音樂（32/40 行）", WordLyrics.describe("qq", 32, 40, "", false), "describe: found");
        eq("逐字歌詞：尋找中…", WordLyrics.describe("", 0, 40, "", true), "describe: searching");
        eq("逐字歌詞：沒有（網易雲 這首沒有逐字、QQ音樂 找不到這首歌、酷狗 歌詞對不上（5/40 行）、Musixmatch 連線失敗（HTTP 401））",
                WordLyrics.describe("", 0, 40, "netease=none;qq=nosong;kugou=diff:5/40;musixmatch=err:HTTP 401", false), "describe: per-source reasons");
        eq("", WordLyrics.describe("", 0, 40, "", false), "describe: nothing to say");

        // the repository: wlrc from the source is cached and attached; NetEase lyrics borrow from QQ
        File dirW = new File(tmp, "words");
        String wq = "[1000,1000]第(1000,300)一(1300,300)句(1600,400)\n[3000,1000]第(3000,300)二(3300,300)句(3600,400)\n[5000,1000]第(5000,300)三(5300,300)句(5600,400)\n";
        RawLyrics qqHit = RawLyrics.of("qq", "[00:01.00]第一句\n[00:03.00]第二句\n[00:05.00]第三句", "", "歌", "人");
        qqHit.wlrc = wq;
        LyricsRepository rw = new LyricsRepository(dirW, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        rw.setExtraSources(new FakeSource("qq", calls, qqHit), new FakeSource("kugou", calls, null));
        rw.setResolver(null);
        TrackInfo tw2 = new TrackInfo("歌", "人", "", 0, "x");
        LyricsRepository.Result rwr = rw.loadSync(tw2, new LyricsRepository.Options());
        check(rwr.status == LyricsRepository.Result.FOUND && rwr.lyrics.hasWords(), "qq words attached on load");
        LyricsRepository.Result rwc = rw.loadSync(tw2, new LyricsRepository.Options());
        check(rwc.lyrics != null && rwc.lyrics.hasWords() && rwc.lyrics.wordFraction(0, 1300) > 0.3f, "words survive the cache");

        File dirB = new File(tmp, "borrow");
        RawLyrics neHit = RawLyrics.of("netease", "[00:02.00]第一句\n[00:04.00]第二句\n[00:06.00]第三句\n[00:08.00]第四句", "", "歌", "人");
        WordFake wf = new WordFake("qq", wq);
        LyricsRepository rbw0 = new LyricsRepository(dirB, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, neHit));
        rbw0.setExtraSources(wf, new FakeSource("kugou", calls, null));
        rbw0.setResolver(null);
        LyricsRepository.Result rbr = rbw0.loadSync(tw2, new LyricsRepository.Options());
        check(rbr.status == LyricsRepository.Result.FOUND && "netease".equals(rbr.lyrics.source) && !rbr.lyrics.hasWords(), "netease lyrics start without words");
        LyricsRepository.Result rbw = rbw0.findWordsSync(tw2, new LyricsRepository.Options());
        check(rbw.status == LyricsRepository.Result.FOUND && rbw.lyrics.hasWords() && rbw.lyrics.lines.get(0).wt[0] == 2000L, "borrowed words on our times");
        check(rbw.lyrics.lines.get(3).wt == null, "unmatched line keeps even fill");
        int fetches = wf.fetches;
        check(rbw0.loadSync(tw2, new LyricsRepository.Options()).lyrics.hasWords(), "borrowed words cached");
        eq(LyricsRepository.Result.NOT_FOUND, rbw0.findWordsSync(tw2, new LyricsRepository.Options()).status, "no second word search");
        eq(fetches, wf.fetches, "word source not asked again");

        File dirN = new File(tmp, "noborrow");
        WordFake wf2 = new WordFake("qq", "[1000,1000]完(1000,500)全(1500,500)\n[3000,1000]不(3000,500)同(3500,500)\n");
        LyricsRepository rn = new LyricsRepository(dirN, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, neHit));
        rn.setExtraSources(wf2, new FakeSource("kugou", calls, null));
        rn.setResolver(null);
        rn.loadSync(tw2, new LyricsRepository.Options());
        eq(LyricsRepository.Result.NOT_FOUND, rn.findWordsSync(tw2, new LyricsRepository.Options()).status, "different song's words rejected");
        int f2 = wf2.fetches;
        rn.findWordsSync(tw2, new LyricsRepository.Options());
        eq(f2, wf2.fetches, "failed word search remembered");


        // ---------------- more word sources: NetEase YRC (eapi), Musixmatch richsync
        String yrc = "{\"t\":0,\"c\":[{\"tx\":\"作词: \"},{\"tx\":\"某某\"}]}\n"
                + "[16210,3460](16210,670,0)还(16880,410,0)没(17290,2380,0)好\n"
                + "[20000,1500](20000,500,0)(Oh(20500,1000,0) yeah)\n";
        eq("[16210,3460]还(16210,670)没(16880,410)好(17290,2380)\n[20000,1500](Oh(20000,500) yeah)(20500,1000)\n",
                WordLyrics.yrcToQrc(yrc), "yrc → qrc (credits skipped, parentheses kept)");
        eq("(Oh yeah)", WordLyrics.parseQrc(WordLyrics.yrcToQrc(yrc)).get(1).text(), "yrc words round-trip through qrc");
        String neBody = new org.json.JSONObject().put("code", 200)
                .put("lrc", new org.json.JSONObject().put("lyric", "[00:16.21]还没好"))
                .put("yrc", new org.json.JSONObject().put("lyric", yrc)).toString();
        check(NeteaseSource.parseWords(neBody).startsWith("[16210,3460]还(16210,670)"), "netease song/lyric/v1 yrc");
        eq("", NeteaseSource.parseWords("{\"code\":200,\"lrc\":{\"lyric\":\"[00:01.00]x\"}}"), "netease without yrc");
        String ep = NeteaseEapi.params("/api/song/lyric/v1", "{\"id\":\"1\"}");
        check(ep.matches("[0-9A-F]+") && ep.length() % 32 == 0, "eapi params hex");
        String epd = NeteaseEapi.decryptParams(ep);
        eq("/api/song/lyric/v1" + NeteaseEapi.SEP + "{\"id\":\"1\"}" + NeteaseEapi.SEP
                + NeteaseEapi.md5Hex("nobody/api/song/lyric/v1use{\"id\":\"1\"}md5forencrypt"), epd, "eapi params layout");
        eq("900150983cd24fb0d6963f7d28e17f72", NeteaseEapi.md5Hex("abc"), "md5");

        String mmToken = "{\"message\":{\"header\":{\"status_code\":200},\"body\":{\"user_token\":\"2203abc\"}}}";
        eq("2203abc", MusixmatchSource.parseToken(mmToken), "musixmatch token");
        check(!MusixmatchSource.usable("0000") && !MusixmatchSource.usable("UpgradeOnlyUpgradeOnly") && MusixmatchSource.usable("2203abc"), "musixmatch token validity");
        eq(401, MusixmatchSource.status("{\"message\":{\"header\":{\"status_code\":401,\"hint\":\"renew\"},\"body\":\"\"}}"), "musixmatch status");
        eq("renew", MusixmatchSource.hint("{\"message\":{\"header\":{\"status_code\":401,\"hint\":\"renew\"},\"body\":\"\"}}"), "musixmatch hint");
        String mmSearch = "{\"message\":{\"header\":{\"status_code\":200},\"body\":{\"track_list\":["
                + "{\"track\":{\"track_id\":111,\"track_name\":\"Song\",\"artist_name\":\"Band\",\"album_name\":\"LP\",\"track_length\":200,\"has_richsync\":1,\"instrumental\":0}},"
                + "{\"track\":{\"track_id\":222,\"track_name\":\"Song\",\"artist_name\":\"Band\",\"track_length\":200,\"has_richsync\":0}}]}}}";
        List<Candidate> mmc = MusixmatchSource.parseSearch(mmSearch);
        check(mmc.size() == 1 && "111".equals(mmc.get(0).id) && mmc.get(0).durationMs == 200000L && "Band".equals(mmc.get(0).artist), "musixmatch search keeps richsync tracks");
        String rich = "[{\"ts\":1.5,\"te\":3.0,\"l\":[{\"c\":\"Hello\",\"o\":0},{\"c\":\" \",\"o\":0.6},{\"c\":\"world\",\"o\":0.7}],\"x\":\"Hello world\"},"
                + "{\"ts\":4.0,\"te\":5.0,\"l\":[{\"c\":\"Bye\",\"o\":0.1}],\"x\":\"Bye\"}]";
        String mmBody = new org.json.JSONObject().put("message", new org.json.JSONObject()
                .put("header", new org.json.JSONObject().put("status_code", 200))
                .put("body", new org.json.JSONObject().put("macro_calls", new org.json.JSONObject()
                        .put("track.richsync.get", new org.json.JSONObject().put("message", new org.json.JSONObject()
                                .put("header", new org.json.JSONObject().put("status_code", 200))
                                .put("body", new org.json.JSONObject().put("richsync", new org.json.JSONObject().put("richsync_body", rich)))))))).toString();
        eq("[1500,1500]Hello(1500,600) (2100,100)world(2200,800)\n[4000,1000]Bye(4100,900)\n", MusixmatchSource.parseWords(mmBody), "musixmatch richsync → qrc");
        eq("", MusixmatchSource.parseWords("{\"message\":{\"header\":{\"status_code\":200},\"body\":{\"macro_calls\":{\"track.richsync.get\":{\"message\":{\"header\":{\"status_code\":404},\"body\":\"\"}}}}}}"), "musixmatch no richsync");
        List<Lyrics.Line> enL = new ArrayList<Lyrics.Line>();
        enL.add(new Lyrics.Line(1600, "Hello, world!"));
        enL.add(new Lyrics.Line(4000, "BYE"));
        WordLyrics.attach(enL, WordLyrics.parseQrc(MusixmatchSource.parseWords(mmBody)), cc);
        check(enL.get(0).wt != null && enL.get(1).wt != null && enL.get(0).wt[0] == 1600L, "english words attach despite punctuation/case");

        // finder: extra word sources are tried after the lyric sources; old "nothing found" is retried
        File dirX = new File(tmp, "extraw");
        WordFake noneW = new WordFake("qq", "");
        WordFake extra = new WordFake("mm", wq);
        LyricsRepository rx = new LyricsRepository(dirX, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, neHit));
        rx.setExtraSources(noneW, new FakeSource("kugou", calls, null));
        rx.setResolver(null);
        rx.loadSync(tw2, new LyricsRepository.Options());
        eq(LyricsRepository.Result.NOT_FOUND, rx.findWordsSync(tw2, new LyricsRepository.Options()).status, "nothing without the extra source");
        File[] fx = dirX.listFiles();
        String bx = new String(java.nio.file.Files.readAllBytes(fx[0].toPath()), "UTF-8");
        check(bx.contains("\"wv\":3") && bx.contains("\"wlog\":\"qq=none\""), "words version and log stored");
        java.nio.file.Files.write(fx[0].toPath(), bx.replace(",\"wv\":3", "").replace("\"wv\":3,", "").getBytes("UTF-8"));
        rx.setWordSources(extra);
        LyricsRepository.Result rxw = rx.findWordsSync(tw2, new LyricsRepository.Options());
        check(rxw.status == LyricsRepository.Result.FOUND && rxw.lyrics.hasWords() && extra.fetches == 1, "old miss retried with the new source");


        // ---------------- 1.6.2: the finder asks for the very song first, explains itself, and forgets failures
        check("musixmatch".equals(rxw.lyrics.wordSource) || "mm".equals(rxw.lyrics.wordSource), "word source recorded");
        eq("逐字歌詞：mm（3/4 行）", WordLyrics.describe(rxw.lyrics.wordSource, rxw.lyrics.wordLineCount(), rxw.lyrics.textLineCount(), rxw.lyrics.wordLog, false), "status of borrowed words");

        File dirS = new File(tmp, "sid");
        RawLyrics neSid = RawLyrics.of("netease", "[00:02.00]第一句\n[00:04.00]第二句\n[00:06.00]第三句\n[00:08.00]第四句", "", "歌", "人");
        neSid.sid = "777";
        WordFake neW = new WordFake("netease", "");
        neW.lyrics = neSid;
        neW.byId.put("777", wq);
        LyricsRepository rs = new LyricsRepository(dirS, direct, direct, poster, cc, new FakeSource("lrclib", calls, null), neW);
        rs.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        rs.setResolver(null);
        rs.loadSync(tw2, new LyricsRepository.Options());
        LyricsRepository.Result rsw = rs.findWordsSync(tw2, new LyricsRepository.Options());
        check(rsw.status == LyricsRepository.Result.FOUND && rsw.lyrics.hasWords(), "words of the very song the lyrics came from");
        eq("[777]", neW.fetched.toString(), "… asked by its id, without a search");
        eq("netease", rsw.lyrics.wordSource, "… and credited to that source");

        // a source that cannot be reached: nothing is remembered when all fail, a short retry when some do
        File dirWe = new File(tmp, "werr");
        WordFake down = new WordFake("qq", wq);
        down.fail = true;
        LyricsRepository re = new LyricsRepository(dirWe, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, neHit));
        re.setExtraSources(down, new FakeSource("kugou", calls, null));
        re.setResolver(null);
        re.loadSync(tw2, new LyricsRepository.Options());
        LyricsRepository.Result ree = re.findWordsSync(tw2, new LyricsRepository.Options());
        check(ree.status == LyricsRepository.Result.NOT_FOUND && ree.message.startsWith("qq=err:"), "unreachable source reported");
        String be = new String(java.nio.file.Files.readAllBytes(dirWe.listFiles()[0].toPath()), "UTF-8");
        check(!be.contains("wtried"), "… and not remembered as a miss");
        down.fail = false;
        check(re.findWordsSync(tw2, new LyricsRepository.Options()).status == LyricsRepository.Result.FOUND, "… so the next play finds the words");

        File dirE2 = new File(tmp, "werr2");
        WordFake down2 = new WordFake("qq", wq);
        down2.fail = true;
        WordFake noneK = new WordFake("kugou", "");
        LyricsRepository re2 = new LyricsRepository(dirE2, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, neHit));
        re2.setExtraSources(down2, noneK);
        re2.setResolver(null);
        re2.loadSync(tw2, new LyricsRepository.Options());
        LyricsRepository.Result re2r = re2.findWordsSync(tw2, new LyricsRepository.Options());
        eq(LyricsRepository.Result.NOT_FOUND, re2r.status, "one source down, the other has nothing");
        check(re2r.message.contains("qq=err:") && re2r.message.endsWith("kugou=none"), "log names both");
        String be2 = new String(java.nio.file.Files.readAllBytes(dirE2.listFiles()[0].toPath()), "UTF-8");
        check(be2.contains("\"werr\":true") && be2.contains("wtried"), "remembered only as a short-lived miss");
        LyricsRepository.Result lg2 = re2.loadSync(tw2, new LyricsRepository.Options());
        check(lg2.lyrics.wordLog.contains("kugou=none") && lg2.lyrics.wordSource.isEmpty(), "the log travels with the cached lyrics");

        // the words of a different song: said so in the log
        check(rn.loadSync(tw2, new LyricsRepository.Options()).lyrics.wordLog.equals("qq=diff:0/4"), "mismatch logged");

        // QQ desktop search (musicu.fcg)
        String qd = "{\"code\":0,\"req_1\":{\"code\":0,\"data\":{\"code\":0,\"body\":{\"song\":{\"list\":["
                + "{\"id\":97773,\"mid\":\"0039MnYb0qxYhV\",\"name\":\"晴天\",\"title\":\"<em>晴天</em>\",\"interval\":269,"
                + "\"singer\":[{\"name\":\"周杰伦\"}],\"album\":{\"name\":\"叶惠美\"},"
                + "\"grp\":[{\"id\":5,\"mid\":\"LIVEMID\",\"name\":\"晴天 (Live)\",\"interval\":300,\"singer\":[{\"name\":\"周杰伦\"}],\"album\":{\"title\":\"演唱会\"}}]}"
                + "]}}}}}";
        List<Candidate> qdc = QqMusicSource.parseDesktopSearch(qd);
        check(qdc.size() == 2 && "0039MnYb0qxYhV".equals(qdc.get(0).id) && "97773".equals(qdc.get(0).numId)
                && "晴天".equals(qdc.get(0).title) && "周杰伦".equals(qdc.get(0).artist) && qdc.get(0).durationMs == 269000L
                && "叶惠美".equals(qdc.get(0).album), "qq desktop search");
        check("LIVEMID".equals(qdc.get(1).id) && "演唱会".equals(qdc.get(1).album), "qq desktop search: other versions (grp)");
        eq(0, QqMusicSource.parseDesktopSearch("{\"code\":0,\"req_1\":{\"code\":2001,\"data\":{}}}").size(), "qq desktop search error code");
        Candidate fromS = LyricsRepository.fromSid("qq", "MID|123");
        check("MID".equals(fromS.id) && "123".equals(fromS.numId), "qq sid → candidate");

        // NetEase: YRC that comes with the lyric answer is taken
        Candidate yrcCand = new Candidate();
        yrcCand.id = "1";
        yrcCand.title = "歌";
        RawLyrics ny = NeteaseSource.parseLyric(new org.json.JSONObject().put("code", 200)
                .put("lrc", new org.json.JSONObject().put("lyric", "[00:16.21]还没好\n[00:20.00](Oh yeah)"))
                .put("yrc", new org.json.JSONObject().put("lyric", yrc)).toString(), yrcCand);
        check(ny != null && ny.wlrc.startsWith("[16210,3460]") && "netease".equals(ny.wsource), "netease lyric answer with yrc");
        eq(200, NeteaseSource.codeOf("{\"code\":200}"), "netease code");
        eq(-462, NeteaseSource.codeOf("{\"code\":-462,\"message\":\"x\"}"), "netease error code");
        eq(Integer.MIN_VALUE, NeteaseSource.codeOf("<html>"), "netease not json");
        eq(0, MusixmatchSource.trackCount("{\"message\":{\"header\":{\"status_code\":200},\"body\":{\"track_list\":[]}}}"), "musixmatch empty answer");
        eq(2, MusixmatchSource.trackCount(mmSearch), "musixmatch track count");

        // saved lyrics are served without any search
        int savedCalls = calls[0];
        LyricsRepository.Result sv = rw.cached(tw2, new LyricsRepository.Options());
        check(sv != null && sv.status == LyricsRepository.Result.FOUND && sv.lyrics.hasWords() && calls[0] == savedCalls, "cached(): saved lyrics, no source asked");
        check(rw.cached(new TrackInfo("沒播過", "誰", "", 0, "x"), new LyricsRepository.Options()) == null, "cached(): unknown song");


        // ---------------- 1.6.4: one translation / romaji line of another copy over several of our lines (text invented)
        // romaji split where the text breaks
        String[] rsp = RomajiSplitter.split("「行こうよ」と手をつなぐこの毎日が続くように",
                "i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni", new int[]{12});
        check(rsp != null && "i ko u yo to te wo tsu na gu".equals(rsp[0]) && "ko no ma i ni chi ga tsu zu ku yo u ni".equals(rsp[1]), "romaji split after a kana");
        rsp = RomajiSplitter.split("閉じた目さえ鮮やかに照らすために", "to ji ta me sa e a za ya ka ni te ra su ta me ni", new int[]{10});
        check(rsp != null && "to ji ta me sa e a za ya ka ni".equals(rsp[0]) && "te ra su ta me ni".equals(rsp[1]), "romaji split before a kanji");
        rsp = RomajiSplitter.split("「帰りたい」って泣き出したんだ", "「ka e ri ta i」 tte na ki da shi ta n da", new int[]{8});
        check(rsp != null && "「ka e ri ta i」 tte".equals(rsp[0]) && "na ki da shi ta n da".equals(rsp[1]), "brackets and っ (tte)");
        rsp = RomajiSplitter.split("きっと僕らはすれ違うことも", "ki 't to bo ku ra wa su re chi ga u ko to mo", new int[]{6});
        check(rsp != null && "ki 't to bo ku ra wa".equals(rsp[0]) && "su re chi ga u ko to mo".equals(rsp[1]), "QQ style っ ('t)");
        rsp = RomajiSplitter.split("閉じた目さえ鮮やかに照らすために", "tojitamesaeazayakaniterasutameni", new int[]{10});
        check(rsp != null && "tojitamesaeazayakani".equals(rsp[0]) && "terasutameni".equals(rsp[1]), "romaji without spaces");
        rsp = RomajiSplitter.split("ファンタジーティータイム", "fan ta jii tii ta i mu", new int[]{6});
        check(rsp != null && "fan ta jii".equals(rsp[0]) && "tii ta i mu".equals(rsp[1]), "katakana, small vowels, ー");
        rsp = RomajiSplitter.split("東京へ行こう", "Tōkyō e ikō", new int[]{3});
        check(rsp != null && "Tōkyō e".equals(rsp[0]) && "ikō".equals(rsp[1]), "macrons");
        rsp = RomajiSplitter.split("Oh baby 君を待つ", "Oh baby ki mi wo ma tsu", new int[]{8});
        check(rsp != null && "Oh baby".equals(rsp[0]) && "ki mi wo ma tsu".equals(rsp[1]), "english words stay as they are");
        rsp = RomajiSplitter.split("あいうえおかきくけこさしすせそ", "a i u e o ka ki ku ke ko sa shi su se so", new int[]{5, 10});
        check(rsp != null && rsp.length == 3 && "ka ki ku ke ko".equals(rsp[1]) && "sa shi su se so".equals(rsp[2]), "three pieces");
        check(RomajiSplitter.split("白い瞳閉じて", "shi ro i hi to mi to ji te", new int[]{3}) == null, "kanji|kanji: no split (can't tell)");
        check(RomajiSplitter.split("君の名前", "a i shi te ru", new int[]{2}) == null, "romaji of another line: no split");
        check(RomajiSplitter.fits("君の名前を呼んでみたい", "ki mi no na ma e wo yo n de mi ta i"), "fits its line");
        check(!RomajiSplitter.fits("君の名前を", "ki mi no na ma e wo yo n de mi ta i"), "does not fit a shorter line");

        // aligning another copy whose lines are longer, shorter, or written a little differently
        String ourLrc = "[00:10.00]「行こうよ」と手をつなぐ\n[00:13.50]この毎日が続くように\n[00:18.00]閉じた目さえ鮮やかに\n"
                + "[00:21.00]照らすために\n[00:23.50]そのために何ができるだろう\n[00:27.00]君の名前を呼んでみたい\n"
                + "[00:35.00]「帰りたい」って\n[00:37.50]泣き出したんだ\n[00:40.00]それからずっと歩いていた\n"
                + "[00:44.00]ラララ 夢を見てた\n[00:48.00]白い瞳\n[00:50.00]閉じて\n";
        String theirLrc = "[00:10.20]「行こうよ」と手をつなぐ この毎日が続くように\n[00:18.20]閉じた目さえ鮮やかに照らすために\n"
                + "[00:23.70]その為に何ができるだろう\n[00:27.20]君の名前を呼んでみたい\n[00:35.20]「帰りたい」って泣き出したんだ\n"
                + "[00:40.20]それからずっと歩いていた\n[00:44.20]ラララ\n[00:45.50]夢を見てた\n[00:48.20]白い瞳閉じて\n";
        String theirT = "[00:10.20]說著「走吧」牽起手 願這些日子能一直延續\n[00:18.20]為了讓閉上的雙眼也能映出鮮明色彩\n"
                + "[00:23.70]為此我能做些什麼呢\n[00:27.20]好想呼喚你的名字\n[00:35.20]哭喊著「好想回去」\n[00:40.20]從那以後我一直走著\n"
                + "[00:44.20]啦啦啦\n[00:45.50]做著夢\n[00:48.20]閉上白色的眼睛\n";
        String theirR = "[00:10.20]i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni\n"
                + "[00:18.20]to ji ta me sa e a za ya ka ni te ra su ta me ni\n[00:23.70]so no ta me ni na ni ga de ki ru da ro u\n"
                + "[00:27.20]ki mi no na ma e wo yo n de mi ta i\n[00:35.20]「ka e ri ta i」 tte na ki da shi ta n da\n"
                + "[00:40.20]so re ka ra zu tto a ru i te i ta\n[00:44.20]ra ra ra\n[00:45.50]yu me wo mi te ta\n[00:48.20]shi ro i hi to mi to ji te\n";
        List<Lyrics.Line> theirs = LrcParser.parse(theirLrc);
        LrcParser.mergeTranslation(theirs, LrcParser.parse(theirT));
        LrcParser.mergeRomaji(theirs, LrcParser.parse(theirR));
        List<Lyrics.Line> ourL = LrcParser.parse(ourLrc);
        eq(12, LrcParser.alignTranslations(ourL, theirs, cc), "every line gets something");
        eq("i ko u yo to te wo tsu na gu", ourL.get(0).roma, "first half: its own romaji");
        eq("ko no ma i ni chi ga tsu zu ku yo u ni", ourL.get(1).roma, "second half: its own romaji");
        eq("說著「走吧」牽起手 願這些日子能一直延續", ourL.get(0).trans, "first half: the phrase's whole translation");
        eq(ourL.get(0).trans, ourL.get(1).trans, "second half: the same whole translation (not split at its space)");
        eq("to ji ta me sa e a za ya ka ni", ourL.get(2).roma, "split before a kanji (1)");
        eq("te ra su ta me ni", ourL.get(3).roma, "split before a kanji (2)");
        eq("為此我能做些什麼呢", ourL.get(4).trans, "a line written a little differently (ために / 為に) still matches");
        eq("so no ta me ni na ni ga de ki ru da ro u", ourL.get(4).roma, "… with its romaji");
        eq("好想呼喚你的名字", ourL.get(5).trans, "one to one");
        eq("「ka e ri ta i」 tte", ourL.get(6).roma, "brackets stay with their half");
        eq("na ki da shi ta n da", ourL.get(7).roma, "second half after って");
        eq("啦啦啦 做著夢", ourL.get(9).trans, "two of their lines in one of ours: joined");
        eq("ra ra ra yu me wo mi te ta", ourL.get(9).roma, "… romaji too");
        eq("shi ro i hi to mi to ji te", ourL.get(10).roma, "can't tell where 瞳|閉 splits: whole romaji");
        eq(ourL.get(10).roma, ourL.get(11).roma, "… on both halves");
        Lyrics shownL = new Lyrics(ourL);
        check(!shownL.repeatsRomaji(1), "fullscreen: each half its own romaji");
        eq("閉上白色的眼睛", ourL.get(10).trans, "a translation without a break: on the first half");
        eq("閉上白色的眼睛", ourL.get(11).trans, "… and on the second (shown under both, like the floating lyrics)");
        check(shownL.repeatsRomaji(11), "fullscreen: unsplit romaji once");
        check(!shownL.repeatsRomaji(5) && !shownL.repeatsRomaji(9), "ordinary lines are not repeats");
        List<Lyrics.Line> chorus = LrcParser.parse("[00:01.00]ラララ\n[00:03.00]ラララ");
        chorus.get(0).roma = "ra ra ra";
        chorus.get(1).roma = "ra ra ra";
        check(!new Lyrics(chorus).repeatsRomaji(1), "the same line sung twice keeps both romaji");

        // older caches: the same romaji and translation on both halves of a phrase → romaji split now
        List<Lyrics.Line> oldC = LrcParser.parse("[00:10.00]「行こうよ」と手をつなぐ\n[00:13.50]この毎日が続くように\n[00:48.00]白い瞳\n[00:50.00]閉じて\n[00:52.00]君の名前を呼んでみたい");
        LrcParser.mergeTranslation(oldC, LrcParser.parse("[00:10.00]T1\n[00:13.50]T1\n[00:48.00]T9\n[00:50.00]T9\n[00:52.00]T4"));
        LrcParser.mergeRomaji(oldC, LrcParser.parse("[00:10.00]i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni\n"
                + "[00:13.50]i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni\n"
                + "[00:48.00]shi ro i hi to mi to ji te\n[00:50.00]shi ro i hi to mi to ji te\n[00:52.00]ki mi no na ma e wo yo n de mi ta i"));
        LrcParser.tidySharedLines(oldC);
        eq("i ko u yo to te wo tsu na gu", oldC.get(0).roma, "old cache: first half");
        eq("ko no ma i ni chi ga tsu zu ku yo u ni", oldC.get(1).roma, "old cache: second half");
        check("T1".equals(oldC.get(0).trans) && "T1".equals(oldC.get(1).trans), "old cache: a translation without a break stays on both halves");
        eq("shi ro i hi to mi to ji te", oldC.get(3).roma, "old cache: unsplittable stays");
        eq("ki mi no na ma e wo yo n de mi ta i", oldC.get(4).roma, "old cache: ordinary line untouched");
        // a source whose romaji / translation line runs on into the next line, which has none
        List<Lyrics.Line> ovf = LrcParser.parse("[00:35.00]「帰りたい」って\n[00:37.50]泣き出したんだ\n[00:40.00]それからずっと歩いていた");
        LrcParser.mergeTranslation(ovf, LrcParser.parse("[00:35.00]T5\n[00:40.00]T6"));
        LrcParser.mergeRomaji(ovf, LrcParser.parse("[00:35.00]「ka e ri ta i」 tte na ki da shi ta n da\n[00:40.00]so re ka ra zu tto a ru i te i ta"));
        LrcParser.tidySharedLines(ovf);
        check("「ka e ri ta i」 tte".equals(ovf.get(0).roma) && "na ki da shi ta n da".equals(ovf.get(1).roma), "run-on romaji split");
        check("T5".equals(ovf.get(1).trans) && "T6".equals(ovf.get(2).trans), "run-on translation carried, next one untouched");
        List<Lyrics.Line> noRun = LrcParser.parse("[00:01.00]君の名前を\n[00:03.00]永遠");
        noRun.get(0).roma = "ki mi no na ma e wo yo n de";
        LrcParser.tidySharedLines(noRun);
        check("ki mi no na ma e wo yo n de".equals(noRun.get(0).roma) && noRun.get(1).roma == null, "a kanji-only next line takes nothing");

        // ---------------- 1.6.5: romaji ending in う / ー before a kanji (text invented); 1.6.6: translations are never split
        rsp = RomajiSplitter.split("あの店はもう閉まっている", "a no mi se wa mo u shi ma tte i ru", new int[]{6});
        check(rsp != null && "a no mi se wa mo u".equals(rsp[0]) && "shi ma tte i ru".equals(rsp[1]), "…もう|閉…: う read as u, not dropped");
        rsp = RomajiSplitter.split("あの店はもう閉まっている", "anomisewamoushimatteiru", new int[]{6});
        check(rsp != null && "anomisewamou".equals(rsp[0]) && "shimatteiru".equals(rsp[1]), "… without spaces too");
        rsp = RomajiSplitter.split("ケーキを食べたにゃもう 眠れそうなくらい", "kee ki wo ta be ta nya mo u ne mu re so u na ku ra i", new int[]{12});
        check(rsp != null && "kee ki wo ta be ta nya mo u".equals(rsp[0]) && "ne mu re so u na ku ra i".equals(rsp[1]), "ー, にゃ, もう|眠");
        rsp = RomajiSplitter.split("スーパー星", "suupaahoshi", new int[]{4});
        check(rsp != null && "suupaa".equals(rsp[0]) && "hoshi".equals(rsp[1]), "ー before a kanji");
        rsp = RomajiSplitter.split("東京へ行こう", "Tōkyō e ikō", new int[]{3});
        check(rsp != null && "ikō".equals(rsp[1]), "う really not written (macron): still fine");
        check(RomajiSplitter.split("白い瞳閉じて", "shi ro i hi to mi to ji te", new int[]{3}) == null, "kanji|kanji still can't be told");

        // cached lyrics: the same translation on both halves of a phrase stays whole on both
        List<Lyrics.Line> sh = LrcParser.parse("[00:01.00]君の名前を呼んでみたい\n[00:05.00]明日もきっと晴れるから\n[00:09.00]ずっとそばにいてほしい\n"
                + "[00:13.00]夢の続きを見ていたい\n[00:17.00]ケーキを食べたにゃもう\n[00:20.00]眠れそうなくらい\n"
                + "[00:23.00]さあ行こう\n[00:25.00]さあ行こうよ\n[00:27.00]眠れない夜\n[00:29.00]眠れない夜に");
        LrcParser.mergeTranslation(sh, LrcParser.parse("[00:01.00]好想呼喚你的名字\n[00:05.00]明天也一定會放晴\n[00:09.00]希望你一直在我身邊\n"
                + "[00:13.00]想繼續看著夢的後續\n[00:17.00]吃了好多蛋糕 已經睏得快睡著了\n[00:20.00]吃了好多蛋糕 已經睏得快睡著了\n"
                + "[00:23.00]來吧 走吧\n[00:25.00]來吧 走吧\n[00:27.00]無法入眠的夜晚\n[00:29.00]無法入眠的夜晚"));
        LrcParser.tidySharedLines(sh);
        eq("吃了好多蛋糕 已經睏得快睡著了", sh.get(4).trans, "cache: a shared translation on the first half");
        eq("吃了好多蛋糕 已經睏得快睡著了", sh.get(5).trans, "cache: … and the same on the second, not split");
        check("來吧 走吧".equals(sh.get(6).trans) && "來吧 走吧".equals(sh.get(7).trans), "cache: two similar lines keep theirs");
        check("無法入眠的夜晚".equals(sh.get(9).trans), "cache: no break, nothing changed");
        eq("好想呼喚你的名字", sh.get(0).trans, "cache: ordinary lines untouched");
        // a romaji line that runs on, with its translation: romaji split, translation whole on both
        List<Lyrics.Line> runOn5 = LrcParser.parse("[00:10.00]あの店はもう\n[00:12.00]閉まっている\n[00:14.00]君の名前を呼んでみたい");
        LrcParser.mergeTranslation(runOn5, LrcParser.parse("[00:10.00]那家店已經 關門了\n[00:14.00]好想呼喚你的名字"));
        LrcParser.mergeRomaji(runOn5, LrcParser.parse("[00:10.00]a no mi se wa mo u shi ma tte i ru\n[00:14.00]ki mi no na ma e wo yo n de mi ta i"));
        LrcParser.tidySharedLines(runOn5);
        check("a no mi se wa mo u".equals(runOn5.get(0).roma) && "shi ma tte i ru".equals(runOn5.get(1).roma), "run-on romaji ending in もう split");
        check("那家店已經 關門了".equals(runOn5.get(0).trans) && "那家店已經 關門了".equals(runOn5.get(1).trans), "… its translation on both lines, whole");

        // the repository: an old cache is matched again once, in the background
        File dirRa = new File(tmp, "realign");
        String ourShort = "[00:10.00]「行こうよ」と手をつなぐ\n[00:13.50]この毎日が続くように\n[00:18.00]閉じた目さえ鮮やかに\n"
                + "[00:21.00]照らすために\n[00:23.50]そのために何ができるだろう\n[00:27.00]君の名前を呼んでみたい\n";
        LyricsRepository rra = new LyricsRepository(dirRa, direct, direct, poster, cc, new FakeSource("lrclib", calls, null),
                new FakeSource("netease", calls, null));
        rra.setExtraSources(new FakeSource("qq", calls, RawLyrics.of("qq", ourShort, "", "テストの歌", "歌い手")), new FakeSource("kugou", calls, null));
        rra.setResolver(null);
        TrackInfo tra = new TrackInfo("テストの歌", "歌い手", "", 0, "x");
        LyricsRepository.Options ora = new LyricsRepository.Options();
        ora.mtMode = "off";
        rra.loadSync(tra, ora);
        File fra = rra.file(tra);
        org.json.JSONObject jra = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(fra.toPath()), "UTF-8"));
        jra.put("tlrc", "[00:10.00]T1\n[00:13.50]T1\n[00:18.00]T2\n[00:21.00]T2\n[00:27.00]T4\n").put("tsource", "netease");
        jra.put("rlrc", "[00:10.00]i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni\n"
                + "[00:13.50]i ko u yo to te wo tsu na gu ko no ma i ni chi ga tsu zu ku yo u ni\n[00:27.00]ki mi no na ma e wo yo n de mi ta i\n").put("rsource", "netease");
        java.nio.file.Files.write(fra.toPath(), jra.toString().getBytes("UTF-8"));
        Lyrics oldL = rra.loadSync(tra, ora).lyrics;
        check(oldL.needsRealign && "ko no ma i ni chi ga tsu zu ku yo u ni".equals(oldL.lines.get(1).roma), "old cache tidied when read, marked for matching again");
        check(oldL.lines.get(4).trans == null, "… the line the old matching missed");
        FakeProvider neP = new FakeProvider("netease", RawLyrics.of("netease", theirLrc, theirT, "テストの歌", "歌い手"));
        neP.raw.rlrc = theirR;
        neP.fail = true;
        rra.setTranslationFinder(new TranslationFinder(neP, null, rra.matcher(), cc));
        LyricsRepository.Result rfail = rra.enrichSync(tra, ora, false);
        check(rfail.status == LyricsRepository.Result.FOUND && rfail.lyrics.needsRealign && rfail.lyrics.hasTranslation(), "offline: old translation kept, tried again later");
        neP.fail = false;
        LyricsRepository.Result rre = rra.enrichSync(tra, ora, false);
        check(rre.status == LyricsRepository.Result.FOUND && !rre.lyrics.needsRealign, "matched again");
        eq("為此我能做些什麼呢", rre.lyrics.lines.get(4).trans, "… now the missed line has its translation");
        eq("te ra su ta me ni", rre.lyrics.lines.get(3).roma, "… and every half its own romaji");
        eq("netease", rre.lyrics.transSource, "translation source");
        int fetchesRa = neP.fetches;
        Lyrics againL = rra.loadSync(tra, ora).lyrics;
        check(!againL.needsRealign && "為此我能做些什麼呢".equals(againL.lines.get(4).trans), "kept in the cache");
        rra.enrichSync(tra, ora, false);
        eq(fetchesRa, neP.fetches, "not matched a third time");
        // matched by 1.6.4 / 1.6.5 (which split translations at their spaces): matched once more
        org.json.JSONObject j165 = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(fra.toPath()), "UTF-8"));
        java.nio.file.Files.write(fra.toPath(), j165.put("ta", 2).toString().getBytes("UTF-8"));
        check(rra.loadSync(tra, ora).lyrics.needsRealign, "a 1.6.5 cache is matched once more");
        LyricsRepository.Result r166 = rra.enrichSync(tra, ora, false);
        check(r166.lyrics != null && !r166.lyrics.needsRealign
                && "說著「走吧」牽起手 願這些日子能一直延續".equals(r166.lyrics.lines.get(1).trans), "… and the second half gets the whole translation");

        // a translation found on QQ Music is credited to QQ Music
        File dirQq = new File(tmp, "qqtrans");
        LyricsRepository rqq = new LyricsRepository(dirQq, direct, direct, poster, cc, new FakeSource("lrclib", calls, null),
                new FakeSource("netease", calls, null));
        rqq.setExtraSources(new FakeSource("qq", calls, RawLyrics.of("kugou", ourShort, "", "テストの歌", "歌い手")), new FakeSource("kugou", calls, null));
        rqq.setResolver(null);
        FakeProvider qqP = new FakeProvider("qq", RawLyrics.of("qq", theirLrc, theirT, "テストの歌", "歌い手"));
        rqq.setTranslationFinder(new TranslationFinder(qqP, null, rqq.matcher(), cc));
        rqq.loadSync(tra, ora);
        LyricsRepository.Result rq = rqq.enrichSync(tra, ora, false);
        check(rq.lyrics != null && "qq".equals(rq.lyrics.transSource) && !rq.lyrics.needsRealign, "found on QQ Music: credited, current matching");


        // ---------------- 1.6.8: English / romanised display titles — the Japanese title is looked up first
        eq("RADWIMPS", new TrackInfo("We'll Be Alright", "RADWIMPS・スマートシャッフル", "", 0, "").artist, "player context after the artist (ja) dropped");
        eq("RADWIMPS", new TrackInfo("x", "RADWIMPS • Smart Shuffle", "", 0, "").artist, "… (en)");
        eq("RADWIMPS", new TrackInfo("x", "RADWIMPS・スマートシャッフルのおすすめ", "", 0, "").artist, "… (longer label)");
        eq("ナオト・インティライミ", new TrackInfo("x", "ナオト・インティライミ", "", 0, "").artist, "a ・ inside a name stays");
        eq("RADWIMPS, 三浦透子", new TrackInfo("x", "RADWIMPS, 三浦透子", "", 0, "").artist, "several artists stay");

        CannedItunes itn = new CannedItunes();
        itn.answers.put("country=us&term=We%27ll+Be+Alright+RADWIMPS", itunesJson(
                new Object[]{1478001234L, "We'll Be Alright (Movie Edit)", "RADWIMPS", "Weathering With You (Complete Version)", 242000L},
                new Object[]{1478001299L, "Grand Escape (Movie Edit)", "RADWIMPS", "Weathering With You (Complete Version)", 181000L}));
        itn.answers.put("lookup?country=jp&id=1478001234", itunesJson(
                new Object[]{1478001234L, "大丈夫 (Movie edit)", "RADWIMPS", "天気の子 complete version", 242000L}));
        itn.answers.put("country=us&term=Plain+Song+Some+Band", itunesJson(
                new Object[]{555L, "Plain Song", "Some Band", "Plain Album", 200000L}));
        itn.answers.put("lookup?country=jp&id=555", itunesJson(new Object[]{555L, "Plain Song", "Some Band", "Plain Album", 200000L}));
        itn.answers.put("country=us&term=Night+Train", itunesJson(
                new Object[]{777L, "Night Train", "Other Group", "Other Album", 230000L}));
        itn.answers.put("lookup?country=jp&id=777", itunesJson(new Object[]{777L, "夜行列車", "別のバンド", "別のアルバム", 230000L}));
        itn.answers.put("country=tw&term=Night+Train", itunesJson(
                new Object[]{778L, "Night Train", "Yoru no Band", "Album", 231000L}));
        itn.answers.put("lookup?country=jp&id=778", itunesJson(new Object[]{778L, "夜の列車", "ヨルノバンド", "アルバム", 231000L}));
        NativeTitleResolver ntr = new NativeTitleResolver(new SongMatcher(cc), itn);
        TrackInfo weBe = new TrackInfo("We'll Be Alright (Movie Edit)", "RADWIMPS・スマートシャッフル", "Weathering With You -Complete Version-", 242300, "com.spotify.music");
        NativeTitleResolver.Result ntRes = ntr.resolve(weBe);
        check(ntRes != null && "大丈夫 (Movie edit)".equals(ntRes.title) && "RADWIMPS".equals(ntRes.artist), "English title → the Japanese one");
        int itnCalls = itn.urls.size();
        ntr.resolve(weBe);
        eq(itnCalls, itn.urls.size(), "asked once, then remembered");
        check(ntr.resolve(new TrackInfo("Plain Song", "Some Band", "", 200000, "")) == null, "an English song: nothing to resolve");
        itnCalls = itn.urls.size();
        check(ntr.resolve(new TrackInfo("大丈夫", "RADWIMPS", "", 242000, "")) == null && itn.urls.size() == itnCalls, "a Japanese title: not looked up");
        NativeTitleResolver.Result ntKana = ntr.resolve(new TrackInfo("Night Train", "ヨルノバンド", "", 231000, ""));
        check(ntKana != null && "夜の列車".equals(ntKana.title), "artist in kana: another band's song of that name skipped, found in the next store");

        // the repository: the Japanese title is searched before the English one
        File dirNt = new File(tmp, "native");
        TitleSource neNt = new TitleSource("netease", "大丈夫", RawLyrics.of("netease", "[00:01.00]一行目\n[00:05.00]二行目\n[00:09.00]三行目\n", "", "大丈夫", "RADWIMPS"));
        LyricsRepository rnt = new LyricsRepository(dirNt, direct, direct, poster, cc, new FakeSource("lrclib", calls, null), neNt);
        rnt.setExtraSources(new FakeSource("qq", calls, null), new FakeSource("kugou", calls, null));
        rnt.setResolver(ntr);
        LyricsRepository.Options ont = new LyricsRepository.Options();
        ont.mtMode = "off";
        LyricsRepository.Result rnt1 = rnt.loadSync(weBe, ont);
        check(rnt1.status == LyricsRepository.Result.FOUND, "found under the Japanese title");
        check(!neNt.asked.isEmpty() && neNt.asked.get(0).startsWith("大丈夫"), "… which was searched first: " + neNt.asked);
        eq(1, neNt.asked.size(), "… so the English title was not even needed");
        // "not found" from an older version is tried again; iTunes being unreachable is not remembered
        TrackInfo lost = new TrackInfo("Lost Song", "Nobody", "", 200000, "");
        java.nio.file.Files.write(rnt.file(lost).toPath(), ("{\"v\":1,\"found\":false,\"time\":" + System.currentTimeMillis() + "}").getBytes("UTF-8"));
        int askedBefore = neNt.asked.size();
        rnt.loadSync(lost, ont);
        check(neNt.asked.size() > askedBefore, "an old 'not found' is searched again");
        askedBefore = neNt.asked.size();
        rnt.loadSync(lost, ont);
        eq(askedBefore, neNt.asked.size(), "a new 'not found' is remembered");
        itn.fail = true;
        TrackInfo offline = new TrackInfo("Far Away Song", "Somebody", "", 210000, "");
        rnt.loadSync(offline, ont);
        askedBefore = neNt.asked.size();
        rnt.loadSync(offline, ont);
        check(neNt.asked.size() > askedBefore, "not found while iTunes was unreachable: tried again next time");
        itn.fail = false;

        // ---------------- 1.7.0: translations / romaji never land on credit lines (text invented)
        for (String cr : new String[]{"词：作家A", "曲：作家A", "编曲：作家B", "作詞：作家A", "作曲 : 作家A", "編曲: 作家B",
                "词曲：作家A", "作詞・作曲：作家A", "和声：歌手C", "混音师：某人", "制作人：某人", "Lyrics by Someone",
                "Composer: Someone", "Music & Lyrics: Someone", "OP: Some Music", "ボーカル：歌い手"}) {
            check(TextNorm.isCreditLine(cr), "credit line: " + cr);
        }
        for (String lyNo : new String[]{"君に会いたくなってしまった", "歌って：もう一度", "Say: I love you", "Stop: don't go",
                "子供の頃：", "世界を見ていた", "Love me tender", "ラララ"}) {
            check(!TextNorm.isCreditLine(lyNo), "not a credit line: " + lyNo);
        }
        String crLrc = "[00:00.00]テストの歌 - 歌い手\n[00:00.50]词：作家A\n[00:01.00]曲：作家A\n[00:01.50]编曲：作家B\n"
                + "[00:02.00]君に会いたくなってしまった\n[00:06.00]世界を見ていた\n";
        List<Lyrics.Line> crL = LrcParser.parse(crLrc);
        LrcParser.mergeTranslation(crL, LrcParser.parse("[00:01.00]我想見你了\n[00:06.00]我看著世界\n"));
        LrcParser.mergeRomaji(crL, LrcParser.parse("[00:01.00]ki mi ni a i ta ku na tte shi ma tta\n[00:06.00]se ka i wo mi te i ta\n"));
        check(crL.get(2).trans == null && crL.get(2).roma == null, "the 曲 line takes nothing although the times match");
        eq("我想見你了", crL.get(4).trans, "… the first sung line gets its translation");
        eq("ki mi ni a i ta ku na tte shi ma tta", crL.get(4).roma, "… and its romaji");
        eq("我看著世界", crL.get(5).trans, "the rest as before");
        // credits spread over several seconds: still the first sung line
        List<Lyrics.Line> crW = LrcParser.parse("[00:00.00]テストの歌 - 歌い手\n[00:01.50]词：作家A\n[00:03.00]曲：作家A\n"
                + "[00:04.50]编曲：作家B\n[00:06.00]君に会いたくなってしまった\n[00:10.00]世界を見ていた\n");
        LrcParser.mergeTranslation(crW, LrcParser.parse("[00:03.00]我想見你了\n[00:10.00]我看著世界\n"));
        check(crW.get(2).trans == null && "我想見你了".equals(crW.get(4).trans), "a translation 3 s early on the credits → the first sung line");
        // the first sung line with a translation of its own keeps it; one before the credits stays out
        List<Lyrics.Line> crK = LrcParser.parse(crLrc);
        LrcParser.mergeTranslation(crK, LrcParser.parse("[00:00.00]測試之歌 - 歌手\n[00:02.00]我想見你了\n[00:06.00]我看著世界\n"));
        check(crK.get(0).trans == null && "我想見你了".equals(crK.get(4).trans), "the title's translation does not move onto the first line");
        // no credits: nothing moves further than before
        List<Lyrics.Line> noCr = LrcParser.parse("[00:05.00]君に会いたくなってしまった\n[00:09.00]世界を見ていた\n");
        LrcParser.mergeTranslation(noCr, LrcParser.parse("[00:02.00]前奏\n[00:09.00]我看著世界\n"));
        check(noCr.get(0).trans == null, "without credits an early line of theirs stays out");
        // another copy that times its credits differently: our credit lines get nothing from it
        List<Lyrics.Line> crTheirs = LrcParser.parse("[00:00.00]作词 : 作家A\n[00:01.00]作曲 : 作家A\n[00:02.00]君に会いたくなってしまった\n"
                + "[00:06.00]世界を見ていた\n[00:10.00]夢の続きを見ていたい\n[00:14.00]明日もきっと晴れるから\n");
        LrcParser.mergeTranslation(crTheirs, LrcParser.parse("[00:01.00]我想見你了\n[00:06.00]我看著世界\n[00:10.00]想繼續看著夢的後續\n[00:14.00]明天也一定會放晴\n"));
        List<Lyrics.Line> crOurs = LrcParser.parse(crLrc + "[00:10.00]夢の続きを見ていたい\n[00:14.00]明日もきっと晴れるから\n");
        LrcParser.alignTranslations(crOurs, crTheirs, cc);
        check(crOurs.get(2).trans == null && crOurs.get(1).trans == null, "our credit lines take nothing from another copy");
        eq("我想見你了", crOurs.get(4).trans, "… the first sung line does");

        // translation lines a little off in time (a translator's timing) still attach, in order
        List<Lyrics.Line> offB = LrcParser.parse("[00:10.00]一行目\n[00:12.00]二行目\n[00:14.00]三行目\n[00:16.00]四行目");
        LrcParser.mergeTranslation(offB, LrcParser.parse("[00:10.00]第一行\n[00:12.60]第二行\n[00:14.00]第三行\n[00:16.90]第四行"));
        check("第二行".equals(offB.get(1).trans) && "第四行".equals(offB.get(3).trans) && "第三行".equals(offB.get(2).trans), "translations up to 1 s off attach");
        List<Lyrics.Line> offC = LrcParser.parse("[00:10.00]一行目\n[00:12.00]二行目\n[00:13.00]三行目");
        LrcParser.mergeTranslation(offC, LrcParser.parse("[00:10.00]第一行\n[00:12.70]第三行"));
        check(offC.get(1).trans == null && "第三行".equals(offC.get(2).trans), "… to the nearer line, never two");
        List<Lyrics.Line> offD = LrcParser.parse("[00:10.00]一行目\n[00:12.00]二行目");
        LrcParser.mergeTranslation(offD, LrcParser.parse("[00:10.00]第一行\n[00:13.50]太遠了"));
        check(offD.get(1).trans == null, "… not when more than 1 s off");
        List<Lyrics.Line> offE = LrcParser.parse("[00:10.00]一行目\n[00:12.00]二行目\n[00:14.00]三行目");
        LrcParser.mergeTranslation(offE, LrcParser.parse("[00:10.00]第一行\n[00:11.50]亂序\n[00:14.00]第三行"));
        eq("亂序", offE.get(1).trans, "in order between its neighbours");

        matchTests(cc);
        plainTests(cc, new File(tmp, "plain"), direct, poster);

        System.out.println("passed " + passed + ", failed " + failed);
        if (failed > 0) System.exit(1);
    }

    static Candidate cand(String title, String artist, String album, long dur, int rank) {
        Candidate c = new Candidate();
        c.source = "qq";
        c.id = title + "|" + artist + "|" + rank;
        c.title = title;
        c.artist = artist;
        c.album = album;
        c.durationMs = dur;
        c.rank = rank;
        return c;
    }

    // 1.7.1: a song of the same name by another artist is not taken
    static void matchTests(ChineseConverter cc) {
        SongMatcher m = new SongMatcher(cc);
        TrackInfo po = new TrackInfo("Something New", "the Po", "Something New", 169333, "com.spotify.music");
        String[] q = po.queries().get(0);
        // the reported case: a single of the same name by someone else, 12 s shorter, first in the list
        List<Candidate> l = new ArrayList<Candidate>();
        l.add(cand("Something New", "马思唯", "Something New", 157000, 0));
        check(m.rank(l, q, po).isEmpty(), "same title, other artist in another script, 12 s off: rejected");
        l.add(cand("Something New", "the Po", "Something New", 169000, 1));
        List<Candidate> r = m.rank(l, q, po);
        check(r.size() == 1 && "the Po".equals(r.get(0).artist), "… the right artist taken instead");
        List<Candidate> other = new ArrayList<Candidate>();
        other.add(cand("Something New", "The Polar Lights", "Something New", 169500, 0));
        check(m.rank(other, q, po).isEmpty(), "same script, clearly another artist: rejected even with the same length");
        List<Candidate> zh = new ArrayList<Candidate>();
        zh.add(cand("晴天測試", "某甲", "", 200000, 0));
        check(m.best(zh, "晴天測試", "某乙", 200000) == null, "Chinese names that differ: rejected");
        zh.set(0, cand("晴天測試", "某乙", "", 200000, 0));
        check(m.best(zh, "晴天測試", "某乙", 200000) != null, "… the same name is taken");
        List<Candidate> sc = new ArrayList<Candidate>();
        sc.add(cand("夜曲测试", "测试歌手", "", 200000, 0));
        check(m.best(sc, "夜曲測試", "測試歌手", 200000) != null, "simplified / traditional names are the same artist");

        // names in different scripts: an exact title and the same length still count (米津玄師 / Kenshi Yonezu)
        List<Candidate> cross = new ArrayList<Candidate>();
        cross.add(cand("Lemon Test", "米津测试", "", 255500, 0));
        check(m.best(cross, "Lemon Test", "Kenshi Tesuto", 255000) != null, "other script, same title and length: taken");
        cross.set(0, cand("Lemon Test", "米津测试", "", 262000, 0));
        check(m.best(cross, "Lemon Test", "Kenshi Tesuto", 255000) == null, "… 7 s off: not");
        cross.set(0, cand("Lemon Tests", "米津测试", "", 255000, 0));
        check(m.best(cross, "Lemon Test Remix", "Kenshi Tesuto", 255000) == null, "… a different title: not");
        // no artist to compare: as before
        List<Candidate> unk = new ArrayList<Candidate>();
        unk.add(cand("Lemon Test", "米津测试", "", 260000, 0));
        check(m.best(unk, "Lemon Test", "<unknown>", 255000) != null, "player without artist (<unknown>): title + length decide");
        check(m.best(unk, "Lemon Test", "Various Artists", 255000) != null, "… Various Artists counts as no artist");
        check(SongMatcher.noArtist("未知歌手") && SongMatcher.noArtist("群星") && !SongMatcher.noArtist("Ado"), "placeholder artists");
        // title written partly differently: same artist + same length + top of the list, as before
        List<Candidate> rom = new ArrayList<Candidate>();
        rom.add(cand("怪獣の花唄 Test", "Vaundy Test", "", 229000, 0));
        check(m.best(rom, "Kaijuu no Hanauta Test", "Vaundy Test", 229500) != null, "romaji title + same artist + same length still taken");
        // names that only share letters are different artists; word by word containment is the same one
        check(TextNorm.artistSim("The Police Test", "the Po", cc) < 0.5, "\"The Police\" is not \"the Po\"");
        check(TextNorm.artistSim("Adora Test", "Ado", cc) < 0.5, "\"Adora\" is not \"Ado\"");
        check(TextNorm.artistSim("IU (아이유)", "IU", cc) >= 0.5, "\"IU (아이유)\" is IU");
        check(TextNorm.artistSim("The Band Test", "Band Test", cc) == 1.0, "a leading \"The\" does not count");
        check(TextNorm.artistSim("米津测试 / 菅田测试", "米津測試", cc) == 1.0, "one of several artists");

        // a single named after the song gets no album bonus
        Candidate single = cand("Something New", "the Po", "Something New", 0, 2);
        Candidate single2 = cand("Something New", "the Po", "Something New", 0, 2);
        eq(m.score(single, "Something New", "the Po", 0), m.score(single2, "Something New", "the Po", "Something New", 0),
                "no album bonus for a single named after the song");
        Candidate al = cand("Song Test", "Artist Test", "Album Test", 0, 2);
        check(m.score(al, "Song Test", "Artist Test", "Album Test", 0) > m.score(al, "Song Test", "Artist Test", 0),
                "a real album name still adds a little");

        // video apps: the channel's name is only a hint
        TrackInfo yt = new TrackInfo("Aimer Test「残響テスト」MUSIC VIDEO", "Label Test Japan", "", 250000,
                "com.google.android.youtube");
        String[] yq = yt.queries().get(0);
        eq("残響テスト", yq[0], "video: quoted title first");
        eq(SongMatcher.LOOSE, yq.length > 2 ? yq[2] : "", "video: channel artist is loose");
        List<Candidate> vl = new ArrayList<Candidate>();
        vl.add(cand("残響テスト", "Aimer Test", "", 247000, 0));
        check(!m.rank(vl, yq, yt).isEmpty(), "video: the singer's song accepted under a label's channel");
        TrackInfo sp = new TrackInfo("Song Test", "Artist Test", "", 200000, "com.spotify.music");
        eq("", sp.queries().get(0)[2], "music app: artist is not loose");

        // a match saved by an older version is doubted when the artist is someone else
        check(m.doubtful("马思唯", "the Po"), "saved 马思唯 for the Po: doubtful");
        check(m.doubtful("Other Band", "the Po"), "saved other band: doubtful");
        check(m.doubtful("米津测试", "Kenshi Tesuto"), "other script: looked at again");
        check(!m.doubtful("the Po", "the Po") && !m.doubtful("测试歌手", "測試歌手"), "same artist: not doubted");
    }

    // 1.7.1: lyrics without timing are shown with estimated times
    static void plainTests(ChineseConverter cc, File dir, Executor direct, LyricsRepository.Poster poster) throws Exception {
        List<String> rows = LrcParser.plainRows("[ti:Test]\n[ar:Someone]\n作词：甲\n作曲：乙\n\n第一行歌词\n第二行歌词\n"
                + "\n[Chorus]\n副歌第一行\n<00:01.00>副歌<00:02.00>第二行\n\n\n");
        eq("[作词：甲, 作曲：乙, , 第一行歌词, 第二行歌词, , 副歌第一行, 副歌第二行]", rows.toString(), "plain rows: tags gone, pauses kept");
        eq("[一, 二, 三]", LrcParser.plainRows("[00:00.00]一\n[00:00.00]二\n[00:00:00]三").toString(), "plain rows from all-zero tags");
        check(PlainLyrics.raw("qq", "暂无歌词", "", "", "t", "a") == null, "\"暂无歌词\" is not lyrics");
        check(PlainLyrics.raw("qq", "作词：甲\n作曲：乙\n只有一行", "", "", "t", "a") == null, "credits and one line: too little");
        check(PlainLyrics.pureMusic("[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏"), "pure music (tagged)");
        check(PlainLyrics.pureMusic("此歌曲为没有填词的纯音乐，请您欣赏"), "pure music (plain)");

        String text = "Something New - the Po\n作词：甲\n作曲：乙\nshort line\n"
                + "this is a much much longer line with many more words to sing\nthird line here\n\n"
                + "second verse starts\nand it ends here\nla la la";
        RawLyrics pr = PlainLyrics.raw("lrclib", text, "", "", "Something New", "the Po");
        check(pr != null && pr.plain, "plain lyrics accepted");
        PlainLyrics.estimate(pr, 169333);
        check(pr.estimated && !pr.plain, "estimated");
        List<Lyrics.Line> el = LrcParser.parse(pr.lrc);
        eq(9, el.size(), "every row a line");
        boolean inc = true;
        for (int i = 1; i < el.size(); i++) if (el.get(i).time <= el.get(i - 1).time) inc = false;
        check(inc, "times increase");
        check(el.get(0).time == 0 && el.get(2).time < el.get(3).time, "header and credits in the intro");
        long intro = el.get(3).time;
        check(intro >= 12000 && intro <= 15000, "first sung line after an intro of ~8 % (" + intro + ")");
        long shortSpan = el.get(4).time - el.get(3).time, longSpan = el.get(5).time - el.get(4).time;
        check(longSpan > 2 * shortSpan, "a longer line gets more time");
        long lastStart = el.get(8).time;
        check(lastStart < 169333 - 9000 && lastStart > 140000, "last line before the outro (" + lastStart + ")");
        long gap = el.get(6).time - el.get(5).time, step = el.get(7).time - el.get(6).time;
        check(gap > step, "a pause between verses");
        check(LrcParser.isSynced(el), "estimated lyrics parse as synced");

        RawLyrics noDur = PlainLyrics.raw("lrclib", text, "", "", "t", "a");
        PlainLyrics.estimate(noDur, 0);
        List<Lyrics.Line> nd = LrcParser.parse(noDur.lrc);
        check(nd.size() == 9 && nd.get(8).time > nd.get(3).time && nd.get(3).time >= 4000, "unknown length: still spread out");

        // a plain translation is paired line by line (with or without the credit lines)
        RawLyrics tr = PlainLyrics.raw("qq", "作词：甲\n一行目です\n二行目です\n三行目です", "第一行\n第二行\n第三行", "",
                "t", "a");
        PlainLyrics.estimate(tr, 200000);
        List<Lyrics.Line> tl = LrcParser.parse(tr.lrc);
        LrcParser.mergeTranslation(tl, LrcParser.parse(tr.tlrc));
        check("第一行".equals(tl.get(1).trans) && "第三行".equals(tl.get(3).trans) && tl.get(0).trans == null,
                "plain translation paired without the credit line");
        RawLyrics bad = PlainLyrics.raw("qq", "一行目です\n二行目です\n三行目です", "第一行\n第二行", "", "t", "a");
        PlainLyrics.estimate(bad, 200000);
        eq("", bad.tlrc, "translation with a different number of lines dropped");

        // sources hand unsynced lyrics over marked plain (instead of null)
        Candidate qc = cand("歌", "人", "", 0, 0);
        RawLyrics qp = QqMusicSource.parseLyric("{\"retcode\":0,\"lyric\":\"[00:00:00]一行目です\\n[00:00:00]二行目です\\n"
                + "[00:00:00]三行目です\",\"trans\":\"\"}", qc);
        check(qp != null && qp.plain, "QQ: all lines at 00:00 → plain");
        RawLyrics np = NeteaseSource.parseLyric("{\"code\":200,\"lrc\":{\"lyric\":\"一行目です\\n二行目です\\n三行目です\"}}", qc);
        check(np != null && np.plain, "NetEase: no time tags → plain");
        check(NeteaseSource.parseLyric("{\"code\":200,\"lrc\":{\"lyric\":\"[00:00.00]纯音乐，请欣赏\"}}", qc).instrumental,
                "NetEase: pure music still instrumental");
        List<Candidate> lc = LrclibSource.parseSearch("[{\"id\":7,\"trackName\":\"Something New\",\"artistName\":\"the Po\","
                + "\"duration\":169,\"instrumental\":false,\"plainLyrics\":\"one line\\ntwo line\\nthree line\","
                + "\"syncedLyrics\":null}]");
        check(lc.size() == 1 && lc.get(0).plain != null && lc.get(0).synced == null, "LRCLIB: plain-only entry kept");
        RawLyrics lp = new LrclibSource().fetch(lc.get(0));
        check(lp != null && lp.plain, "LRCLIB: plain-only entry fetched as plain");

        // repository: synced from any source beats plain; plain alone is shown, estimated
        dir.mkdirs();
        final int[] calls = {0};
        RawLyrics plainRaw = PlainLyrics.raw("netease", "一行目です\n二行目です\n三行目です", "", "", "歌", "人");
        RawLyrics synced = RawLyrics.of("lrclib", "[00:10.00]一行目です\n[00:15.00]二行目です\n[00:20.00]三行目です", "", "歌", "人");
        LyricsRepository both = new LyricsRepository(new File(dir, "a"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, synced), new FakeSource("netease", calls, plainRaw));
        both.setResolver(null);
        TrackInfo song = new TrackInfo("歌", "人", "", 200000, "x");
        LyricsRepository.Result br = both.loadSync(song, new LyricsRepository.Options());   // NetEase first
        check(br.status == LyricsRepository.Result.FOUND && !br.lyrics.estimated && "lrclib".equals(br.lyrics.source),
                "a synced copy elsewhere beats lyrics without timing");
        LyricsRepository only = new LyricsRepository(new File(dir, "b"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null),
                new FakeSource("netease", calls, PlainLyrics.raw("netease", "一行目です\n二行目です\n三行目です", "", "", "歌", "人")));
        only.setResolver(null);
        LyricsRepository.Result orr = only.loadSync(song, new LyricsRepository.Options());
        check(orr.status == LyricsRepository.Result.FOUND && orr.lyrics.estimated && orr.lyrics.lines.size() == 3,
                "only lyrics without timing: shown with estimated times");
        LyricsRepository.Result oc = only.cached(song, new LyricsRepository.Options());
        check(oc != null && oc.lyrics.estimated, "… saved, and still marked estimated");
        check(only.findWordsSync(song, new LyricsRepository.Options()).status == LyricsRepository.Result.NOT_FOUND,
                "… no word timing searched for estimated lines");

        // manual pick / paste of lyrics without timing
        LyricsRepository man = new LyricsRepository(new File(dir, "c"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, PlainLyrics.raw("lrclib", "a line\nb line\nc line", "", "", "歌", "人")),
                new FakeSource("netease", calls, null));
        man.setResolver(null);
        final LyricsRepository.Result[] got = new LyricsRepository.Result[1];
        LyricsRepository.Callback keep = new LyricsRepository.Callback() {
            public void onResult(LyricsRepository.Result res) {
                got[0] = res;
            }
        };
        Candidate pick = cand("歌", "人", "", 0, 0);
        pick.source = "lrclib";
        man.select(pick, song, new LyricsRepository.Options(), keep);
        check(got[0].status == LyricsRepository.Result.FOUND && got[0].lyrics.estimated && got[0].lyrics.manual,
                "manual pick without timing: used, estimated");
        man.useManualLrc("第一行\n第二行\n第三行\n第四行", song, new LyricsRepository.Options(), keep);
        check(got[0].status == LyricsRepository.Result.FOUND && got[0].lyrics.estimated && got[0].lyrics.lines.size() == 4,
                "pasted text without tags: used, estimated");
        man.useManualLrc("只有一行", song, new LyricsRepository.Options(), keep);
        eq(LyricsRepository.Result.NOT_FOUND, got[0].status, "one pasted line: refused");

        // a match saved by an older version (no "mv") with another artist is looked at again
        TrackInfo po = new TrackInfo("Something New", "the Po", "Something New", 169333, "com.spotify.music");
        File od = new File(dir, "d");
        od.mkdirs();
        String old = "{\"v\":2,\"found\":true,\"source\":\"qq\",\"lrc\":\"[00:10.00]别人的歌词一\\n[00:15.00]别人的歌词二\","
                + "\"tlrc\":\"\",\"title\":\"Something New\",\"artist\":\"马思唯\",\"instrumental\":false,\"manual\":false,"
                + "\"time\":1}";
        java.nio.file.Files.write(new File(od, po.hash() + ".json").toPath(), old.getBytes("UTF-8"));
        LyricsRepository re = new LyricsRepository(od, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, PlainLyrics.raw("lrclib", "one line\ntwo line\nthree line", "", "", "Something New", "the Po")),
                new FakeSource("netease", calls, null));
        re.setResolver(null);
        check(re.cached(po, new LyricsRepository.Options()) == null, "old match by another artist not served from the cache");
        LyricsRepository.Result rr = re.loadSync(po, new LyricsRepository.Options());
        check(rr.status == LyricsRepository.Result.FOUND && "the Po".equals(rr.lyrics.matchArtist) && rr.lyrics.estimated,
                "… replaced by the right song (without timing here)");
        check(re.cached(po, new LyricsRepository.Options()) != null, "… and that one is kept");

        java.nio.file.Files.write(new File(od, po.hash() + ".json").toPath(), old.getBytes("UTF-8"));
        LyricsRepository off = new LyricsRepository(od, direct, direct, poster, cc, new FailingSource(), new FailingSource());
        off.setResolver(null);
        LyricsRepository.Result offR = off.loadSync(po, new LyricsRepository.Options());
        check(offR.status == LyricsRepository.Result.FOUND && "马思唯".equals(offR.lyrics.matchArtist),
                "offline: a doubted match in another script is shown rather than nothing");
        String oldOther = old.replace("马思唯", "Other Band");
        java.nio.file.Files.write(new File(od, po.hash() + ".json").toPath(), oldOther.getBytes("UTF-8"));
        eq(LyricsRepository.Result.ERROR, off.loadSync(po, new LyricsRepository.Options()).status,
                "offline: a match by a clearly different artist is not");
        LyricsRepository none = new LyricsRepository(od, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        none.setResolver(null);
        java.nio.file.Files.write(new File(od, po.hash() + ".json").toPath(), old.getBytes("UTF-8"));
        eq(LyricsRepository.Result.NOT_FOUND, none.loadSync(po, new LyricsRepository.Options()).status,
                "nothing better found: the wrong song is dropped");

        // iTunes unreachable (the native name is how such a match is found): the doubted one stays
        java.nio.file.Files.write(new File(od, po.hash() + ".json").toPath(), old.getBytes("UTF-8"));
        LyricsRepository noItunes = new LyricsRepository(od, direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null), new FakeSource("netease", calls, null));
        noItunes.setResolver(new NativeTitleResolver(noItunes.matcher(), new NativeTitleResolver.Fetcher() {
            public String get(String url) throws IOException {
                throw new IOException("offline");
            }
        }));
        LyricsRepository.Result ni = noItunes.loadSync(po, new LyricsRepository.Options());
        check(ni.status == LyricsRepository.Result.FOUND && "马思唯".equals(ni.lyrics.matchArtist),
                "original name could not be looked up: the doubted match is kept for now");

        // the doubted match found again (other script, e.g. the native name) keeps what it had
        TrackInfo ks = new TrackInfo("Lemon Test", "Kenshi Tesuto", "", 255000, "com.spotify.music");
        String oldKs = "{\"v\":2,\"found\":true,\"source\":\"netease\",\"lrc\":\"[00:10.00]夢ならばテスト\\n[00:15.00]どれほどテスト\","
                + "\"tlrc\":\"[00:10.00]如果是夢\\n\",\"tsource\":\"\",\"title\":\"Lemon Test\",\"artist\":\"米津测试\","
                + "\"instrumental\":false,\"manual\":false,\"time\":1}";
        java.nio.file.Files.write(new File(od, ks.hash() + ".json").toPath(), oldKs.getBytes("UTF-8"));
        LyricsRepository ksR = new LyricsRepository(od, direct, direct, poster, cc, new FakeSource("lrclib", calls, null),
                new FakeSource("netease", calls, RawLyrics.of("netease", "[00:10.00]夢ならばテスト\n[00:15.00]どれほどテスト", "",
                        "Lemon Test", "米津测试")));
        ksR.setResolver(null);
        LyricsRepository.Result kr = ksR.loadSync(ks, new LyricsRepository.Options());
        check(kr.status == LyricsRepository.Result.FOUND && kr.lyrics.hasTranslation(), "same song found again: kept with its translation");
        check(ksR.cached(ks, new LyricsRepository.Options()) != null, "… and not doubted any more");

        // lyrics without timing are looked up again after a week; kept when still nothing synced
        TrackInfo pl = new TrackInfo("歌二", "人", "", 200000, "x");
        LyricsRepository plR = new LyricsRepository(new File(dir, "e"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, null),
                new FakeSource("netease", calls, PlainLyrics.raw("netease", "一行目\n二行目\n三行目", "", "", "歌二", "人")));
        plR.setResolver(null);
        plR.loadSync(pl, new LyricsRepository.Options());
        File pf = new File(new File(dir, "e"), pl.hash() + ".json");
        String saved = new String(java.nio.file.Files.readAllBytes(pf.toPath()), "UTF-8");
        check(saved.contains("\"est\":true") && saved.contains("\"mv\":2"), "saved as estimated, checked by this version");
        java.nio.file.Files.write(pf.toPath(), saved.replaceAll("\"time\":\\d+", "\"time\":1").getBytes("UTF-8"));
        check(plR.cached(pl, new LyricsRepository.Options()) == null, "a week later: searched again");
        LyricsRepository plS = new LyricsRepository(new File(dir, "e"), direct, direct, poster, cc,
                new FakeSource("lrclib", calls, RawLyrics.of("lrclib", "[00:10.00]一行目\n[00:14.00]二行目\n[00:18.00]三行目", "", "歌二", "人")),
                new FakeSource("netease", calls, null));
        plS.setResolver(null);
        LyricsRepository.Result ps = plS.loadSync(pl, new LyricsRepository.Options());
        check(ps.status == LyricsRepository.Result.FOUND && !ps.lyrics.estimated, "… a synced copy that appeared replaces it");
    }

    static final class FakeProvider implements TranslationProvider {
        final String id;
        final RawLyrics raw;
        int fetches;
        boolean fail;

        FakeProvider(String id, RawLyrics raw) {
            this.id = id;
            this.raw = raw;
        }

        public String id() {
            return id;
        }

        public List<Candidate> search(String query) throws java.io.IOException {
            if (fail) throw new java.io.IOException("offline");
            Candidate c = new Candidate();
            c.source = id;
            c.id = "p1";
            c.title = raw.title;
            c.artist = raw.artist;
            List<Candidate> out = new ArrayList<Candidate>();
            out.add(c);
            return out;
        }

        public List<Candidate> searchLyrics(String line) {
            return new ArrayList<Candidate>();
        }

        public RawLyrics fetch(Candidate c) throws java.io.IOException {
            if (fail) throw new java.io.IOException("offline");
            fetches++;
            return raw;
        }
    }

    /** Finds lyrics only under one title; remembers every title / artist it was asked for. */
    static final class TitleSource implements LyricSource {
        final String id, want;
        final RawLyrics result;
        final List<String> asked = new ArrayList<String>();

        TitleSource(String id, String want, RawLyrics result) {
            this.id = id;
            this.want = want;
            this.result = result;
        }

        public String id() {
            return id;
        }

        public String label() {
            return id;
        }

        public RawLyrics find(TrackInfo t, SongMatcher m) {
            asked.add(t.title + " / " + t.artist);
            return TextNorm.cleanTitle(t.title).equals(want) ? result : null;
        }

        public List<Candidate> search(String query) {
            return new ArrayList<Candidate>();
        }

        public RawLyrics fetch(Candidate c) {
            return null;
        }
    }

    /** iTunes answers by a piece of the URL; remembers every URL asked for. */
    static final class CannedItunes implements NativeTitleResolver.Fetcher {
        final java.util.Map<String, String> answers = new java.util.LinkedHashMap<String, String>();
        final List<String> urls = new ArrayList<String>();
        boolean fail;

        public String get(String url) throws IOException {
            urls.add(url);
            if (fail) throw new IOException("offline");
            for (java.util.Map.Entry<String, String> e : answers.entrySet()) if (url.contains(e.getKey())) return e.getValue();
            return "{\"resultCount\":0,\"results\":[]}";
        }
    }

    /** iTunes search / lookup JSON: rows of {trackId, trackName, artistName, collectionName, trackTimeMillis}. */
    static String itunesJson(Object[]... rows) {
        org.json.JSONArray arr = new org.json.JSONArray();
        try {
            for (Object[] r : rows) {
                arr.put(new org.json.JSONObject().put("wrapperType", "track").put("kind", "song").put("trackId", r[0])
                        .put("trackName", r[1]).put("artistName", r[2]).put("collectionName", r[3]).put("trackTimeMillis", r[4]));
            }
            return new org.json.JSONObject().put("resultCount", rows.length).put("results", arr).toString();
        } catch (org.json.JSONException e) {
            throw new RuntimeException(e);
        }
    }

    static final class FakeSource implements LyricSource {
        final String id;
        final int[] calls;
        final RawLyrics result;

        FakeSource(String id, int[] calls, RawLyrics result) {
            this.id = id;
            this.calls = calls;
            this.result = result;
        }

        public String id() {
            return id;
        }

        public String label() {
            return id;
        }

        public RawLyrics find(TrackInfo t, SongMatcher m) {
            calls[0]++;
            return result;
        }

        public List<Candidate> search(String query) {
            return new ArrayList<Candidate>();
        }

        public RawLyrics fetch(Candidate c) {
            return result;
        }
    }

    /** "[start,dur]字(start,each)字(…)…\n": every character of text sung for `each` ms from `start`. */
    static String wline(long start, String text, long each) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(start).append(',').append(each * text.length()).append(']');
        for (int i = 0; i < text.length(); i++) {
            sb.append(text.charAt(i)).append('(').append(start + i * each).append(',').append(each).append(')');
        }
        return sb.append('\n').toString();
    }

    static final class WordFake implements LyricSource, WordSource {
        final String id, qrc;
        int fetches;
        boolean fail;                                   // unreachable
        RawLyrics lyrics;                               // what find() returns
        final java.util.Map<String, String> byId = new java.util.HashMap<String, String>();
        final List<String> fetched = new ArrayList<String>();

        WordFake(String id, String qrc) {
            this.id = id;
            this.qrc = qrc;
        }

        public String id() {
            return id;
        }

        public String label() {
            return id;
        }

        public RawLyrics find(TrackInfo t, SongMatcher m) {
            return lyrics;
        }

        public List<Candidate> search(String query) throws java.io.IOException {
            if (fail) throw new java.io.IOException("HTTP 503");
            Candidate c = new Candidate();
            c.source = id;
            c.id = "1";
            c.numId = "1";
            c.title = "歌";
            c.artist = "人";
            List<Candidate> out = new ArrayList<Candidate>();
            out.add(c);
            return out;
        }

        public RawLyrics fetch(Candidate c) {
            return lyrics;
        }

        public String fetchWords(Candidate c) throws java.io.IOException {
            if (fail) throw new java.io.IOException("HTTP 503");
            fetches++;
            fetched.add(c.id);
            String v = byId.get(c.id);
            return v != null ? v : qrc;
        }
    }

    static final class FailingSource implements LyricSource {
        public String id() {
            return "fail";
        }

        public String label() {
            return "fail";
        }

        public RawLyrics find(TrackInfo t, SongMatcher m) throws IOException {
            throw new IOException("offline");
        }

        public List<Candidate> search(String query) throws IOException {
            throw new IOException("offline");
        }

        public RawLyrics fetch(Candidate c) throws IOException {
            throw new IOException("offline");
        }
    }
}
