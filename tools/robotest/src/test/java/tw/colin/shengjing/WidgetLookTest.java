package tw.colin.shengjing;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The home screen widget, drawn at the sizes launchers give it, for covers of every kind. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 29, 35}, qualifiers = "w390dp-h860dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetLookTest {
    /** A made-up cover: a moon over the sea at night, with big dark lettering low in the picture. */
    static Bitmap sea(float hue, float moonHue, String word) {
        int n = 800;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, n, new int[]{hsv(hue + 8, .88f, .42f), hsv(hue, .85f, .80f), hsv(hue - 6, .80f, .72f)}, null, Shader.TileMode.CLAMP));
        g.drawRect(0, 0, n, n, p);
        p.setShader(new RadialGradient(540, 250, 420, new int[]{hsv(moonHue, .25f, 1) & 0x90FFFFFF, hsv(moonHue, .4f, 1) & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        g.drawCircle(540, 250, 420, p);
        p.setShader(new LinearGradient(420, 120, 660, 380, hsv(moonHue, .14f, 1), hsv(moonHue, .55f, .96f), Shader.TileMode.CLAMP));
        g.drawCircle(540, 250, 138, p);
        p.setShader(null);
        for (int k = 0; k < 5; k++) {
            Path w = new Path();
            float y = 430 + k * 78;
            w.moveTo(0, n);
            for (int x = 0; x <= n; x += 8)
                w.lineTo(x, y + (float) (Math.sin(x / (95.0 + k * 22) + k * 1.9) * (22 + k * 5) + Math.sin(x / 41.0 + k) * 5));
            w.lineTo(n, n);
            w.close();
            p.setColor(hsv(hue + 4 * k, .86f, .60f - k * .085f));
            g.drawPath(w, p);
        }
        p.setColor(0xD0060814);
        p.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        p.setTextSize(170);
        p.setLetterSpacing(.06f);
        p.setTextAlign(Paint.Align.CENTER);
        g.drawText(word, 400, 590, p);
        return b;
    }

    private static int hsv(float h, float s, float v) {
        return Color.HSVToColor(new float[]{(h + 360) % 360, s, v});
    }

    static Bitmap plain(int top, int bottom) {
        Bitmap b = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, 0, 640, top, bottom, Shader.TileMode.CLAMP));
        new Canvas(b).drawRect(0, 0, 640, 640, p);
        p.setShader(null);
        p.setAntiAlias(true);
        p.setColor(Color.argb(120, 128, 128, 128));
        new Canvas(b).drawCircle(320, 300, 170, p);
        return b;
    }

    static WidgetState state(String title, String artist, Bitmap art) {
        return WidgetState.of(new Song(1, null, title, artist, "", null, "", "x.flac", "", 1000, 0, 0), art);
    }

    static Bitmap draw(RemoteViews v, float w, float h) {
        Context c = RuntimeEnvironment.getApplication();
        float d = c.getResources().getDisplayMetrics().density;
        FrameLayout host = new FrameLayout(c);
        View x = v.apply(c, host);
        host.addView(x);
        int pw = Math.round(w * d), ph = Math.round(h * d);
        host.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, pw, ph);
        if (android.os.Build.VERSION.SDK_INT >= 30) {              // on a real window: the round corners need the hardware path
            org.robolectric.android.controller.ActivityController<android.app.Activity> ctl =
                    org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
            ctl.get().addContentView(host, new FrameLayout.LayoutParams(pw, ph));
            Rig.idle();
            host.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY));
            host.layout(0, 0, pw, ph);
            Bitmap b = Rig.draw(host);
            ctl.pause().stop().destroy();
            return b;
        }
        Bitmap b = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        host.draw(new Canvas(b));
        return b;
    }

    static Bitmap one(WidgetState s, boolean playing, float w, float h) {
        return draw(PlayerWidget.one(RuntimeEnvironment.getApplication(), s, playing, w, h, 2e6), w, h);
    }

    private static void wallpaper(Canvas g, int w, int h) {
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, w * .4f, h, 0xFF141332, 0xFF7E60B4, Shader.TileMode.CLAMP));
        g.drawRect(0, 0, w, h, p);
    }

    @Test
    public void draws() throws Exception {
        int sdk = android.os.Build.VERSION.SDK_INT;
        WidgetState fig = state("Night Swim", "Paper Lanterns", sea(228, 20, "NIGHT"));
        Bitmap b = one(fig, true, 174, 200);
        Bitmap out = Bitmap.createBitmap(b.getWidth() + 200, b.getHeight() + 100, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(out);
        wallpaper(g, out.getWidth(), out.getHeight());
        g.drawBitmap(b, 80, 50, null);
        Rig.save(out, "w" + sdk + "_like");

        if (sdk >= 31) {                 // the picture in the launcher's list of widgets, and singles for the comparison sheet
            Rig.save(one(state("歌名", "歌手", sea(252, 330, "")), false, 174, 200), "w_preview");
            Rig.save(b, "w_blue");
            Rig.save(one(state("午後のレモネード", "夏野ひかる", sea(44, 30, "LEMON")), false, 174, 200), "w_yellow");
            Rig.save(one(state("さよなら、素晴らしき世界よ", "前島麻由", sea(340, 40, "SAKURA")), true, 174, 200), "w_pink");
            Rig.save(one(state("Lost in the White", "Nobody", plain(0xFFFFFFFF, 0xFFF4F4F4)), true, 174, 200), "w_white");
            Rig.save(one(state("Green Room", "The Ferns", sea(150, 60, "GREEN")), true, 378, 200), "w_wide");
        }

        Object[][] all = {
                {fig, true, 130f, 200f}, {fig, false, 174f, 174f}, {fig, true, 340f, 200f}, {fig, false, 260f, 200f},
                {state("さよなら、素晴らしき世界よ", "前島麻由/Mayu Maeshima", Rig.art(3)), true, 174f, 200f},
                {state("夏へのトンネル、さよならの出口 (オリジナル・サウンドトラック) Finale.", "eill", Rig.art(8)), false, 174f, 200f},
                {state("Lost in the White Morning Light", "Nobody", plain(0xFFFFFFFF, 0xFFF4F4F4)), true, 174f, 200f},
                {state("KILLA", "YOASOBI", plain(0xFFFFE94D, 0xFFFFC400)), true, 174f, 200f},
                {state("unravel", "millsage", plain(0xFF101010, 0xFF1C1C1C)), true, 174f, 200f},
                {state("HEART", "ReoNa", plain(0xFFFF9EB8, 0xFFE03050)), false, 174f, 200f},
                {state("02 New Generation", "", null), true, 174f, 200f},
                {state("omelette rice", "ReoNa", null), false, 340f, 180f},
                {null, false, 174f, 200f},
                {fig, true, 112f, 112f}, {fig, true, 269f, 117f}, {fig, true, 340f, 420f},
                {state("さよなら、素晴らしき世界よ、また会う日まで", "前島麻由/Mayu Maeshima", Rig.art(5)), true, 340f, 200f},
        };
        int W = 2300, x = 30, y = 30, row = 0;
        Bitmap sheet = Bitmap.createBitmap(W, 4200, Bitmap.Config.ARGB_8888);
        g = new Canvas(sheet);
        wallpaper(g, W, 4200);
        for (Object[] o : all) {
            Bitmap i = one((WidgetState) o[0], (Boolean) o[1], (Float) o[2], (Float) o[3]);
            if (x + i.getWidth() > W) {
                x = 30;
                y += row + 30;
                row = 0;
            }
            g.drawBitmap(i, x, y, null);
            x += i.getWidth() + 30;
            row = Math.max(row, i.getHeight());
        }
        Rig.save(Bitmap.createBitmap(sheet, 0, 0, W, Math.min(4200, y + row + 30)), "w" + sdk + "_all");
    }
}
