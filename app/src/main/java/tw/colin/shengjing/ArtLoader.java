package tw.colin.shengjing;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import tw.colin.shengjing.ui.Placeholder;
import tw.colin.shengjing.ui.Ui;

/** Covers for lists: loaded in the background, the rows on screen first, kept in memory. */
final class ArtLoader {
    static final int SMALL = 0, LARGE = 1;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<Long, Bitmap> cache;
    /** Songs without a picture: don't open the file again on every scroll. Main thread only. */
    private final Set<Long> none = new HashSet<Long>();
    private final Set<Long> loading = Collections.synchronizedSet(new HashSet<Long>());
    private final ThreadPoolExecutor exec;

    ArtLoader(Context c) {
        ctx = c.getApplicationContext();
        int kb = (int) Math.min(48 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 8);
        cache = new LruCache<Long, Bitmap>(Math.max(4096, kb)) {
            @Override
            protected int sizeOf(Long k, Bitmap b) {
                return Math.max(1, b.getByteCount() / 1024);
            }
        };
        // newest request first, so a fast scroll doesn't wait for rows that are already gone
        exec = new ThreadPoolExecutor(2, 2, 5, TimeUnit.SECONDS, new LinkedBlockingDeque<Runnable>() {
            @Override
            public boolean offer(Runnable r) {
                return offerFirst(r);
            }

            private static final long serialVersionUID = 1L;
        });
        exec.allowCoreThreadTimeOut(true);
    }

    static long key(Song s, int size) {
        return s.id * 2 + size;
    }

    void put(Song s, int size, Bitmap b) {
        cache.put(key(s, size), b);
    }

    /** After a rescan: covers may have changed. */
    void forget() {
        cache.evictAll();
        none.clear();
    }

    void shutdown() {
        exec.shutdownNow();
    }

    /** Shows the song's cover in iv, now or when it is loaded; a placeholder until then. */
    void bind(final ImageView iv, final Song s, final int size) {
        final Long key = key(s, size);
        boolean same = key.equals(iv.getTag()) && iv.getDrawable() != null;
        Bitmap b = cache.get(key);
        if (b != null) {
            if (same && iv.getDrawable() instanceof BitmapDrawable && ((BitmapDrawable) iv.getDrawable()).getBitmap() == b) return;
            iv.setTag(key);
            iv.animate().cancel();
            iv.setAlpha(1f);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(b);
            return;
        }
        if (same && (none.contains(s.id) || loading.contains(key))) return;
        iv.setTag(key);
        iv.animate().cancel();
        iv.setAlpha(1f);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setImageDrawable(new Placeholder(ctx));
        if (none.contains(s.id) || exec.isShutdown()) return;
        loading.add(key);
        exec.execute(new Runnable() {
            @Override
            public void run() {
                if (!key.equals(iv.getTag())) {             // scrolled away meanwhile
                    loading.remove(key);
                    return;
                }
                final Bitmap res = load(s, Ui.dp(ctx, size == LARGE ? 180 : 56));
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading.remove(key);
                        if (res == null) {
                            none.add(s.id);
                            return;
                        }
                        cache.put(key, res);
                        if (!key.equals(iv.getTag())) return;
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        iv.setImageBitmap(res);
                        iv.setAlpha(0.2f);
                        iv.animate().alpha(1f).setDuration(160);
                    }
                });
            }
        });
    }

    private Bitmap load(Song s, int px) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return ctx.getContentResolver().loadThumbnail(s.uri, new Size(px, px), null);
            } catch (Exception e) {
                return null;
            }
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, s.uri);
            byte[] pic = r.getEmbeddedPicture();
            if (pic == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
            int sample = 1;
            while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= px) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
        } catch (Exception e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }
}
