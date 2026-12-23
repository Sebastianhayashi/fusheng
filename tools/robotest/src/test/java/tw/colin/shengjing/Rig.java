package tw.colin.shengjing;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;

import tw.colin.floatlyrics.core.Lyrics;
import tw.colin.shengjing.analysis.CorrTimeline;
import tw.colin.shengjing.analysis.LiveAnalyzer;
import tw.colin.shengjing.analysis.StereoMath;
import tw.colin.shengjing.meta.AudioFileInfo;
import tw.colin.shengjing.ui.Pager;

/** Starts the app with a made-up library (there is no decoder here) and draws what a phone would show. */
final class Rig {
    final Application app = RuntimeEnvironment.getApplication();
    PlayerService svc;
    ActivityController<MainActivity> ctl;
    MainActivity a;
    View root;
    Pager pager;
    List<Song> songs = new ArrayList<Song>();
    int top = 38, bottom = 24;             // status bar and gesture bar, dp
    String prefix = "";

    static final String[][] DATA = {
            // title, artist, file, album, folder, track
            {"FAKEit", "SawanoHiroyuki[nZk]", "FAKEit.flac", "FAKEit", "Anime", "1"},
            {"Unicorn", "Sawano Hiroyuki", "Unicorn.m4a", "FAKEit", "Anime", "2"},
            {"KILLA", "YOASOBI", "KILLA.flac", "KILLA", "YOASOBI", "1"},
            {"unravel", "millsage", "unravel.mp3", "", "Download", "0"},
            {"spiral", "LONGMAN", "spiral.flac", "spiral", "LONGMAN", "1"},
            {"Don't kill my vibe", "LONGMAN", "dkmv.flac", "spiral", "LONGMAN", "2"},
            {"spiral (TV size)", "LONGMAN", "spiral tv.flac", "spiral", "LONGMAN", "3"},
            {"spiral (English Short Ver.)", "LONGMAN", "spiral en.flac", "spiral", "LONGMAN", "4"},
            {"ETA", "Kenshi Yonezu", "eta.flac", "LOST CORNER", "米津玄師", "5"},
            {"愛にできることはまだあるかい", "RADWIMPS", "ai.flac", "天気の子", "RADWIMPS", "1"},
            {"Finale.", "eill", "finale.flac", "夏へのトンネル、さよならの出口 (オリジナル・サウンドトラック)", "Anime", "3"},
            {"天ノ弱 (天之弱)", "Akie秋绘", "tennojaku.flac", "天ノ弱", "Download", "1"},
            {"omelette rice", "ReoNa", "omelette rice.flac", "HEART", "ReoNa", "2"},
            {"さよなら、素晴らしき世界よ", "前島麻由/Mayu Maeshima", "sayonara.flac", "From Dusk Till Dawn", "Anime", "4"},
            {"", "", "02 New Generation.flac", "", "Download", "0"},
    };

