package tw.colin.shengjing;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

import tw.colin.shengjing.ui.Ui;

/** 顏色設定: the main colour and the analysis colour, from presets or a custom HSV picker, with a live preview. */
public final class ColorSettingsDialog {
    private ColorSettingsDialog() {}

    static final int[] PRESETS = {
            0xFF8B7CF6, 0xFF6C8CF5, 0xFF38BDF8, 0xFF2DD4BF, 0xFF4ADE80, 0xFFA3E635,
            0xFFFACC15, 0xFFFB923C, 0xFFF87171, 0xFFF472B6, 0xFFC084FC, 0xFFE5E7EB,
    };
    static final String[] PRESET_NAMES = {"紫", "藍", "天藍", "青綠", "綠", "黃綠", "黃", "橘", "紅", "粉紅", "淡紫", "白"};

    public static void show(final Activity a) {
        final SharedPreferences prefs = Settings.get(a);
        final int[] accent = {prefs.getInt(Settings.THEME_ACCENT, 0)};
        final int[] graph = {prefs.getInt(Settings.THEME_GRAPH, 0)};
        int p = Ui.dp(a, 20);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(p, Ui.dp(a, 4), p, Ui.dp(a, 8));
        final Preview preview = new Preview(a);
        col.addView(preview, Ui.lp(-1, Ui.dp(a, 150)));

        final LinearLayout accentGrid = new LinearLayout(a), graphGrid = new LinearLayout(a);
        col.addView(Ui.bold(a, "主題色", 15, Ui.TEXT), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 16), 0, 0));
        col.addView(Ui.text(a, "播放按鈕、目前這句歌詞、選取的分頁和歌曲", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 4), 0, 0));
        col.addView(accentGrid, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
        col.addView(Ui.bold(a, "分析圖表色", 15, Ui.TEXT), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 16), 0, 0));
        col.addView(Ui.text(a, "採樣率數值、頻譜、時間頻譜圖、相位圖和相關度", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 4), 0, 0));
        col.addView(graphGrid, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));

        final Runnable[] refresh = new Runnable[1];
        refresh[0] = new Runnable() {
            @Override
            public void run() {
                int ac = accent[0] == 0 ? Ui.DEFAULT_ACCENT : accent[0];
                preview.set(ac, graph[0] == 0 ? ac : graph[0]);
                fillGrid(a, accentGrid, accent, false, refresh[0]);
                fillGrid(a, graphGrid, graph, true, refresh[0]);
            }
        };
        refresh[0].run();

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col);
        TextView title = Ui.bold(a, "顏色設定", 20, Ui.TEXT);
        title.setPadding(p, Ui.dp(a, 20), p, Ui.dp(a, 8));
        AlertDialog d = new AlertDialog.Builder(a)
                .setCustomTitle(title)
                .setView(sv)
                .setPositiveButton("套用", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        save(a, accent[0], graph[0]);
                    }
                })
                .setNeutralButton("恢復預設", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        save(a, 0, 0);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        Dialogs.tint(d);
    }

    private static void save(Activity a, int accent, int graph) {
        Settings.get(a).edit().putInt(Settings.THEME_ACCENT, accent).putInt(Settings.THEME_GRAPH, graph).apply();
        Ui.applyTheme(accent, graph);
        if (PlayerService.get() != null) PlayerService.get().repaintWidget();
        a.recreate();       // rebuild every screen in the new colours
    }

    /** Swatches: (for the analysis colour) "same as the main colour", the presets, and 自訂. */
    private static void fillGrid(final Activity a, LinearLayout grid, final int[] target, boolean followOption,
                                 final Runnable refresh) {
        grid.removeAllViews();
        grid.setOrientation(LinearLayout.VERTICAL);
        int perRow = a.getResources().getConfiguration().screenWidthDp >= 360 ? 7 : 5;
        LinearLayout row = null;
        int n = PRESETS.length + 1 + (followOption ? 1 : 0);
        boolean matched = false;
        for (int i = 0; i < n; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, Ui.margins(Ui.lp(-1, -2), 0, i == 0 ? 0 : Ui.dp(a, 8), 0, 0));
            }
            final int value;
            String label;
            int k = followOption ? i - 1 : i;
            boolean custom = k == PRESETS.length;
            if (followOption && i == 0) {
                value = 0;
                label = "同主題";
            } else if (custom) {
                value = -1;
                label = "自訂";
            } else {
                value = PRESETS[k];
                label = PRESET_NAMES[k];
            }
            boolean selected;
            if (value == -1) selected = !matched && target[0] != 0 && !isPreset(target[0]);
            else selected = target[0] == value || (!followOption && value == Ui.DEFAULT_ACCENT && target[0] == 0);
            if (selected) matched = true;
            int fill = value == 0 ? 0 : value == -1 ? (selected ? target[0] : 0) : value;
            View sw = swatch(a, fill, label, selected, value == -1);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (value == -1) {
                        int start = target[0] != 0 ? target[0] : Ui.DEFAULT_ACCENT;
                        pickCustom(a, start, new Picked() {
                            @Override
                            public void onPicked(int c) {
                                target[0] = c;
                                refresh.run();
                            }
                        });
                    } else {
                        target[0] = value;
                        refresh.run();
                    }
                }
            });
            row.addView(sw, Ui.lp(0, -2, 1));
        }
        if (row != null) for (int i = n % perRow; i > 0 && i < perRow; i++) row.addView(new View(a), Ui.lp(0, 1, 1));
    }

    private static boolean isPreset(int c) {
        for (int p : PRESETS) if (p == c) return true;
        return false;
    }

    private static View swatch(Context c, int color, String label, boolean selected, boolean custom) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView dot = new TextView(c);
        dot.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (color != 0) g.setColor(color);
        else if (custom) {
            g.setColors(new int[]{0xFFF87171, 0xFFFACC15, 0xFF4ADE80, 0xFF38BDF8, 0xFFC084FC});
            g.setGradientType(GradientDrawable.SWEEP_GRADIENT);
        } else {
            g.setColor(Ui.CARD);
            dot.setText("＝");
            dot.setTextColor(Ui.TEXT2);
        }
        g.setStroke(Ui.dp(c, selected ? 3 : 1), selected ? 0xFFFFFFFF : Ui.BORDER);
        dot.setBackground(g);
        if (selected && color != 0) {
            dot.setText("✓");
            dot.setTextColor(Ui.onColor(color));
        }
        l.addView(dot, Ui.lp(Ui.dp(c, 34), Ui.dp(c, 34)));
        TextView t = Ui.text(c, label, 11, selected ? Ui.TEXT : Ui.TEXT2);
        l.addView(t, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(c, 4), 0, 0));
        return l;
    }

    interface Picked {
        void onPicked(int color);
    }

    /** Hue / saturation / brightness sliders and a #RRGGBB field. */
    static void pickCustom(Activity a, int start, final Picked cb) {
        final float[] hsv = new float[3];
        Color.colorToHSV(start, hsv);
        int p = Ui.dp(a, 20);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(p, Ui.dp(a, 8), p, 0);
        final View sample = new View(a);
        col.addView(sample, Ui.lp(-1, Ui.dp(a, 56)));
        final SeekBar hue = bar(a, 360, (int) hsv[0]);
        final SeekBar sat = bar(a, 100, Math.round(hsv[1] * 100));
        final SeekBar val = bar(a, 100, Math.round(hsv[2] * 100));
        GradientDrawable rainbow = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000});
        rainbow.setCornerRadius(Ui.dp(a, 4));
        hue.setProgressDrawable(rainbow);
        col.addView(Ui.text(a, "色相", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 14), 0, 0));
        col.addView(hue, Ui.lp(-1, Ui.dp(a, 36)));
        col.addView(Ui.text(a, "飽和度", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 6), 0, 0));
        col.addView(sat, Ui.lp(-1, Ui.dp(a, 36)));
        col.addView(Ui.text(a, "亮度", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 6), 0, 0));
        col.addView(val, Ui.lp(-1, Ui.dp(a, 36)));
        final EditText hex = new EditText(a);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hex.setTextColor(Ui.TEXT);
        hex.setHint("#8B7CF6");
        hex.setHintTextColor(Ui.TEXT3);
        hex.setSingleLine(true);
        Dialogs.tint(hex);
        col.addView(hex, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
        final int[] cur = {start | 0xFF000000};
        final boolean[] fromHex = {false};
        final Runnable update = new Runnable() {
            @Override
            public void run() {
                cur[0] = Color.HSVToColor(new float[]{hue.getProgress(), sat.getProgress() / 100f, val.getProgress() / 100f});
                sample.setBackground(Ui.round(cur[0], Ui.dp(sample.getContext(), 10)));
                GradientDrawable sd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{Color.HSVToColor(new float[]{hue.getProgress(), 0, val.getProgress() / 100f}),
                                Color.HSVToColor(new float[]{hue.getProgress(), 1, val.getProgress() / 100f})});
                sd.setCornerRadius(Ui.dp(sample.getContext(), 4));
                sat.setProgressDrawable(sd);
                GradientDrawable vd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0xFF000000, Color.HSVToColor(new float[]{hue.getProgress(), sat.getProgress() / 100f, 1})});
                vd.setCornerRadius(Ui.dp(sample.getContext(), 4));
                val.setProgressDrawable(vd);
                if (!fromHex[0]) hex.setText(String.format(Locale.US, "#%06X", cur[0] & 0xFFFFFF));
            }
        };
        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (user) update.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        };
        hue.setOnSeekBarChangeListener(l);
        sat.setOnSeekBarChangeListener(l);
        val.setOnSeekBarChangeListener(l);
        hex.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a1, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a1, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                String t = e.toString().trim().replace("#", "");
                if (!t.matches("[0-9A-Fa-f]{6}")) return;
                int c = 0xFF000000 | Integer.parseInt(t, 16);
                if (c == cur[0]) return;
                float[] h = new float[3];
                Color.colorToHSV(c, h);
                hue.setProgress(Math.round(h[0]));
                sat.setProgress(Math.round(h[1] * 100));
                val.setProgress(Math.round(h[2] * 100));
                fromHex[0] = true;
                update.run();
                fromHex[0] = false;
                cur[0] = c;
                sample.setBackground(Ui.round(c, Ui.dp(sample.getContext(), 10)));
            }
        });
        update.run();
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("自訂顏色")
                .setView(col)
                .setPositiveButton("確定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        cb.onPicked(cur[0]);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        Dialogs.tint(d);
    }

    private static SeekBar bar(Context c, int max, int value) {
        SeekBar s = new SeekBar(c);
        s.setMax(max);
        s.setProgress(value);
        s.setSplitTrack(false);
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        return s;
    }

    /** A small mock-up of the player in the chosen colours. */
    static final class Preview extends View {
        private int accent = Ui.DEFAULT_ACCENT, graph = Ui.DEFAULT_ACCENT;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Preview(Context c) {
            super(c);
        }

        private void shrink(String s, float room) {
            float t = p.measureText(s);
            if (t > room) p.setTextSize(p.getTextSize() * room / t);
        }

        void set(int accent, int graph) {
            this.accent = accent;
            this.graph = Ui.readable(graph);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Ui.dp(getContext(), 12);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.PANEL);
            c.drawRoundRect(0, 0, w, h, r, r, p);
            float pad = Ui.dp(getContext(), 14);
            // left: play button, a selected tab, the current lyric line
            float cx = pad + Ui.dp(getContext(), 22), cy = h * 0.32f;
            p.setColor(accent);
            c.drawCircle(cx, cy, Ui.dp(getContext(), 22), p);
            p.setColor(Ui.onColor(accent));
            path.reset();
            float s = Ui.dp(getContext(), 8);
            path.moveTo(cx - s * 0.6f, cy - s);
            path.lineTo(cx + s, cy);
            path.lineTo(cx - s * 0.6f, cy + s);
            path.close();
            c.drawPath(path, p);
            float tx = pad;
            float ty = h * 0.62f;
            int dim = Ui.mix(accent, 0xFF000000, 0.32f);
            p.setColor(dim);
            c.drawRoundRect(tx, ty, tx + Ui.dp(getContext(), 64), ty + Ui.dp(getContext(), 24), Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), p);
            p.setColor(Ui.onColor(dim));
            p.setTextSize(Ui.sp(getContext(), 12));
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("播放", tx + Ui.dp(getContext(), 32), ty + Ui.dp(getContext(), 16.5f), p);
            p.setColor(Ui.readable(accent));
            p.setTextSize(Ui.sp(getContext(), 14));
            p.setFakeBoldText(true);
            p.setTextAlign(Paint.Align.LEFT);
            shrink("目前這句歌詞", w * 0.48f - pad - Ui.dp(getContext(), 8));
            c.drawText("目前這句歌詞", pad, h - pad + Ui.dp(getContext(), 2), p);
            p.setFakeBoldText(false);
            // right: a little spectrum and a sample-rate value
            float gx0 = w * 0.48f, gx1 = w - pad, gy0 = pad, gy1 = h - pad - Ui.dp(getContext(), 22);
            p.setColor(Ui.CHART);
            c.drawRoundRect(gx0, gy0, gx1, gy1, Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), p);
            path.reset();
            path.moveTo(gx0, gy1);
            int n = 40;
            for (int i = 0; i <= n; i++) {
                float x = gx0 + (gx1 - gx0) * i / n;
                double v = 0.15 + 0.75 * Math.pow(i / (double) n, 0.6) + 0.06 * Math.sin(i * 1.7);
                path.lineTo(x, (float) (gy0 + (gy1 - gy0) * Math.min(1, v)));
            }
            path.lineTo(gx1, gy1);
            path.close();
            p.setShader(new LinearGradient(0, gy0, 0, gy1, Ui.alpha(graph, 0xAA), Ui.alpha(graph, 0x18), Shader.TileMode.CLAMP));
            c.drawPath(path, p);
            p.setShader(null);
            p.setColor(Ui.mix(graph, 0xFFFFFFFF, 0.4f));
            p.setTextSize(Ui.sp(getContext(), 14));
            p.setFakeBoldText(true);
            shrink("96 kHz · 24 bit", gx1 - gx0);
            c.drawText("96 kHz · 24 bit", gx0, h - pad + Ui.dp(getContext(), 2), p);
            p.setFakeBoldText(false);
        }
    }
}
