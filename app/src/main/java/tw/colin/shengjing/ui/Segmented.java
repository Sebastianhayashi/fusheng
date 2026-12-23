package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Choose one of a few. Three looks: chips (separate pills, for the top of a page), a compact switch that sits at
 * the right end of a heading (檔案 | 裝置), and plain words with a mark under the chosen one (歌曲 · 歌詞).
 */
public final class Segmented extends LinearLayout {
    public static final int CHIPS = 0, SWITCH = 1, WORDS = 2;

    public interface OnSelect {
        void onSelect(int i);
    }

    private final TextView[] tabs;
    private final View[] marks;
    private final int style;
    private int selected;
    private OnSelect listener;
    private int selColor = 0;

    public Segmented(Context c, int style, String... labels) {
        super(c);
        this.style = style;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        if (style == SWITCH) {
            setBackground(Ui.round(Ui.CARD, Ui.dp(c, 10)));
            int p = Ui.dp(c, 3);
            setPadding(p, p, p, p);
        }
        tabs = new TextView[labels.length];
        marks = new View[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = Ui.text(c, labels[i], style == SWITCH ? 13 : style == WORDS ? 16 : 14, Ui.TEXT2);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            View cell = t;
            LayoutParams lp;
            if (style == WORDS) {
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                col.setGravity(Gravity.CENTER);
                col.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
                col.addView(t, Ui.lp(-2, -2));
                marks[i] = new View(c);
                marks[i].setBackground(Ui.round(Ui.ACCENT_TEXT, Ui.dp(c, 1.5f)));
                col.addView(marks[i], Ui.margins(Ui.lp(Ui.dp(c, 18), Ui.dp(c, 3)), 0, Ui.dp(c, 5), 0, 0));
                cell = col;
                lp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(c, 44));
            } else if (style == SWITCH) {
                t.setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6));
                lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            } else {
                t.setMinHeight(Ui.dp(c, 36));
                t.setPadding(Ui.dp(c, 16), Ui.dp(c, 6), Ui.dp(c, 16), Ui.dp(c, 6));
                lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = Ui.dp(c, 8);
            }
            cell.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx != selected) select(idx, true);
                }
            });
            tabs[i] = t;
            addView(cell, lp);
        }
        select(0, false);
    }

    /** Fill colour of the selected one (default: the main colour). */
    public void setSelectedColor(int c) {
        selColor = c;
        select(selected, false);
    }

    public void setOnSelect(OnSelect l) {
        listener = l;
    }

    public int selected() {
        return selected;
    }

    public void select(int i, boolean notify) {
        selected = i;
        Context c = getContext();
        for (int k = 0; k < tabs.length; k++) {
            boolean on = k == i;
            TextView t = tabs[k];
            t.setSelected(on);
            if (style == WORDS) {
                t.setTextColor(on ? Ui.TEXT : Ui.TEXT2);
                t.setTypeface(Typeface.create(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL));
                marks[k].setVisibility(on ? VISIBLE : INVISIBLE);
                continue;
            }
            int fill = selColor != 0 ? selColor : style == CHIPS ? Ui.ACCENT : Ui.ACCENT_DIM;
            float r = Ui.dp(c, style == CHIPS ? 18 : 8);
            t.setBackground(Ui.ripple(Ui.round(on ? fill : style == CHIPS ? Ui.CARD : 0, r), r));
            t.setTextColor(on ? Ui.onColor(fill) : Ui.TEXT2);
        }
        if (notify && listener != null) listener.onSelect(i);
    }
}
