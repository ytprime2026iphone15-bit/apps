package com.mohamed.pdf;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds one open PDF. PdfRenderer is not thread safe, so every page render is serialised
 * on a lock, but the page the reader is looking at gets its own thread so a slow prefetch
 * of a neighbouring page can never hold up a turn.
 *
 * A page is drawn twice: a small fast copy first (about 1000 px on the long side, which
 * arrives in a few dozen milliseconds even on a heavy scanned page), then the sharp copy.
 * The callback therefore runs up to twice per page.
 */
public class PdfSession implements Closeable {
    private static final int MAX_PIXELS = 2400;
    private static final int PREVIEW_PIXELS = 1000;

    public final File file;
    public final int pageCount;

    private final PdfRenderer renderer;
    private final ParcelFileDescriptor pfd;
    private final float[] pageW;
    private final float[] pageH;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();  // the page on screen
    private final ExecutorService bg = Executors.newSingleThreadExecutor();    // neighbours, scrolling
    private final LruCache<String, Bitmap> cache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private volatile boolean closed;
    private volatile int wantedPage = -1;

    public interface Callback {
        void onBitmap(int page, float scale, Bitmap bitmap);
    }

    public PdfSession(File f) throws IOException {
        file = f;
        pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        renderer = new PdfRenderer(pfd);
        pageCount = renderer.getPageCount();
        if (pageCount <= 0) throw new IOException("empty document");
        pageW = new float[pageCount];
        pageH = new float[pageCount];
        for (int i = 0; i < pageCount; i++) {
            PdfRenderer.Page p = renderer.openPage(i);
            try {
                pageW[i] = Math.max(1, p.getWidth());
                pageH[i] = Math.max(1, p.getHeight());
            } finally {
                p.close();
            }
        }
        int maxKb = (int) Math.min(Integer.MAX_VALUE / 2, Runtime.getRuntime().maxMemory() / 1024L / 4L);
        cache = new LruCache<String, Bitmap>(Math.max(8 * 1024, maxKb)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    public float width(int page) {
        return pageW[clampPage(page)];
    }

    public float height(int page) {
        return pageH[clampPage(page)];
    }

    private int clampPage(int page) {
        if (page < 0) return 0;
        if (page >= pageCount) return pageCount - 1;
        return page;
    }

    /** The scale a page is really drawn at: what was asked for, capped by MAX_PIXELS. */
    private float effScale(int page, float wantedScale) {
        float longestPt = Math.max(pageW[clampPage(page)], pageH[clampPage(page)]);
        float cap = MAX_PIXELS / longestPt;
        return wantedScale > cap ? cap : wantedScale;
    }

    private float previewScale(int page, float full) {
        float longestPt = Math.max(pageW[clampPage(page)], pageH[clampPage(page)]);
        float p = PREVIEW_PIXELS / longestPt;
        return p > full ? full : p;
    }

    private static String key(int page, float scale) {
        return page + ":" + Math.round(scale * 100f);
    }

    public Bitmap cached(int page, float scale) {
        return cache.get(key(page, effScale(page, scale)));
    }

    /** Any already-rendered copy of this page, sharpest first, for an instant placeholder. */
    private Bitmap bestCached(int page, float maxScale) {
        String prefix = page + ":";
        Bitmap best = null;
        float bestScale = -1f;
        try {
            for (Map.Entry<String, Bitmap> e : cache.snapshot().entrySet()) {
                String k = e.getKey();
                if (!k.startsWith(prefix)) continue;
                float s;
                try {
                    s = Integer.parseInt(k.substring(prefix.length())) / 100f;
                } catch (Throwable t) {
                    continue;
                }
                if (s > maxScale + 0.001f) continue;
                Bitmap b = e.getValue();
                if (b == null || b.isRecycled()) continue;
                if (s > bestScale) {
                    bestScale = s;
                    best = b;
                }
            }
        } catch (Throwable ignored) {
        }
        return best;
    }

    private float scaleOfCached(int page, Bitmap b) {
        String prefix = page + ":";
        try {
            for (Map.Entry<String, Bitmap> e : cache.snapshot().entrySet()) {
                if (e.getValue() == b && e.getKey().startsWith(prefix)) {
                    return Integer.parseInt(e.getKey().substring(prefix.length())) / 100f;
                }
            }
        } catch (Throwable ignored) {
        }
        return 0f;
    }

    /**
     * Renders a page for the view the reader is looking at. Fast copy first, sharp copy
     * second; a queued render for a page the reader already left is skipped.
     */
    public void request(final int page, final float wantedScale, final Callback cb) {
        if (closed || page < 0 || page >= pageCount) return;
        wantedPage = page;
        final float full = effScale(page, wantedScale);
        Bitmap hit = cache.get(key(page, full));
        if (hit != null) {
            cb.onBitmap(page, full, hit);
            return;
        }
        Bitmap old = bestCached(page, full);
        if (old != null) cb.onBitmap(page, scaleOfCached(page, old), old);
        exec.execute(new Runnable() {
            @Override
            public void run() {
                if (closed || page != wantedPage) return;
                float quick = previewScale(page, full);
                if (quick < full * 0.92f) {
                    Bitmap small = cache.get(key(page, quick));
                    if (small == null) small = render(page, quick);
                    else small = check(small);
                    if (small != null) {
                        store(page, quick, small);
                        post(page, quick, small, cb);
                    }
                    if (closed || page != wantedPage) return;
                }
                Bitmap sharp = cache.get(key(page, full));
                if (sharp == null) sharp = render(page, full);
                else sharp = check(sharp);
                if (sharp != null) {
                    store(page, full, sharp);
                    post(page, full, sharp, cb);
                } else if (quick < full * 0.92f) {
                    // let the view know this page is as good as it gets
                    post(page, quick, null, cb);
                }
            }
        });
    }

    /** Renders a page for the scrolling view, where several pages are wanted at once. */
    public void requestPage(final int page, final float wantedScale, final Callback cb) {
        if (closed || page < 0 || page >= pageCount) return;
        final float s = effScale(page, wantedScale);
        Bitmap hit = cache.get(key(page, s));
        if (hit != null) {
            cb.onBitmap(page, s, hit);
            return;
        }
        bg.execute(new Runnable() {
            @Override
            public void run() {
                if (closed) return;
                Bitmap b = cache.get(key(page, s));
                if (b == null) b = render(page, s);
                else b = check(b);
                if (b != null) store(page, s, b);
                post(page, s, b, cb);
            }
        });
    }

    /**
     * Warms the cache for a neighbouring page with its fast copy only. Turning to it then
     * shows the page at once while the sharp copy is drawn, and neighbours never cost a
     * full-resolution bitmap each.
     */
    public void prefetch(final int page, final float scale) {
        if (closed || page < 0 || page >= pageCount) return;
        final float s = previewScale(page, effScale(page, scale));
        if (cache.get(key(page, s)) != null) return;
        bg.execute(new Runnable() {
            @Override
            public void run() {
                if (closed) return;
                if (cache.get(key(page, s)) != null) return;
                Bitmap b = render(page, s);
                if (b != null) store(page, s, b);
            }
        });
    }

    private Bitmap check(Bitmap b) {
        return b == null || b.isRecycled() ? null : b;
    }

    private void store(int page, float scale, Bitmap b) {
        synchronized (lock) {
            if (!closed) cache.put(key(page, scale), b);
        }
    }

    private void post(final int page, final float scale, final Bitmap b, final Callback cb) {
        if (cb == null) return;
        main.post(new Runnable() {
            @Override
            public void run() {
                cb.onBitmap(page, scale, b);
            }
        });
    }

    /** Draws one page at one scale. Returns null when the page could not be drawn. */
    private Bitmap render(int page, float scale) {
        if (closed || page < 0 || page >= pageCount) return null;
        int w = Math.max(1, Math.round(pageW[page] * scale));
        int h = Math.max(1, Math.round(pageH[page] * scale));
        Bitmap bmp = null;
        synchronized (lock) {
            if (closed) return null;
            PdfRenderer.Page p = null;
            try {
                p = renderer.openPage(page);
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(0xFFFFFFFF);
                Matrix m = new Matrix();
                m.setScale(scale, scale);
                p.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            } catch (Throwable t) {
                if (bmp != null) {
                    bmp.recycle();
                    bmp = null;
                }
            } finally {
                if (p != null) {
                    try {
                        p.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return bmp;
    }

    @Override
    public void close() {
        closed = true;
        exec.shutdownNow();
        bg.shutdownNow();
        synchronized (lock) {
            try {
                renderer.close();
            } catch (Throwable ignored) {
            }
            try {
                pfd.close();
            } catch (Throwable ignored) {
            }
            cache.evictAll();
        }
    }
}
