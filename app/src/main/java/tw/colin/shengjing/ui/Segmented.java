package tw.colin.shengjing.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Two or more tabs in a dark pill; the selected one is filled purple (即時 | 整首抽樣分析). */
public final class Segmented extends LinearLayout {
    public interface OnSelect {
        void onSelect(int i);
    }

    private final TextView[] tabs;
    private int selected;
    private OnSelect listener;

    public Segmented(Context c, String... labels) {
        super(c);
        setOrientation(HORIZONTAL);
        setBackground(Ui.round(Ui.CARD, Ui.dp(c, 10)));
        int p = Ui.dp(c, 3);
        setPadding(p, p, p, p);
        tabs = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = Ui.text(c, labels[i], 14, Ui.TEXT2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8));
            t.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    select(idx, true);
                }
            });
            tabs[i] = t;
            addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        }
        select(0, false);
    }

    public void setOnSelect(OnSelect l) {
        listener = l;
    }

    public int selected() {
        return selected;
    }

    public void select(int i, boolean notify) {
        selected = i;
        for (int k = 0; k < tabs.length; k++) {
            boolean on = k == i;
            tabs[k].setBackground(on ? Ui.round(Ui.ACCENT_DIM, Ui.dp(getContext(), 8)) : null);
            tabs[k].setTextColor(on ? Ui.TEXT : Ui.TEXT2);
        }
        if (notify && listener != null) listener.onSelect(i);
    }
}
