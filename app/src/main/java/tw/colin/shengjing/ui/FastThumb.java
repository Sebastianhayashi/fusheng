package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.ListView;

/**
 * Slim scroll handle for a long list. Shows while the list moves, fades out after; drag it to run through the list
 * with a bubble that says where you are.
 */
public final class FastThumb extends View {
    public interface Labels {
        /** Short text for a list position (its first letter), or "". */
        String labelAt(int position);
    }

    private final ListView list;
    private final Labels labels;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float fraction;
    private boolean dragging, usable;
    private float grab;
    private String label = "";

    public FastThumb(Context c, ListView list, Labels labels) {
        super(c);
        this.list = list;
        this.labels = labels;
        text.setTextSize(Ui.sp(c, 22));
        text.setFakeBoldText(true);
        text.setTextAlign(Paint.Align.CENTER);
        setAlpha(0f);
        list.setVerticalScrollBarEnabled(false);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_IDLE) hideSoon();
                else show();
            }

            @Override
            public void onScroll(AbsListView v, int first, int visible, int total) {
                usable = visible > 0 && total > visible * 3;
                if (!dragging) {
                    View top = v.getChildAt(0);
                    float in = top == null || top.getHeight() == 0 ? 0 : -top.getTop() / (float) top.getHeight();
                    fraction = total <= visible ? 0 : Math.max(0, Math.min(1, (first + in) / (total - visible)));
                }
                invalidate();
            }
        });
    }

    private void show() {
        if (!usable) return;
        animate().cancel();
        setAlpha(1f);
    }

    private void hideSoon() {
        if (dragging) return;
        animate().alpha(0f).setStartDelay(900).setDuration(250);
    }

    private float thumbH() {
        return Ui.dp(getContext(), 48);
    }

    private float thumbTop() {
        float pad = Ui.dp(getContext(), 6);
        return pad + fraction * (getHeight() - 2 * pad - thumbH() - list.getPaddingBottom());
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!usable) return;
        float w = Ui.dp(getContext(), dragging ? 6 : 4), right = getWidth() - Ui.dp(getContext(), 4), t = thumbTop();
        p.setColor(dragging ? Ui.ACCENT : 0x99A6A2B8);
        r.set(right - w, t, right, t + thumbH());
        c.drawRoundRect(r, w / 2, w / 2, p);
        if (dragging && !label.isEmpty()) {
            float rad = Ui.dp(getContext(), 26), cx = right - Ui.dp(getContext(), 34) - rad;
            float cy = Math.max(rad, t + thumbH() / 2);
            c.drawCircle(cx, cy, rad, p);
            text.setColor(Ui.onColor(Ui.ACCENT));
            float full = text.getTextSize(), wide = text.measureText(label);
            if (wide > rad * 1.5f) text.setTextSize(full * rad * 1.5f / wide);        // numbers with several digits
            c.drawText(label, cx, cy - (text.ascent() + text.descent()) / 2, text);
            text.setTextSize(full);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float t = thumbTop(), slop = Ui.dp(getContext(), 10);
                if (!usable || getAlpha() < 0.3f || e.getX() < getWidth() - Ui.dp(getContext(), 32)
                        || e.getY() < t - slop || e.getY() > t + thumbH() + slop) return false;
                dragging = true;
                grab = e.getY() - t;
                getParent().requestDisallowInterceptTouchEvent(true);
                show();
                move(e.getY());
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (dragging) move(e.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                hideSoon();
                return true;
        }
        return true;
    }

    private void move(float y) {
        float pad = Ui.dp(getContext(), 6);
        float span = getHeight() - 2 * pad - thumbH() - list.getPaddingBottom();
        fraction = Math.max(0, Math.min(1, (y - grab - pad) / Math.max(1, span)));
        int count = list.getCount();
        int visible = Math.max(1, list.getChildCount());
        int pos = Math.round(fraction * Math.max(0, count - visible));
        list.setSelectionFromTop(pos, 0);
        String l = labels.labelAt(pos);
        label = TextUtils.isEmpty(l) ? "" : l;
        invalidate();
    }
}
