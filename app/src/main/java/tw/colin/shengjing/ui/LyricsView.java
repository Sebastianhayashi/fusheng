package tw.colin.shengjing.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import java.util.List;

import tw.colin.floatlyrics.core.Lyrics;
import tw.colin.floatlyrics.core.WordLyrics;

/**
 * Scrolling synced lyrics: the current line in purple near the upper middle, with romaji and translation
 * under each line. With word timing (逐字) the current line fills word by word. Tap a line to jump there;
 * drag to look around (it returns to the current line after a few seconds).
 */
public final class LyricsView extends View {
    public interface OnLineTap {
        void onLineTap(long timeMs);
    }

    private static final long MANUAL_MS = 3500;

    private final TextPaint main = new TextPaint(Paint.ANTI_ALIAS_FLAG), sub = new TextPaint(Paint.ANTI_ALIAS_FLAG),
            roma = new TextPaint(Paint.ANTI_ALIAS_FLAG), msg = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fade = new Paint();
    private final GestureDetector gestures;
    private final OverScroller fling;

    private Lyrics lyrics;
    private boolean showTrans = true, showRoma = true, words = true;
    private String message = "";
    private StaticLayout[] lay, layTrans, layRoma;
    private float[] top, height;
    private float total;
    private int layoutWidth = -1;
    private int current = -1;
    private long time;
    private float scrollY;
    private boolean manual;
    private long lastTouch;
    private OnLineTap tapListener;
    private final float gap, subGap;

