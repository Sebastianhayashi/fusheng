package tw.colin.shengjing;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The home screen widget: the cover on top fading into a dark shade of its own colour, title and artist over the lower
 * edge, and previous / play / next. {@link PlayerService} calls {@link #push} whenever the song or the play state
 * changes; the system asks for an update when a widget is added or resized and after a restart.
 */
public final class PlayerWidget extends AppWidgetProvider {
    /** Share of the height the picture takes in widget_card.xml. */
    private static final float PICTURE = .67f;
    /** What launchers that don't tell the size are assumed to show, dp. */
    private static final float DEF_W = 170, DEF_H = 195;

    @Override
    public void onUpdate(final Context c, final AppWidgetManager m, final int[] ids) {
        PlayerService svc = PlayerService.get();
        final boolean playing = svc != null && svc.wantsPlaying();
        WidgetState st = svc != null ? svc.widgetState() : null;
        if (st == null) st = WidgetState.load(c);
        push(c, m, ids, st, playing);
        if (st != null) return;
        final long last = Settings.get(c).getLong(Settings.LAST_SONG, -1);
        if (last < 0 || !Library.canRead(c)) return;
        // added before the app was opened once since this version: look the last song up
        final PendingResult wait = goAsync();
        new Thread("widget") {
            @Override
            public void run() {
                try {
                    Song s = Library.byId(c, last);
                    if (s == null) return;
                    WidgetState w = WidgetState.of(s, PlayerService.readCover(c, s));
                    w.save(c);
                    push(c, m, ids, w, playing);
                } finally {
                    if (wait != null) wait.finish();
                }
            }
        }.start();
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        onUpdate(c, m, new int[]{id});
    }

    /** Shows this state in every widget on the home screen. */
    static void push(Context c, WidgetState st, boolean playing) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids;
        try {
            ids = m.getAppWidgetIds(new ComponentName(c, PlayerWidget.class));
        } catch (RuntimeException e) {
            return;
        }
        if (ids != null && ids.length > 0) push(c, m, ids, st, playing);
    }

    private static void push(Context c, AppWidgetManager m, int[] ids, WidgetState st, boolean playing) {
        for (int id : ids) {
            Bundle o = m.getAppWidgetOptions(id);
            for (float scale = 1; scale > .2f; scale /= 2) {
                try {
                    m.updateAppWidget(id, build(c, st, playing, o, scale));
                    break;
                } catch (RuntimeException e) {
                    // a picture too large for this launcher: once more with a smaller one
                    android.util.Log.w("PlayerWidget", "update failed", e);
                }
            }
        }
    }

    // ------------------------------------------------------------------ one update

    static RemoteViews build(Context c, WidgetState st, boolean playing, Bundle o, float scale) {
        List<SizeF> sizes = new ArrayList<SizeF>();
        boolean exact = false;
        if (Build.VERSION.SDK_INT >= 31 && o != null) {
            ArrayList<SizeF> l = o.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (l != null) for (SizeF s : l)
                if (s != null && s.getWidth() > 0 && s.getHeight() > 0 && !sizes.contains(s) && sizes.size() < 6) sizes.add(s);
            exact = !sizes.isEmpty();
        }
        if (!exact) {
            float minW = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
            float maxW = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH);
            float minH = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
            float maxH = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
            if (minW <= 0) minW = maxW > 0 ? maxW : DEF_W;
            if (maxH <= 0) maxH = minH > 0 ? minH : DEF_H;
            sizes.add(new SizeF(minW, maxH));                                    // upright
            SizeF side = new SizeF(maxW > 0 ? maxW : minW, minH > 0 ? minH : maxH);
            if (!side.equals(sizes.get(0))) sizes.add(side);                     // on its side
        }
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        // the system allows one and a half screens of pictures per update; stay well below it
        double budget = 0.8 * dm.widthPixels * dm.heightPixels / sizes.size();
        List<RemoteViews> v = new ArrayList<RemoteViews>();
        for (SizeF s : sizes) v.add(one(c, st, playing, s.getWidth(), s.getHeight(), budget * scale * scale));
        if (exact) {
            Map<SizeF, RemoteViews> map = new HashMap<SizeF, RemoteViews>();
            for (int i = 0; i < v.size(); i++) map.put(sizes.get(i), v.get(i));
            return new RemoteViews(map);
        }
        return v.size() == 1 ? v.get(0) : new RemoteViews(v.get(1), v.get(0));
    }

    /** Wide enough for the cover on the left and the text and buttons beside it? */
    static boolean isWide(float w, float h) {
        return w > h * 1.3f && w >= .86f * h + 124;
    }

    /** The widget at one size in dp. */
    static RemoteViews one(Context c, WidgetState st, boolean playing, float w, float h, double maxPixels) {
        float den = c.getResources().getDisplayMetrics().density;
        boolean wide = isWide(w, h);
        RemoteViews v = new RemoteViews(c.getPackageName(), wide ? R.layout.widget_wide : R.layout.widget_card);
        int accent = Settings.get(c).getInt(Settings.THEME_ACCENT, 0);
        if (accent == 0) accent = c.getColor(R.color.accent);
        boolean art = st != null && st.cover != null;
        WidgetColors col = art ? st.colors : plain(accent);

        // colours
        if (Build.VERSION.SDK_INT >= 31)
            v.setColorStateList(android.R.id.background, "setBackgroundTintList", ColorStateList.valueOf(col.bg));
        v.setInt(R.id.wg_fill, "setColorFilter", col.bg);
        v.setTextColor(R.id.wg_title, col.tint);
        v.setTextColor(R.id.wg_artist, col.tint2);
        v.setInt(R.id.wg_prev, "setColorFilter", col.tint2);
        v.setInt(R.id.wg_play, "setColorFilter", col.tint);
        v.setInt(R.id.wg_next, "setColorFilter", col.tint2);
        if (!wide) {
            v.setInt(R.id.wg_fade, "setColorFilter", col.bg);
            v.setInt(R.id.wg_shade, "setColorFilter", col.bg);
        }

        // picture
        float pw = wide ? h : w, ph = wide ? h : h * PICTURE;
        v.setImageViewBitmap(R.id.wg_cover, picture(c, art ? st.cover : null, accent, col, pw * den, ph * den, wide, maxPixels));

        // text, sized for the room there is
        float unit = Math.min(w, h * .87f);
        float base = wide ? clamp(h * .105f, 14, 21) : clamp(unit * .099f, 12.5f, 26);
        float side = wide ? 10 : w * .06f, left = wide ? h * .84f : side;
        float room = w - left - side;
        String title = st == null ? c.getString(R.string.app_name) : st.title;
        String artist = st == null ? c.getString(R.string.widget_empty) : st.artist;
        float size = base;
        int lines = 1;
        Paint p = new Paint();
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(100);
        float need = p.measureText(title) / 100 * base * 1.03f;
        if (need > room) {
            size = Math.max(base * .8f, base * room / need);
            if (need * .8f > room && h >= 130) lines = 2;            // too long for one line even when smaller
        }
        if (!wide) {
            float shade = col.shade(lines == 2);
            v.setInt(R.id.wg_shade, "setImageAlpha", Math.round(shade * 255));
            v.setViewVisibility(R.id.wg_shade, shade > .02f ? View.VISIBLE : View.INVISIBLE);
        }
        v.setTextViewText(R.id.wg_title, title);
        v.setTextViewTextSize(R.id.wg_title, TypedValue.COMPLEX_UNIT_DIP, size);
        v.setInt(R.id.wg_title, "setMaxLines", lines);
        v.setTextViewText(R.id.wg_artist, artist);
        v.setTextViewTextSize(R.id.wg_artist, TypedValue.COMPLEX_UNIT_DIP, Math.max(11.5f, base * .88f));
        v.setViewVisibility(R.id.wg_artist, artist.isEmpty() ? View.GONE : View.VISIBLE);
        v.setViewPadding(R.id.wg_artist, 0, px(base * .34f, den), 0, 0);
        if (wide) v.setViewPadding(R.id.wg_texts, px(left, den), 0, px(side, den), 0);
        else v.setViewPadding(R.id.wg_texts, px(side, den), 0, px(side, den), px(h * .042f, den));

        // buttons: the round one takes a fifth of the height, the whole cell around each can be pressed
        float rowPad = wide ? 0 : w * .035f, rowH = wide ? clamp(h * .36f, 46, 76) : h * (1 - PICTURE);
        float cell = (room(wide, w, left, side) - 2 * rowPad) / 3;
        float round = wide ? Math.min(clamp(h * .28f, 42, 64), cell - 2) : Math.min(clamp(unit * .23f, 32, 84), Math.min(rowH - 6, cell - 2));
        float icon = round * .44f;
        if (wide && Build.VERSION.SDK_INT >= 31) v.setViewLayoutHeight(R.id.wg_row, rowH, TypedValue.COMPLEX_UNIT_DIP);
        if (wide && Build.VERSION.SDK_INT < 31) {
            rowH = 52;
            round = Math.min(48, cell - 2);
            icon = round * .44f;
        }
        v.setViewPadding(R.id.wg_row, px(rowPad, den), 0, px(rowPad, den), 0);
        float up = wide ? 0 : Math.min(h * .028f, (rowH - round) / 2 - 1);       // a little above the middle of the lower part
        pad(v, R.id.wg_prev, cell, rowH, icon, up, den);
        pad(v, R.id.wg_play, cell, rowH, round, up, den);
        pad(v, R.id.wg_next, cell, rowH, icon, up, den);
        v.setImageViewResource(R.id.wg_play, playing ? R.drawable.widget_pause : R.drawable.widget_play);
        v.setContentDescription(R.id.wg_play, playing ? "暫停" : "播放");

        // taps
        PendingIntent open = PendingIntent.getActivity(c, 10, new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(android.R.id.background, open);
        v.setOnClickPendingIntent(R.id.wg_prev, st == null ? open : action(c, PlayerService.ACT_PREV, 11));
        v.setOnClickPendingIntent(R.id.wg_play, st == null ? open : action(c, PlayerService.ACT_TOGGLE, 12));
        v.setOnClickPendingIntent(R.id.wg_next, st == null ? open : action(c, PlayerService.ACT_NEXT, 13));
        return v;
    }

    private static float room(boolean wide, float w, float left, float side) {
        return wide ? w - left - side : w;
    }

    /** Starts the player even when the app isn't running; a tap on a widget is one of the cases Android allows that for. */
    private static PendingIntent action(Context c, String a, int code) {
        Intent i = new Intent(c, PlayerService.class).setAction(a).putExtra(PlayerService.EXTRA_FOREGROUND, true);
        return PendingIntent.getForegroundService(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void pad(RemoteViews v, int id, float w, float h, float content, float up, float den) {
        float x = Math.max(0, (w - content) / 2), y = Math.max(0, (h - content) / 2);
        v.setViewPadding(id, px(x, den), px(Math.max(0, y - up), den), px(x, den), px(y + up, den));
    }

    private static int px(float dp, float den) {
        return Math.round(dp * den);
    }

    private static float clamp(float x, float lo, float hi) {
        return Math.max(lo, Math.min(hi, x));
    }

    private static WidgetColors plain(int accent) {
        float[] a = WidgetColors.hsv(accent);
        return WidgetColors.from(a[0], a[1], 0.02);
    }

    // ------------------------------------------------------------------ the picture

    /**
     * The part of the cover for a w x h px space, or a quiet stand-in when there is none. For the wide layout the right
     * edge already fades out; before Android 12 the outer corners are already round.
     */
    static Bitmap picture(Context c, Bitmap cover, int accent, WidgetColors col, float w, float h, boolean wide, double maxPixels) {
        float k = (float) Math.min(1, Math.sqrt(maxPixels / (w * h)));
        if (cover != null) k = Math.min(k, Math.max(1, cover.getWidth()) * 1.25f / w);       // no use in blowing it up here
        int bw = Math.max(8, Math.round(w * k)), bh = Math.max(8, Math.round(h * k));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        if (Build.VERSION.SDK_INT < 31) {
            float r = c.getResources().getDimension(R.dimen.widget_radius) * k;
            Path p = new Path();
            p.addRoundRect(new RectF(0, 0, bw, bh), wide ? new float[]{r, r, 0, 0, 0, 0, r, r} : new float[]{r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
            Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.drawPath(p, m);
        } else {
            g.drawColor(0xFF000000);
        }
        Paint in = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        in.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        if (cover != null) {
            int cw = cover.getWidth(), ch = cover.getHeight();
            Rect src;
            if (bw * (long) ch >= bh * (long) cw) {                       // the lower part is hidden: show rather the upper one
                int part = Math.max(1, Math.round(cw * (float) bh / bw)), top = Math.round((ch - part) * .22f);
                src = new Rect(0, top, cw, top + part);
            } else {
                int part = Math.max(1, Math.round(ch * (float) bw / bh)), l = (cw - part) / 2;
                src = new Rect(l, 0, l + part, ch);
            }
            g.drawBitmap(cover, src, new Rect(0, 0, bw, bh), in);
        } else {
            float[] a = WidgetColors.hsv(accent);
            in.setShader(new LinearGradient(0, 0, bw, bh, WidgetColors.rgb(a[0], a[1] * .9f, .62f),
                    WidgetColors.rgb((a[0] + 24) % 360, a[1], .30f), Shader.TileMode.CLAMP));
            g.drawRect(0, 0, bw, bh, in);
            in.setShader(null);
            Drawable note = c.getDrawable(R.drawable.ic_note).mutate();
            note.setTint(col.tint & 0x00FFFFFF | 0xB0000000);
            int half = Math.round(Math.min(bw, bh) * .19f), cy = Math.round(bh * (wide ? .5f : .36f)), cx = Math.round(bw * (wide ? .42f : .5f));
            note.setBounds(cx - half, cy - half, cx + half, cy + half);
            note.draw(g);
        }
        if (wide) {
            Paint f = new Paint();
            f.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            f.setShader(new LinearGradient(bw * .48f, 0, bw, 0, new int[]{0xFF000000, 0xE6000000, 0x8A000000, 0x24000000, 0},
                    new float[]{0, .25f, .55f, .85f, 1}, Shader.TileMode.CLAMP));
            g.drawRect(0, 0, bw, bh, f);
        }
        return b;
    }
}
