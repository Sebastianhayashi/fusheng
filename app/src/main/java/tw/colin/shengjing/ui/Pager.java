package tw.colin.shengjing.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.OverScroller;

/** Minimal horizontal pager: each child is one full-width page; swipe or {@link #setPage} to move. */
public final class Pager extends ViewGroup {
    public interface OnPageChange {
        void onPageChanged(int page);

        void onScrolled(float pos);
    }

    private final OverScroller scroller;
    private final int touchSlop, minFling;
    private VelocityTracker vt;
    private float downX, downY, lastX;
    private boolean dragging;
    private int page;
    private OnPageChange listener;
    private final java.util.List<View> noSwipe = new java.util.ArrayList<View>();
    private boolean blocked;
    private final android.graphics.Rect tmp = new android.graphics.Rect();

    public Pager(Context c) {
        super(c);
        scroller = new OverScroller(c);
        ViewConfiguration vc = ViewConfiguration.get(c);
        touchSlop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity() * 4;
    }

    public void setOnPageChange(OnPageChange l) {
        listener = l;
    }

    /** Horizontal drags that start on these views belong to them (seek bars, sliders), not to the pager. */
    public void addNoSwipe(View v) {
        noSwipe.add(v);
    }

    private boolean onNoSwipe(MotionEvent e) {
        int[] loc = new int[2];
        for (View v : noSwipe) {
            if (!v.isShown()) continue;
            v.getLocationOnScreen(loc);
            tmp.set(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight());
            if (tmp.contains((int) e.getRawX(), (int) e.getRawY())) return true;
        }
        return false;
    }

    public int page() {
        return page;
    }

    public void setPage(int p, boolean animate) {
        p = Math.max(0, Math.min(getChildCount() - 1, p));
        boolean changed = p != page;
        page = p;
        int target = p * getWidth();
        if (animate && getWidth() > 0) {
            scroller.forceFinished(true);
            scroller.startScroll(getScrollX(), 0, target - getScrollX(), 0, 320);
            postInvalidateOnAnimation();
        } else {
            scroller.forceFinished(true);
            scrollTo(target, 0);
            notifyScroll();
        }
        if (changed && listener != null) listener.onPageChanged(p);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        for (int i = 0; i < getChildCount(); i++)
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t);
        if (changed && scroller.isFinished()) scrollTo(page * w, 0);
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return true;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = e.getY();
                blocked = onNoSwipe(e);
                dragging = !scroller.isFinished() && !blocked;
                if (dragging) scroller.forceFinished(true);
                track(e);
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!dragging && !blocked && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                    dragging = true;
                    lastX = e.getX();
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                track(e);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) recycle();
                break;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        track(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return true;
            case MotionEvent.ACTION_MOVE: {
                float x = e.getX();
                if (!dragging && Math.abs(x - downX) > touchSlop) dragging = true;
                if (dragging) {
                    int nx = (int) (getScrollX() + (lastX - x));
                    int max = (getChildCount() - 1) * getWidth();
                    if (nx < 0) nx = (int) (getScrollX() + (lastX - x) / 3);
                    if (nx > max) nx = (int) (getScrollX() + (lastX - x) / 3);
                    scrollTo(nx, 0);
                    notifyScroll();
                }
                lastX = x;
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float v = 0;
                if (vt != null) {
                    vt.computeCurrentVelocity(1000);
                    v = vt.getXVelocity();
                }
                int w = Math.max(1, getWidth());
                float pos = getScrollX() / (float) w;
                int target;
                if (v < -minFling) target = (int) Math.floor(pos) + 1;
                else if (v > minFling) target = (int) Math.ceil(pos) - 1;
                else target = Math.round(pos);
                dragging = false;
                recycle();
                setPage(target, true);
                return true;
            }
        }
        return true;
    }

    private void track(MotionEvent e) {
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
    }

    private void recycle() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            notifyScroll();
            postInvalidateOnAnimation();
        }
    }

    private void notifyScroll() {
        if (listener != null && getWidth() > 0) listener.onScrolled(getScrollX() / (float) getWidth());
    }

    /** True when the page p is (at least partly) on screen. */
    public boolean isVisible(int p) {
        int w = getWidth();
        if (w == 0) return p == page;
        int x = getScrollX();
        return p * w < x + w && (p + 1) * w > x;
    }

    @Override
    public void addView(View child) {
        super.addView(child, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
}