    public LyricsView(Context c) {
        super(c);
        main.setTextSize(Ui.sp(c, 18));
        main.setColor(Ui.TEXT2);
        sub.setTextSize(Ui.sp(c, 14));
        sub.setColor(Ui.TEXT3);
        roma.setTextSize(Ui.sp(c, 12));
        roma.setColor(Ui.TEXT3);
        msg.setTextSize(Ui.sp(c, 15));
        msg.setColor(Ui.TEXT2);
        msg.setTextAlign(Paint.Align.CENTER);
        gap = Ui.dp(c, 18);
        subGap = Ui.dp(c, 4);
        fling = new OverScroller(c);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                fling.forceFinished(true);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                manual = true;
                lastTouch = SystemClock.uptimeMillis();
                scrollY = clampScroll(scrollY + dy);
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                manual = true;
                lastTouch = SystemClock.uptimeMillis();
                fling.fling(0, (int) scrollY, 0, (int) -vy, 0, 0, (int) minScroll(), (int) maxScroll());
                postInvalidateOnAnimation();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                int i = lineAt(e.getY() + scrollY);
                if (i >= 0 && tapListener != null && lyrics != null) {
                    manual = false;
                    tapListener.onLineTap(lyrics.lines.get(i).time);
                    performClick();
                }
                return true;
            }
        });
    }

    public void setOnLineTap(OnLineTap l) {
        tapListener = l;
    }

    public void setLyrics(Lyrics l, boolean showTrans, boolean showRoma, boolean words) {
        boolean same = l == lyrics && showTrans == this.showTrans && showRoma == this.showRoma;
        lyrics = l;
        this.showTrans = showTrans;
        this.showRoma = showRoma;
        this.words = words;
        if (!same) {
            layoutWidth = -1;
            current = -2;
            if (l == null) scrollY = 0;
        }
        invalidate();
    }

    public void setMessage(String m) {
        message = m == null ? "" : m;
        invalidate();
    }

    /** Lyric-clock time in ms (position + offset). */
    public void setTime(long t) {
        time = t;
        if (lyrics == null) return;
        int i = lyrics.indexAt(t);
        boolean filling = words && i >= 0 && i < lyrics.lines.size() && lyrics.lines.get(i).wt != null;
        if (i != current || filling || !settled()) {
            current = i;
            invalidate();
        }
    }

    private boolean settled() {
        return manual || Math.abs(targetScroll() - scrollY) < 0.5f;
    }

    private void build() {
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        if (w <= 0 || lyrics == null) return;
        if (w == layoutWidth && lay != null && lay.length == lyrics.lines.size()) return;
        layoutWidth = w;
        List<Lyrics.Line> lines = lyrics.lines;
        int n = lines.size();
        lay = new StaticLayout[n];
        layTrans = new StaticLayout[n];
        layRoma = new StaticLayout[n];
        top = new float[n];
        height = new float[n];
        float y = 0;
        for (int i = 0; i < n; i++) {
            Lyrics.Line l = lines.get(i);
            String text = l.text == null ? "" : l.text.trim();
            float h;
            if (text.isEmpty()) {
                lay[i] = make("♪", main, w);
                h = lay[i].getHeight() * 0.9f;
            } else {
                lay[i] = make(text, main, w);
                h = lay[i].getHeight();
            }
            if (showRoma && l.roma != null && !l.roma.trim().isEmpty() && !lyrics.repeatsRomaji(i) && !text.isEmpty()) {
                layRoma[i] = make(l.roma.trim(), roma, w);
                h += subGap + layRoma[i].getHeight();
            }
            if (showTrans && l.trans != null && !l.trans.trim().isEmpty() && !text.isEmpty()) {
                layTrans[i] = make(l.trans.trim(), sub, w);
                h += subGap + layTrans[i].getHeight();
            }
            top[i] = y;
            height[i] = h;
            y += h + gap;
        }
        total = y;
    }

    private static StaticLayout make(String s, TextPaint p, int w) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0, 1.08f)
                .setIncludePad(false)
                .build();
    }

    private float anchor() {
        return getHeight() * 0.38f;
    }

    private float targetScroll() {
        if (lay == null || lay.length == 0) return 0;
        int i = Math.max(0, current);
        if (i >= top.length) i = top.length - 1;
        return top[i] + height[i] / 2 - anchor();
    }

    private float minScroll() {
        return -anchor();
    }

    private float maxScroll() {
        return Math.max(minScroll(), total - anchor());
    }

    private float clampScroll(float s) {
        return Math.max(minScroll(), Math.min(maxScroll(), s));
    }

    private int lineAt(float y) {
        if (lay == null) return -1;
        for (int i = 0; i < top.length; i++)
            if (y >= top[i] - gap / 2 && y < top[i] + height[i] + gap / 2) return i;
        return -1;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutWidth = -1;
        if (lyrics != null) current = lyrics.indexAt(time);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (lyrics == null || lyrics.lines.isEmpty()) return false;
        return gestures.onTouchEvent(e) || super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (lyrics == null || lyrics.lines.isEmpty()) {
            if (!message.isEmpty()) c.drawText(message, w / 2f, h * 0.42f, msg);
            return;
        }
        build();
        if (lay == null) return;
        long now = SystemClock.uptimeMillis();
        boolean animating = false;
        if (fling.computeScrollOffset()) {
            scrollY = clampScroll(fling.getCurrY());
            animating = true;
        } else if (manual && now - lastTouch > MANUAL_MS) {
            manual = false;
        }
        if (!manual) {
            float t = targetScroll();
            float d = t - scrollY;
            if (Math.abs(d) > 0.5f) {
                scrollY += Math.abs(d) > h * 2 ? d : d * 0.16f;
                animating = true;
            } else scrollY = t;
        } else if (!animating) {
            postInvalidateDelayed(MANUAL_MS);
        }

        int px = getPaddingLeft();
        c.save();
        c.translate(px, -scrollY);
        for (int i = 0; i < lay.length; i++) {
            float y = top[i];
            if (y + height[i] < scrollY - 10 || y > scrollY + h + 10) continue;
            boolean cur = i == current;
            Lyrics.Line line = lyrics.lines.get(i);
            c.save();
            c.translate(0, y);
            c.save();
            if (cur) c.scale(1.06f, 1.06f, layoutWidth / 2f, lay[i].getHeight() / 2f);
            float frac = cur && words ? WordLyrics.fraction(line, time) : -1f;
            if (cur && frac >= 0) {
                drawFilled(c, lay[i], frac);
            } else {
                main.setColor(cur ? Ui.ACCENT : (i < current ? 0xFF8C88A0 : Ui.TEXT2));
                main.setFakeBoldText(cur);
                lay[i].draw(c);
                main.setFakeBoldText(false);
            }
            c.restore();
            float yy = lay[i].getHeight();
            if (layRoma[i] != null) {
                c.save();
                c.translate(0, yy + subGap);
                roma.setColor(cur ? Ui.ACCENT_PALE : Ui.TEXT3);
                layRoma[i].draw(c);
                c.restore();
                yy += subGap + layRoma[i].getHeight();
            }
            if (layTrans[i] != null) {
                c.save();
                c.translate(0, yy + subGap);
                sub.setColor(cur ? Ui.mix(Ui.ACCENT, 0xFFFFFFFF, 0.6f) : Ui.TEXT3);
                layTrans[i].draw(c);
                c.restore();
            }
            c.restore();
        }
        c.restore();

        // soft fade at the top and bottom edges
        float f = Ui.dp(getContext(), 28);
        fade.setShader(new LinearGradient(0, 0, 0, f, Ui.PANEL, 0x001C1A26, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, f, fade);
        fade.setShader(new LinearGradient(0, h - f, 0, h, 0x001C1A26, Ui.PANEL, Shader.TileMode.CLAMP));
        c.drawRect(0, h - f, w, h, fade);

        if (animating || (current >= 0 && words && current < lyrics.lines.size() && lyrics.lines.get(current).wt != null))
            postInvalidateOnAnimation();
    }

    /** Draws a layout with the first frac of its characters in purple and the rest in white. */
    private void drawFilled(Canvas c, StaticLayout l, float frac) {
        main.setFakeBoldText(true);
        main.setColor(Ui.TEXT);
        l.draw(c);
        CharSequence text = l.getText();
        float pos = frac * text.length();
        main.setColor(Ui.ACCENT);
        for (int ln = 0; ln < l.getLineCount(); ln++) {
            int s = l.getLineStart(ln), e = l.getLineEnd(ln);
            if (pos <= s) break;
            float lt = l.getLineTop(ln), lb = l.getLineBottom(ln);
            float x;
            if (pos >= e) {
                x = l.getLineRight(ln) + 4;
            } else {
                int k = (int) Math.floor(pos);
                float x0 = l.getPrimaryHorizontal(k);
                float x1 = k + 1 < e ? l.getPrimaryHorizontal(k + 1) : l.getLineRight(ln);
                x = x0 + (x1 - x0) * (pos - k);
            }
            c.save();
            c.clipRect(l.getLineLeft(ln) - 4, lt, x, lb);
            l.draw(c);
            c.restore();
        }
        main.setFakeBoldText(false);
    }
}
