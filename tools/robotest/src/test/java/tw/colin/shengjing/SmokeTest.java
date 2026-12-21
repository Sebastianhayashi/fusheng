package tw.colin.shengjing;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Looper;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import tw.colin.floatlyrics.core.Lyrics;
import tw.colin.shengjing.analysis.CorrTimeline;
import tw.colin.shengjing.analysis.LiveAnalyzer;
import tw.colin.shengjing.analysis.StereoMath;
import tw.colin.shengjing.meta.AudioFileInfo;
import tw.colin.shengjing.ui.Pager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SmokeTest {
    static String PREFIX = "";

    static void set(Object o, String name, Object v) throws Exception {
        Class<?> c = o.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, v);
                return;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    static void shot(View root, String name) throws Exception {
        root.measure(View.MeasureSpec.makeMeasureSpec(root.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.EXACTLY));
        root.layout(0, 0, root.getWidth(), root.getHeight());
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        new File("shots").mkdirs();
        FileOutputStream o = new FileOutputStream("shots/" + PREFIX + name + ".png");
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        o.close();
        System.out.println("shot " + name + " " + b.getWidth() + "x" + b.getHeight());
    }

    public void launchAndRenderWith(String prefix) throws Exception {
        PREFIX = prefix;
        Application app = RuntimeEnvironment.getApplication();
        PlayerService svc = Robolectric.buildService(PlayerService.class).create().get();
        List<Song> songs = new ArrayList<Song>();
        String[][] data = {
                {"FAKEit", "SawanoHiroyuki[nZk]", "FAKEit.flac", "FAKEit", "Anime", "1"},
                {"Unicorn", "Sawano Hiroyuki", "f.m4a", "FAKEit", "Anime", "2"},
                {"KILLA", "YOASOBI", "KILLA.flac", "KILLA", "YOASOBI", "1"},
                {"unravel", "millsage", "unravel.mp3", "", "Download", "0"},
                {"spiral", "LONGMAN", "spiral.flac", "spiral", "LONGMAN", "1"},
                {"Don't kill my vibe", "LONGMAN", "dkmv.flac", "spiral", "LONGMAN", "2"},
                {"spiral (TV size)", "LONGMAN", "spiral tv.flac", "spiral", "LONGMAN", "3"},
                {"ETA", "Kenshi Yonezu", "eta.flac", "LOST CORNER", "米津玄師", "5"},
                {"愛にできることはまだあるかい", "RADWIMPS", "ai.flac", "天気の子", "RADWIMPS", "1"},
                {"", "", "02 New Generation.flac", "", "Download", "0"},
        };
        java.util.Map<String, Long> albumIds = new java.util.HashMap<String, Long>();
        for (int i = 0; i < data.length; i++) {
            Song so = new Song(i + 1, Uri.parse("content://media/external/audio/media/" + (i + 1)), data[i][0], data[i][1],
                    data[i][3], "/storage/emulated/0/Music/" + data[i][4] + "/" + data[i][2], "audio/flac", data[i][2],
                    data[i][4], 174000, i, 1000);
            if (!data[i][3].isEmpty()) {
                if (!albumIds.containsKey(data[i][3])) albumIds.put(data[i][3], (long) albumIds.size() + 100);
                so.albumId = albumIds.get(data[i][3]);
            }
            so.track = Integer.parseInt(data[i][5]);
            so.folderPath = "/storage/emulated/0/Music/" + data[i][4];
            songs.add(so);
        }
        set(svc, "library", songs);
        set(svc, "libraryLoaded", true);
        shadowOf(app).grantPermissions("android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS");

        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = ctl.get();
        idle();
        View root = a.getWindow().getDecorView();
        Pager pager = (Pager) get(a, "pager");

        // pretend a song is loaded and playing (no real decoder here)
        set(svc, "queue", songs);
        set(svc, "index", 0);
        set(svc, "current", songs.get(0));
        set(svc, "wantPlaying", true);
        AudioFileInfo fi = new AudioFileInfo();
        fi.format = "FLAC";
        fi.sampleRate = 96000;
        fi.bits = 24;
        fi.channels = 2;
        fi.lossless = true;
        fi.totalFrames = 96000L * 174;
        set(svc, "fileInfo", fi);

        // lyrics with translation, romaji and word timing on the current line
        List<Lyrics.Line> lines = new ArrayList<Lyrics.Line>();
        String[] t = {"Don't you fake it now?", "Don't just take a bow", "うつろう実体の業燃やす サンクチュアリはない",
                "Don't you fake it now?", "Hell, just beat your enemy", "敵しを乞うように差し出す愚弄の evidence",
                "But this spirit doesn't break", "Just beat your enemy", "", "邪推は執拗に蝕んでいく providence"};
        for (int i = 0; i < t.length; i++) lines.add(new Lyrics.Line(10000 + i * 6000L, t[i]));
        lines.get(2).roma = "utsurou jittai no gou moyasu sankuchuari wa nai";
        lines.get(2).trans = "變遷的實體燃燒業障，沒有聖域";
        lines.get(5).trans = "像乞求原諒般遞出的愚弄證據";
        lines.get(4).wt = new long[]{34000, 35000, 36000, 37500};
        lines.get(4).wf = new float[]{0f, 0.3f, 0.6f, 1f};
        Lyrics ly = new Lyrics(lines);
        ly.source = "lrclib";
        ly.matchTitle = "FAKEit";
        ly.matchArtist = "SawanoHiroyuki[nZk]";
        LyricsController lc = svc.lyrics();
        set(lc, "lyrics", ly);
        set(lc, "status", LyricsController.ST_FOUND);
        a.onPlayerChanged();
        a.onLyricsChanged();
        Settings.get(app).edit().putLong(Settings.LAST_POS, 35500).commit();
        LyricsView_setTime(a, 35500);
        idle();
        Bitmap tmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        for (int k = 0; k < 80; k++) root.draw(new Canvas(tmp));   // let the scroll animation settle
        shot(root, "page1_now");

        pager.setPage(0, false);
        idle();
        a.onLibraryChanged();
        idle();
        shot(root, "page0_albums");
        android.widget.ListView lv = (android.widget.ListView) get(a, "list");
        lv.performItemClick(null, 2, 2);          // third album: spiral
        idle();
        shot(root, "page0_album_open");
        java.lang.reflect.Method cg = MainActivity.class.getDeclaredMethod("closeGroup");
        cg.setAccessible(true);
        cg.invoke(a);
        tw.colin.shengjing.ui.Segmented lm = (tw.colin.shengjing.ui.Segmented) get(a, "libModes");
        lm.select(1, true);
        idle();
        shot(root, "page0_folders");
        lm.select(2, true);
        idle();
        shot(root, "page0_all");
        android.widget.EditText se = (android.widget.EditText) get(a, "search");
        lm.select(0, true);
        se.setText("spiral");
        idle();
        shot(root, "page0_search");
        se.setText("");
        idle();

        // analysis data
        LiveAnalyzer an = svc.analyzer();
        an.reset(new CorrTimeline(174000));
        LiveAnalyzer.Snapshot s = new LiveAnalyzer.Snapshot();
        s.rate = 96000;
        s.spectrum = new float[LiveAnalyzer.SPEC_COLS];
        for (int i = 0; i < s.spectrum.length; i++)
            s.spectrum[i] = (float) (-10 - 90.0 * Math.pow(i / (double) s.spectrum.length, 0.5) - 6 * Math.random());
        double[] polar = new double[StereoMath.POLAR_BINS];
        float[] lr = new float[96000];
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 48000; i++) {
            float m = (float) r.nextGaussian() * 0.2f, sd = (float) r.nextGaussian() * 0.08f;
            lr[2 * i] = m + sd;
            lr[2 * i + 1] = m - sd;
        }
        StereoMath.addPolar(lr, 0, 48000, polar);
        StereoMath.Acc acc = new StereoMath.Acc();
        acc.addFrames(lr, 0, 48000);
        s.polar = polar;
        s.corr = acc.corr();
        s.side = acc.sideShare();
        s.balance = acc.balanceDb();
        s.dbL = acc.dbfsL();
        s.dbR = acc.dbfsR();
        s.seq = 5;
        set(an, "snap", s);
        LiveAnalyzer.Gram g = an.gram();
        for (int k = 0; k < 500; k++) {
            float[] col = new float[LiveAnalyzer.GRAM_ROWS];
            for (int i = 0; i < col.length; i++) col[i] = (float) (-20 - 80.0 * i / col.length - 15 * r.nextDouble() + (k > 200 ? 0 : -40));
            g.cols[k] = col;
        }
        g.count = 500;
        g.rate = 96000;
        CorrTimeline tl = an.timeline();
        for (int c = 0; c < 120; c++) tl.addFrames(lr, 0, 400, (long) (tl.cellStart(c) * 96L), 96000);
        pager.setPage(2, false);
        idle();
        // run the UI's tick once by hand
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("onTick");
        m.setAccessible(true);
        m.invoke(a);
        idle();
        shot(root, "page2_analysis_top");
        android.widget.ScrollView sv = (android.widget.ScrollView) pager.getChildAt(2);
        sv.scrollTo(0, 2200);
        shot(root, "page2_analysis_bottom");

        // whole-song tab and device tab paths
        tw.colin.shengjing.ui.Segmented rt = (tw.colin.shengjing.ui.Segmented) get(a, "rateTabs");
        rt.select(1, true);
        tw.colin.shengjing.ui.Segmented pt = (tw.colin.shengjing.ui.Segmented) get(a, "phaseTabs");
        pt.select(1, true);
        idle();
        sv.scrollTo(0, 0);
        shot(root, "page2_whole_tab");

        // track info dialog (MediaMetadataRetriever has nothing here, so MediaStore / header values show)
        TrackInfoDialog.show(a, songs.get(0));
        for (int k = 0; k < 50 && org.robolectric.shadows.ShadowDialog.getLatestDialog() == null; k++) {
            Thread.sleep(50);
            idle();
        }
        android.app.Dialog dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (dlg == null) throw new AssertionError("no info dialog");
        View dv = dlg.getWindow().getDecorView();
        dv.measure(View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST));
        dv.layout(0, 0, dv.getMeasuredWidth(), dv.getMeasuredHeight());
        Bitmap db = Bitmap.createBitmap(dv.getWidth(), dv.getHeight(), Bitmap.Config.ARGB_8888);
        dv.draw(new Canvas(db));
        FileOutputStream fo = new FileOutputStream("shots/info_dialog.png");
        db.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        dlg.dismiss();
        java.util.List<?> rowsList = (java.util.List<?>) invokeStatic(TrackInfoDialog.class, "collect", app, songs.get(0), "LRCLIB · 已自動匹配");
        System.out.println("info rows " + rowsList.size());

        // colour settings dialog
        org.robolectric.shadows.ShadowDialog.reset();
        ColorSettingsDialog.show(a);
        idle();
        android.app.Dialog cd = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (cd == null) throw new AssertionError("no colour dialog");
        View cv = cd.getWindow().getDecorView();
        cv.measure(View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2600, View.MeasureSpec.AT_MOST));
        cv.layout(0, 0, cv.getMeasuredWidth(), cv.getMeasuredHeight());
        Bitmap cb = Bitmap.createBitmap(cv.getWidth(), cv.getHeight(), Bitmap.Config.ARGB_8888);
        cv.draw(new Canvas(cb));
        FileOutputStream co = new FileOutputStream("shots/color_dialog.png");
        cb.compress(Bitmap.CompressFormat.PNG, 100, co);
        co.close();
        cd.dismiss();

        // real transport calls: the decoder can't run here, so this exercises the error path
        svc.playList(songs, 1);
        idle();
        Thread.sleep(500);
        idle();
        a.onPlayerChanged();
        ctl.pause().stop().destroy();
        System.out.println("OK");
    }

    @Test
    public void themed() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Settings.get(app).edit().putInt(Settings.THEME_ACCENT, 0xFF2DD4BF).putInt(Settings.THEME_GRAPH, 0xFFFACC15).commit();
        launchAndRenderWith("themed_");
    }

    @Test
    public void launchAndRender() throws Exception {
        launchAndRenderWith("");
    }

    static Object invokeStatic(Class<?> c, String name, Object... args) throws Exception {
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == args.length) {
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        }
        throw new NoSuchMethodException(name);
    }

    static void LyricsView_setTime(MainActivity a, long t) throws Exception {
        tw.colin.shengjing.ui.LyricsView v = (tw.colin.shengjing.ui.LyricsView) get(a, "lyricsView");
        v.setTime(t);
    }
}
