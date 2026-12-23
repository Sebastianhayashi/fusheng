package tw.colin.shengjing.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** Behind the 播放 page: a dim glow in the cover's own colour that fades into the background. */
public final class Backdrop extends View {
    private final Paint p = new Paint(Paint.DITHER_FLAG);
    private int color = tint(Ui.ACCENT);
    private ValueAnimator anim;

    public Backdrop(Context c) {
        super(c);
    }

    public void setCover(Bitmap b, boolean animate) {
        int to = tint(b == null ? Ui.ACCENT : average(b));
        if (anim != null) anim.cancel();
        if (to == color) return;
        if (!animate) {
            color = to;
            shade();
            return;
        }
        anim = ValueAnimator.ofObject(new ArgbEvaluator(), color, to);
        anim.setDuration(420);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                color = (Integer) a.getAnimatedValue();
                shade();
            }
        });
        anim.start();
    }

    /** Any colour, brought down to a dark, slightly muted shade that white text reads on. */
    static int tint(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.min(0.62f, hsv[1]);
        hsv[2] = 0.30f;
        return Ui.mix(Color.HSVToColor(hsv), Ui.BG, 0.12f);
    }

    /** Average colour, colourful pixels counting more than grey ones. */
    static int average(Bitmap b) {
        Bitmap s;
        try {
            s = Bitmap.createScaledBitmap(b, 12, 12, true);
            if (s.getConfig() == Bitmap.Config.HARDWARE) s = s.copy(Bitmap.Config.ARGB_8888, false);
        } catch (RuntimeException e) {
            return Ui.ACCENT;
        }
        double r = 0, g = 0, bl = 0, w = 0;
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 12; x++) {
                int c = s.getPixel(x, y);
                int cr = Color.red(c), cg = Color.green(c), cb = Color.blue(c);
                int max = Math.max(cr, Math.max(cg, cb)), min = Math.min(cr, Math.min(cg, cb));
                double k = 0.08 + (max == 0 ? 0 : (max - min) / (double) max) * max / 255.0;
                r += cr * k;
                g += cg * k;
                bl += cb * k;
                w += k;
            }
        }
        return Color.rgb((int) (r / w), (int) (g / w), (int) (bl / w));
    }

    private void shade() {
        if (getHeight() == 0) return;
        p.setShader(new LinearGradient(0, 0, 0, getHeight() * 0.78f, new int[]{color, Ui.mix(color, Ui.BG, 0.45f), Ui.BG},
                new float[]{0, 0.5f, 1}, Shader.TileMode.CLAMP));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        shade();
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), p);
    }
}