    static void set(Object o, String name, Object v) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, v);
                return;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    static Object get(Object o, String name) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    static Object call(Object o, String name, Object... args) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterTypes().length == args.length) {
                    m.setAccessible(true);
                    return m.invoke(o, args);
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** Lets time go by, drawing as a phone would: scrollers and lyrics move from frame to frame. */
    void pass(long ms) {
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        for (long t = 0; t < ms; t += 16) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(16, ms - t)));
            root.draw(new Canvas(b));
        }
        b.recycle();
    }

    /** Abstract made-up cover art. */
    static Bitmap art(int seed) {
        int n = 640;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Random r = new Random(seed * 7919L + 13);
        float h = r.nextFloat() * 360;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, n, n, android.graphics.Color.HSVToColor(new float[]{h, 0.65f, 0.85f}),
                android.graphics.Color.HSVToColor(new float[]{(h + 70) % 360, 0.7f, 0.35f}), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, n, n, p);
        p.setShader(null);
        for (int i = 0; i < 5; i++) {
            p.setColor(android.graphics.Color.HSVToColor(110, new float[]{(h + 30 * i) % 360, 0.4f, 1f}));
            c.drawCircle(r.nextFloat() * n, r.nextFloat() * n, 50 + r.nextFloat() * 170, p);
        }
        return b;
    }

    Rig library(boolean covers) throws Exception {
        svc = Robolectric.buildService(PlayerService.class).create().get();
        Map<String, Long> ids = new HashMap<String, Long>();
        for (int i = 0; i < DATA.length; i++) {
            String[] d = DATA[i];
            Song s = new Song(i + 1, Uri.parse("content://media/external/audio/media/" + (i + 1)), d[0], d[1], d[3],
                    "/storage/emulated/0/Music/" + d[4] + "/" + d[2], "audio/flac", d[2], d[4], 174000 + i * 7000, i, 1000);
            if (!d[3].isEmpty()) {
                if (!ids.containsKey(d[3])) ids.put(d[3], ids.size() + 100L);
                s.albumId = ids.get(d[3]);
            }
            s.track = Integer.parseInt(d[5]);
            s.folderPath = "/storage/emulated/0/Music/" + d[4];
            songs.add(s);
        }
        set(svc, "library", songs);
        set(svc, "libraryLoaded", true);
        return this;
    }

    Rig start(boolean covers) throws Exception {
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("sd");
        shadowOf(app).grantPermissions("android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS");
        ctl = Robolectric.buildActivity(MainActivity.class).setup();
        bind();
        if (covers) covers();
        return this;
    }

    void covers() {
        for (Song s : songs) {
            if (s.album.isEmpty()) continue;
            Bitmap b = art((int) s.albumId);
            a.art.put(s, ArtLoader.SMALL, b);
            a.art.put(s, ArtLoader.LARGE, b);
        }
        a.onLibraryChanged();
    }

    void bind() throws Exception {
        a = ctl.get();
        idle();
        root = a.getWindow().getDecorView();
        pager = (Pager) get(a, "pager");
        settle();
    }

    /** Pretend this song is loaded and playing. */
    Rig play(Song s, Bitmap cover) throws Exception {
        set(svc, "queue", songs);
        set(svc, "index", songs.indexOf(s));
        set(svc, "current", s);
        set(svc, "wantPlaying", true);
        set(svc, "cover", cover);
        set(svc, "coverReady", true);
        AudioFileInfo fi = new AudioFileInfo();
        fi.format = "FLAC";
        fi.sampleRate = 96000;
        fi.bits = 24;
        fi.channels = 2;
        fi.lossless = true;
        fi.totalFrames = 96000L * 174;
        set(svc, "fileInfo", fi);
        Settings.get(app).edit().putLong(Settings.LAST_POS, 35500).putLong(Settings.LAST_SONG, s.id).commit();
        a.onPlayerChanged();
        return this;
    }

    static Lyrics sampleLyrics() {
        List<Lyrics.Line> lines = new ArrayList<Lyrics.Line>();
        String[] t = {"One small light above the water", "Every wave is keeping time", "静かな海に浮かぶ声が まだ遠くで揺れている",
                "Hold the note and let it drift", "Falling slowly into morning", "波の向こうへ届くように歌う melody",
                "Nothing here is sinking now", "One small light above the water", "", "夜明けまで続いていく reverie"};
        for (int i = 0; i < t.length; i++) lines.add(new Lyrics.Line(10000 + i * 6000L, t[i]));
        lines.get(2).roma = "shizuka na umi ni ukabu koe ga mada tooku de yureteiru";
        lines.get(2).trans = "浮在靜謐海面上的聲音，還在遠方搖晃";
        lines.get(5).trans = "唱著像要傳到海浪另一端的旋律";
        lines.get(5).roma = "nami no mukou e todoku you ni utau melody";
        lines.get(4).wt = new long[]{34000, 35000, 36000, 37500};
        lines.get(4).wf = new float[]{0f, 0.3f, 0.6f, 1f};
        lines.get(4).trans = "慢慢落進早晨裡";
        Lyrics ly = new Lyrics(lines);
        ly.source = "lrclib";
        ly.matchTitle = "FAKEit";
        ly.matchArtist = "SawanoHiroyuki[nZk]";
        return ly;
    }

    Rig lyrics(Lyrics l, int status) throws Exception {
        LyricsController lc = svc.lyrics();
        set(lc, "lyrics", l);
        set(lc, "status", status);
        Song s = svc.current();
        tw.colin.floatlyrics.core.TrackInfo ti = new tw.colin.floatlyrics.core.TrackInfo(s.title, s.artist, s.album, s.durationMs, "x");
        set(lc, "track", ti);
        set(lc, "trackHash", ti.hash());
        a.onLyricsChanged();
        return this;
    }

    void at(long ms) {
        Settings.get(app).edit().putLong(Settings.LAST_POS, ms).commit();
        a.onLyricsChanged();
    }

    void analysis() throws Exception {
        LiveAnalyzer an = svc.analyzer();
        an.reset(new CorrTimeline(174000));
        Random r = new Random(1);
        LiveAnalyzer.Snapshot s = new LiveAnalyzer.Snapshot();
        s.rate = 96000;
        s.spectrum = new float[LiveAnalyzer.SPEC_COLS];
        for (int i = 0; i < s.spectrum.length; i++) {
            double x = i / (double) s.spectrum.length;
            s.spectrum[i] = (float) Math.max(-100, -28 - 95 * Math.pow(x, 0.62) + 8 * Math.sin(x * 40) - 7 * r.nextDouble());
        }
        double[] polar = new double[StereoMath.POLAR_BINS];
        float[] lr = new float[96000];
        for (int i = 0; i < 48000; i++) {
            float m = (float) r.nextGaussian() * 0.2f, sd = (float) r.nextGaussian() * 0.11f;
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
        for (int k = 0; k < 600; k++) {
            float[] col = new float[LiveAnalyzer.GRAM_ROWS];
            double loud = 6 * Math.sin(k / 9.0) + (k % 24 < 3 ? 9 : 0);
            for (int i = 0; i < col.length; i++) col[i] = (float) (-30 - 95.0 * Math.pow(i / (double) col.length, 0.7) + loud - 10 * r.nextDouble());
            g.cols[k] = col;
        }
        g.count = 600;
        g.rate = 96000;
        CorrTimeline tl = an.timeline();
        for (int k = 0; k < 130; k++) {
            float[] seg = new float[960];
            double w = 0.05 + 0.24 * Math.abs(Math.sin(k / 11.0));
            for (int i = 0; i < 480; i++) {
                float m = (float) r.nextGaussian() * 0.2f, sd = (float) (r.nextGaussian() * w);
                seg[2 * i] = m + sd;
                seg[2 * i + 1] = m - sd;
            }
            StereoMath.Acc c = new StereoMath.Acc();
            c.addFrames(seg, 0, 480);
            tl.setCell(k, c);
        }
        call(a, "onTick");
        a.onPlayerChanged();
        a.onWholeChanged();
        call(a, "onTick");
    }

    // ------------------------------------------------------------------ drawing

    private float density() {
        return a.getResources().getDisplayMetrics().density;
    }

    void insets(int ime) {
        float d = density();
        WindowInsets.Builder b = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, Math.round(top * d), 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, Math.round(bottom * d)));
        if (ime > 0) b.setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, Math.round(ime * d))).setVisible(WindowInsets.Type.ime(), true);
        ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0).dispatchApplyWindowInsets(b.build());
        layout(root);
    }

    static void layout(View v) {
        for (int i = 0; i < 2; i++) {
            v.measure(View.MeasureSpec.makeMeasureSpec(v.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(v.getHeight(), View.MeasureSpec.EXACTLY));
            v.layout(0, 0, v.getWidth(), v.getHeight());
            idle();
        }
    }

    void settle() {
        insets(0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
        insets(0);
        pass(16);
    }

    /** Through the hardware pipeline, so rounded covers and shadows look as they do on a phone. */
    static Bitmap draw(View v) {
        int w = v.getWidth(), h = v.getHeight();
        try (android.media.ImageReader ir = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 1)) {
            android.graphics.HardwareRenderer hr = new android.graphics.HardwareRenderer();
            hr.setSurface(ir.getSurface());
            android.graphics.RenderNode n = new android.graphics.RenderNode("shot");
            n.setPosition(0, 0, w, h);
            Canvas c = n.beginRecording();
            java.lang.reflect.Method m = View.class.getDeclaredMethod("updateDisplayListIfDirty");
            m.setAccessible(true);
            c.drawRenderNode((android.graphics.RenderNode) m.invoke(v));
            n.endRecording();
            hr.setContentRoot(n);
            hr.setLightSourceAlpha(0.2f, 0.35f);
            hr.setLightSourceGeometry(w / 2f, 0, 1800, 2400);
            hr.createRenderRequest().setWaitForPresent(true).syncAndDraw();
            android.media.Image im = ir.acquireNextImage();
            android.media.Image.Plane pl = im.getPlanes()[0];
            int stride = pl.getRowStride() / pl.getPixelStride();
            Bitmap raw = Bitmap.createBitmap(stride, h, Bitmap.Config.ARGB_8888);
            raw.copyPixelsFromBuffer(pl.getBuffer());
            im.close();
            hr.destroy();
            return Bitmap.createBitmap(raw, 0, 0, w, h);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static void save(Bitmap b, String name) throws Exception {
        new File("shots").mkdirs();
        FileOutputStream o = new FileOutputStream("shots/" + name + ".png");
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        o.close();
    }

    void shot(String name) throws Exception {
        settle();
        draw(root);
        save(draw(root), prefix + name);
    }

    void page(int p) {
        pager.setPage(p, false);
        idle();
        try {
            call(a, "follow", (float) p);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        settle();
    }

    /** The screen with the newest dialog or sheet over it. */
    void shotDialog(String name) throws Exception {
        Dialog d = ShadowDialog.getLatestDialog();
        if (d == null || !d.isShowing()) throw new AssertionError("no dialog for " + name);
        settle();
        Bitmap b = draw(root).copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(b);
        c.drawColor(0x8C000000);
        View v = d.getWindow().getDecorView();
        View content = ((ViewGroup) v.findViewById(android.R.id.content)).getChildAt(0);
        boolean sheet = content.getClass().getName().contains("Sheet");
        if (sheet) {
            v.layout(0, 0, root.getWidth(), root.getHeight());
            float den = density();
            content.dispatchApplyWindowInsets(new WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, Math.round(top * den), 0, 0))
                    .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, Math.round(bottom * den))).build());
            layout(v);
            pass(600);
            c.drawBitmap(draw(v), 0, 0, null);
        } else {
            v.measure(View.MeasureSpec.makeMeasureSpec(Math.round(root.getWidth() * 0.92f), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(Math.round(root.getHeight() * 0.9f), View.MeasureSpec.AT_MOST));
            v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
            c.translate((root.getWidth() - v.getWidth()) / 2f, (root.getHeight() - v.getHeight()) / 2f);
            c.drawBitmap(draw(v), 0, 0, null);
        }
        save(b, prefix + name);
    }

    static void closeDialogs() {
        Dialog d = ShadowDialog.getLatestDialog();
        if (d != null) d.dismiss();
        idle();
    }

    // ------------------------------------------------------------------ touch

    void swipe(float x0, float y0, float x1, float y1, long ms, boolean release) {
        long t0 = SystemClock.uptimeMillis();
        float d = density();
        send(MotionEvent.ACTION_DOWN, x0 * d, y0 * d, t0);
        int n = 12;
        for (int i = 1; i <= n; i++) {
            pass(ms / n);
            float k = i / (float) n;
            send(MotionEvent.ACTION_MOVE, (x0 + (x1 - x0) * k) * d, (y0 + (y1 - y0) * k) * d, t0);
        }
        if (release) send(MotionEvent.ACTION_UP, x1 * d, y1 * d, t0);
        idle();
    }

    void tap(float x, float y) {
        long t0 = SystemClock.uptimeMillis();
        float d = density();
        send(MotionEvent.ACTION_DOWN, x * d, y * d, t0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));        // no frames: they would turn it into a long press
        send(MotionEvent.ACTION_UP, x * d, y * d, t0);
        idle();
    }

    private void send(int action, float x, float y, long down) {
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        root.dispatchTouchEvent(e);
        e.recycle();
    }

    /** Centre of a view on screen, dp. */
    float[] centre(View v) {
        int[] l = new int[2];
        v.getLocationInWindow(l);
        return new float[]{(l[0] + v.getWidth() / 2f) / density(), (l[1] + v.getHeight() / 2f) / density()};
    }

    void end() {
        ctl.pause().stop().destroy();
        svc.onDestroy();
    }
}
