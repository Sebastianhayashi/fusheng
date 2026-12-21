package tw.colin.shengjing.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours of the desktop app's dark purple theme, and small view-building helpers. */
public final class Ui {
    public static final int BG = 0xFF14121B;
    public static final int PANEL = 0xFF1C1A26;
    public static final int CARD = 0xFF242130;
    public static final int CARD_HI = 0xFF2B2740;
    public static final int BORDER = 0xFF2E2A3C;
    /** Default main colour (the desktop app's purple). */
    public static final int DEFAULT_ACCENT = 0xFF8B7CF6;
    // Main colour and its shades: set by applyTheme from the user's choice.
    public static int ACCENT = DEFAULT_ACCENT;
    public static int ACCENT_DIM = 0xFF5B4DC4;      // selected tab / filled pill
    public static int ACCENT_SOFT = 0x338B7CF6;
    public static int ACCENT_LIGHT = 0xFFD9D3FF;    // highlighted text on dark
    public static int ACCENT_PALE = 0xFFB9B0F0;     // badge / current romaji
    // Analysis colour (spectrum, spectrogram, phase graph, correlation, sample-rate values)
    public static int GRAPH = DEFAULT_ACCENT;
    public static int GRAPH_LIGHT = 0xFFB3A8FF;
    public static int GRAPH_DIM = 0xFF5B4DC4;
    public static final int TEXT = 0xFFECEAF4;
    public static final int TEXT2 = 0xFFA6A2B8;
    public static final int TEXT3 = 0xFF6F6A82;
    public static final int GRID = 0xFF2A2638;
    public static final int NEG = 0xFFE8708A;
    public static int SEL_BG = 0xFF2A2445;
    public static int SEL_BORDER = 0xFF4B3F86;

    private Ui() {}

    /** Mixes a toward b by t (0 = a, 1 = b), opaque result. */
    public static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    public static int alpha(int c, int a) {
        return (c & 0x00FFFFFF) | (a << 24);
    }

    /** Sets the main and analysis colours and every shade derived from them. graph 0 = same as the main colour. */
    public static void applyTheme(int accent, int graph) {
        if (accent == 0) accent = DEFAULT_ACCENT;
        accent |= 0xFF000000;
        if (graph == 0) graph = accent;
        graph |= 0xFF000000;
        ACCENT = accent;
        ACCENT_DIM = mix(accent, 0xFF000000, 0.32f);
        ACCENT_SOFT = alpha(accent, 0x33);
        ACCENT_LIGHT = mix(accent, 0xFFFFFFFF, 0.7f);
        ACCENT_PALE = mix(accent, 0xFFFFFFFF, 0.45f);
        SEL_BG = mix(accent, PANEL, 0.82f);
        SEL_BORDER = mix(accent, PANEL, 0.5f);
        GRAPH = graph;
        GRAPH_LIGHT = mix(graph, 0xFFFFFFFF, 0.4f);
        GRAPH_DIM = mix(graph, 0xFF000000, 0.32f);
    }

    /** Text that reads on top of a filled colour: dark on light colours, white otherwise. */
    public static int onColor(int c) {
        double l = 0.2126 * ((c >> 16) & 0xFF) + 0.7152 * ((c >> 8) & 0xFF) + 0.0722 * (c & 0xFF);
        return l > 170 ? 0xFF14121B : 0xFFFFFFFF;
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable round(int color, float radiusPx, int strokeColor, int strokePx) {
        GradientDrawable d = round(color, radiusPx);
        d.setStroke(strokePx, strokeColor);
        return d;
    }

    public static Drawable ripple(Drawable content, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, round(0xFFFFFFFF, radiusPx));
    }

    public static TextView text(Context c, String s, float sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static TextView bold(Context c, String s, float sizeSp, int color) {
        TextView t = text(c, s, sizeSp, color);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        return t;
    }

    /** A rounded panel like the desktop app's cards. */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(PANEL, dp(c, 14), BORDER, 1));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, int l, int t, int r, int b) {
        p.setMargins(l, t, r, b);
        return p;
    }

    public static View space(Context c, int wPx, int hPx) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(wPx, hPx));
        return v;
    }

    /** "Title ........ hint" header row of a card. */
    public static LinearLayout header(Context c, String title, TextView hint) {
        LinearLayout r = row(c);
        TextView t = bold(c, title, 16, TEXT);
        r.addView(t, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (hint != null) r.addView(hint);
        return r;
    }

    /** Small dark cell with a label over a value, like 原始採樣率 / 96 kHz. */
    public static final class Stat {
        public final LinearLayout view;
        public final TextView label, value;

        public Stat(Context c, String label) {
            view = new LinearLayout(c);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setBackground(round(CARD, dp(c, 10)));
            int p = dp(c, 9);
            view.setPadding(p, p, p, p);
            this.label = text(c, label, 11, TEXT2);
            this.value = bold(c, "—", 15, TEXT);
            view.addView(this.label);
            view.addView(this.value, margins(lp(-2, -2), 0, dp(c, 6), 0, 0));
        }
    }

    /** Row of equally wide stat cells. */
    public static LinearLayout statRow(Context c, Stat... cells) {
        LinearLayout r = row(c);
        for (int i = 0; i < cells.length; i++) {
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) p.leftMargin = dp(c, 6);
            r.addView(cells[i].view, p);
        }
        return r;
    }

    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        if (s >= 3600) return String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
