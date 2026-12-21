package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Vertical correlation meter: +1 top, 0 middle, −1 bottom; the bar grows from 0 toward the value. */
public final class CorrMeterView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG),
            label = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint();
    private double value = Double.NaN;

    public CorrMeterView(Context c) {
        super(c);
        track.setColor(Ui.CARD);
        bar.setColor(Ui.ACCENT);
        label.setColor(Ui.TEXT2);
        label.setTextSize(Ui.sp(c, 11));
        label.setTextAlign(Paint.Align.RIGHT);
        tick.setColor(Ui.TEXT3);
    }

    public void setValue(double v) {
        value = v;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float top = Ui.dp(getContext(), 18), bot = h - Ui.dp(getContext(), 18);
        float bw = Ui.dp(getContext(), 8);
        float x0 = Ui.dp(getContext(), 4), x1 = x0 + bw;
        c.drawRoundRect(x0, top, x1, bot, bw / 2, bw / 2, track);
        float mid = (top + bot) / 2;
        c.drawRect(x0 - 2, mid - 1, x1 + 2, mid + 1, tick);
        float tx = w - Ui.dp(getContext(), 1);
        c.drawText("+1", tx, top + label.getTextSize() * 0.4f, label);
        c.drawText("0", tx, mid + label.getTextSize() * 0.35f, label);
        c.drawText("−1", tx, bot + label.getTextSize() * 0.3f, label);
        if (Double.isNaN(value)) return;
        float y = mid - (float) value * (bot - top) / 2;
        bar.setColor(value < 0 ? Ui.NEG : Ui.ACCENT);
        c.drawRect(x0, Math.min(mid, y), x1, Math.max(mid, y), bar);
    }
}
