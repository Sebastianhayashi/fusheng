package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** A rounded cover that cross-fades to the next picture. No picture = {@link Placeholder}. */
public final class CoverView extends FrameLayout {
    private final ImageView back, front;
    private Bitmap shown;
    private boolean any;

    public CoverView(Context c, float radiusPx) {
        super(c);
        back = image(c);
        front = image(c);
        Ui.roundCorners(this, radiusPx);
    }

    private ImageView image(Context c) {
        ImageView v = new ImageView(c);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(v, new LayoutParams(-1, -1));
        return v;
    }

    public void set(Bitmap b, boolean animate) {
        if (any && b == shown) return;
        back.setImageDrawable(front.getDrawable());
        if (b != null) {
            front.setScaleType(ImageView.ScaleType.CENTER_CROP);
            front.setImageBitmap(b);
        } else {
            front.setScaleType(ImageView.ScaleType.FIT_XY);
            front.setImageDrawable(new Placeholder(getContext()));
        }
        back.setScaleType(shown != null ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_XY);
        front.animate().cancel();
        if (animate && any && isShown()) {
            front.setAlpha(0f);
            front.animate().alpha(1f).setDuration(240).withEndAction(new Runnable() {
                @Override
                public void run() {
                    back.setImageDrawable(null);
                }
            });
        } else {
            front.setAlpha(1f);
            back.setImageDrawable(null);
        }
        shown = b;
        any = true;
    }
}
