package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import tw.colin.shengjing.R;

/** Stand-in for a missing cover: a quiet gradient of the main colour with a small icon, right at any size. */
public final class Placeholder extends Drawable {
    private final Paint fill = new Paint();
    private final Drawable icon;

    public Placeholder(Context c) {
        this(c, R.drawable.ic_note);
    }

    public Placeholder(Context c, int iconRes) {
        icon = c.getDrawable(iconRes).mutate();
        icon.setTint(Ui.mix(Ui.ACCENT_TEXT, Ui.CARD, 0.25f));
    }

    @Override
    protected void onBoundsChange(Rect b) {
        fill.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                Ui.mix(Ui.ACCENT, Ui.CARD_HI, 0.72f), Ui.mix(Ui.ACCENT, Ui.CARD, 0.93f), Shader.TileMode.CLAMP));
        int s = Math.min(b.width(), b.height());
        int half = Math.round(s * (s > 400 ? 0.15f : 0.22f));
        icon.setBounds(b.centerX() - half, b.centerY() - half, b.centerX() + half, b.centerY() + half);
    }

    @Override
    public void draw(Canvas c) {
        c.drawRect(getBounds(), fill);
        icon.draw(c);
    }

    @Override
    public void setAlpha(int a) {
        fill.setAlpha(a);
        icon.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter f) {
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
