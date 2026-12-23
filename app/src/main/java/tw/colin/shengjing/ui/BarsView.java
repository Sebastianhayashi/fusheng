package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Three little bars that mark the current song in a list; they move while it plays. */
public final class BarsView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean moving;

    public BarsView(Context c) {
        super(c);
        p.setColor(Ui.ACCENT_TEXT);
        setContentDescription("目前歌曲");
    }

    public void setMoving(boolean m) {
        if (m == moving) return;
        moving = m;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Ui.dp(getContext(), 16), bw = s * 0.2f, gap = (s - 3 * bw) / 2;
        float x = (getWidth() - s) / 2f, bottom = (getHeight() + s) / 2f;
        double t = SystemClock.uptimeMillis() / 1000.0;
        for (int i = 0; i < 3; i++) {
            double k = moving ? 0.62 + 0.38 * Math.sin(t * (5.1 + i * 1.3) + i * 2.1) : (i == 1 ? 1 : 0.55);
            float h = (float) Math.max(bw, s * k);
            c.drawRoundRect(x, bottom - h, x + bw, bottom, bw / 2, bw / 2, p);
            x += bw + gap;
        }
        if (moving && isShown()) postInvalidateDelayed(50);
    }
}
