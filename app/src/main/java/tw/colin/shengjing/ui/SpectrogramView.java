package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import tw.colin.shengjing.analysis.LiveAnalyzer;

/** Scrolling spectrogram of the last ~30 s: time across (now at the right), frequency up. */
public final class SpectrogramView extends View {
    private static final float LO = -100f, HI = -20f;
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), bg = new Paint(),
            bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] palette = new int[256];
    private Bitmap bmp;             // GRAM_COLS x GRAM_ROWS, column (count % COLS) is the newest written
    private long drawnCount = -1;
    private int rate = 48000;
    private final int[] colPixels = new int[LiveAnalyzer.GRAM_ROWS];

    public SpectrogramView(Context c) {
        super(c);
        label.setColor(Ui.TEXT2);
        label.setTextSize(Ui.sp(c, 11));
        grid.setColor(0x40FFFFFF);
        bg.setColor(0xFF191724);
        for (int i = 0; i < 256; i++) palette[i] = colour(i / 255f);
    }

    /** Dark → deep purple → violet → pale lilac. */
    private static int colour(float t) {
        float[][] stops = {{0, 0x19, 0x17, 0x24}, {0.35f, 0x2E, 0x1F, 0x6E}, {0.65f, 0x6A, 0x4F, 0xE0},
                {0.85f, 0xA9, 0x9B, 0xFF}, {1, 0xF2, 0xEE, 0xFF}};
        for (int i = 1; i < stops.length; i++) {
            if (t <= stops[i][0]) {
                float[] a = stops[i - 1], b = stops[i];
                float k = (t - a[0]) / (b[0] - a[0]);
                int r = (int) (a[1] + (b[1] - a[1]) * k), g = (int) (a[2] + (b[2] - a[2]) * k), bl = (int) (a[3] + (b[3] - a[3]) * k);
                return 0xFF000000 | (r << 16) | (g << 8) | bl;
            }
        }
        return 0xFFF2EEFF;
    }

    /** Pull any new columns from the analyzer's history. */
    public void update(LiveAnalyzer.Gram g) {
        if (bmp == null) {
            bmp = Bitmap.createBitmap(LiveAnalyzer.GRAM_COLS, LiveAnalyzer.GRAM_ROWS, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(palette[0]);
        }
        boolean changed = false;
        synchronized (g) {
            rate = g.rate > 0 ? g.rate : rate;
            long from = Math.max(drawnCount + 1, g.count - LiveAnalyzer.GRAM_COLS);
            if (drawnCount < 0) from = Math.max(0, g.count - LiveAnalyzer.GRAM_COLS);
            for (long k = from; k < g.count; k++) {
                float[] col = g.cols[(int) (k % LiveAnalyzer.GRAM_COLS)];
                if (col == null) continue;
                int rows = LiveAnalyzer.GRAM_ROWS;
                for (int r = 0; r < rows; r++) {
                    float t = (col[r] - LO) / (HI - LO);
                    int idx = (int) (Math.max(0, Math.min(1, t)) * 255);
                    colPixels[rows - 1 - r] = palette[idx];
                }
                bmp.setPixels(colPixels, 0, 1, (int) (k % LiveAnalyzer.GRAM_COLS), 0, 1, rows);
                changed = true;
            }
            drawnCount = g.count - 1;
        }
        if (changed) invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        c.drawRoundRect(0, 0, w, h, Ui.dp(getContext(), 10), Ui.dp(getContext(), 10), bg);
        float left = Ui.dp(getContext(), 30), right = w - Ui.dp(getContext(), 10);
        float top = Ui.dp(getContext(), 22), bottom = h - Ui.dp(getContext(), 22);
        label.setTextAlign(Paint.Align.LEFT);
        c.drawText("kHz", Ui.dp(getContext(), 8), Ui.dp(getContext(), 14), label);
        if (bmp != null) {
            int cols = LiveAnalyzer.GRAM_COLS;
            int newest = (int) ((drawnCount + 1) % cols);     // oldest column sits right after the newest
            float split = (cols - newest) / (float) cols;
            float xs = left + (right - left) * split;
            c.drawBitmap(bmp, new Rect(newest, 0, cols, bmp.getHeight()), new RectF(left, top, xs, bottom), bmpPaint);
            if (newest > 0)
                c.drawBitmap(bmp, new Rect(0, 0, newest, bmp.getHeight()), new RectF(xs, top, right, bottom), bmpPaint);
        }
        float nyq = rate / 2f;
        float step = nyq > 30000 ? 10 : 5;
        label.setTextAlign(Paint.Align.RIGHT);
        for (float k = 0; k * 1000 <= nyq; k += step) {
            float y = bottom - (bottom - top) * (k * 1000 / nyq);
            c.drawText(String.valueOf((int) k), left - Ui.dp(getContext(), 5), y + label.getTextSize() * 0.35f, label);
        }
        label.setTextAlign(Paint.Align.CENTER);
        String[] t = {"-30 s", "-20 s", "-10 s", "現在"};
        for (int i = 0; i < 4; i++) {
            float x = left + (right - left) * i / 3f;
            if (i == 0) label.setTextAlign(Paint.Align.LEFT);
            else if (i == 3) label.setTextAlign(Paint.Align.RIGHT);
            else label.setTextAlign(Paint.Align.CENTER);
            c.drawText(t[i], x, bottom + label.getTextSize() * 1.4f, label);
        }
    }
}
