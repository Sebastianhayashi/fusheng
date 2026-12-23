package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * Correlation over the song, one thin bar per timeline cell (up = in phase, down = anti-phase, empty =
 * not analysed or silent), with the play position. Tap, or drag sideways, to jump there;
 * an up / down drag that starts here scrolls the page as usual.
 */
public final class CorrStripView extends View {
    public interface OnSeek {
        void onSeek(float fraction);
    }

    private final Paint bg = new Paint(), pos = new Paint(), up = new Paint(), down = new Paint(), axis = new Paint();
    private float[] values;
    private float playFraction = -1;
    private int markCell = -1;
    private OnSeek listener;
    private float downX, downY, scrub = -1;
    private boolean scrubbing;
    private final int slop;

    public CorrStripView(Context c) {
        super(c);
        bg.setColor(Ui.CHART);
        pos.setColor(0xFFE6E2FF);
        pos.setStrokeWidth(Ui.dp(c, 1.5f));
        up.setColor(Ui.GRAPH);
        down.setColor(Ui.NEG);
        axis.setColor(Ui.GRID);
        slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public void setOnSeek(OnSeek l) {
        listener = l;
    }

    public void setValues(float[] v, float playFraction, int markCell) {
        values = v;
        this.playFraction = playFraction;
        this.markCell = markCell;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        c.drawRoundRect(0, 0, w, h, Ui.dp(getContext(), 6), Ui.dp(getContext(), 6), bg);
        float mid = h * 0.62f;
        c.drawRect(0, mid, w, mid + 1, axis);
        if (values != null) {
            int n = values.length;
            float cw = w / n;
            for (int i = 0; i < n; i++) {
                float v = values[i];
                if (Float.isNaN(v)) continue;
                float x = i * cw;
                if (v >= 0) c.drawRect(x, mid - v * (mid - 3), x + Math.max(1f, cw), mid, up);
                else c.drawRect(x, mid, x + Math.max(1f, cw), mid - v * (h - mid - 3), down);
            }
            if (markCell >= 0) {
                float x = (markCell + 0.5f) * cw;
                Paint m = new Paint(down);
                m.setAlpha(120);
                c.drawRect(x - 3, 0, x + 3, h, m);
            }
        }
        float at = scrub >= 0 ? scrub : playFraction;
        if (at >= 0) {
            float x = at * w;
            c.drawLine(x, 0, x, h, pos);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float f = getWidth() <= 0 ? 0 : Math.max(0, Math.min(1, e.getX() / getWidth()));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                scrubbing = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scrubbing) {
                    float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
                    if (dx > slop && dx > dy) {
                        scrubbing = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }
                if (scrubbing) {
                    scrub = f;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                scrub = -1;
                playFraction = f;
                invalidate();
                if (listener != null) listener.onSeek(f);
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                scrub = -1;
                invalidate();
                return true;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
