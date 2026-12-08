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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Holds one open PDF. All rendering happens on a single background thread because
 * PdfRenderer is not thread safe, and finished pages go into an LRU bitmap cache so
 * turning back to a page never re-renders what was already drawn.
 */
public class PdfSession implements Closeable {
    private static final int MAX_PIXELS = 2400;

    public final File file;
    public final int pageCount;

    private final PdfRenderer renderer;
    private final ParcelFileDescriptor pfd;
    private final float[] pageW;
    private final float[] pageH;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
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

    private static String key(int page, float scale) {
        return page + ":" + Math.round(scale * 100f);
    }

    public Bitmap cached(int page, float scale) {
        return cache.get(key(page, scale));
    }

    /** Renders a page at the requested pixels-per-point. The callback runs on the main thread. */
    public void request(final int page, final float wantedScale, final Callback cb) {
        if (closed) return;
        wantedPage = page;
        final Bitmap hit = cache.get(key(page, wantedScale));
        if (hit != null) {
            cb.onBitmap(page, wantedScale, hit);
            return;
        }
        exec.execute(new Runnable() {
            @Override
            public void run() {
                renderInto(page, wantedScale, cb, true);
            }
        });
    }

    /** Renders a page for the scrolling view, where several pages are wanted at once. */
    public void requestPage(final int page, final float wantedScale, final Callback cb) {
        if (closed || page < 0 || page >= pageCount) return;
        final Bitmap hit = cache.get(key(page, wantedScale));
        if (hit != null) {
            cb.onBitmap(page, wantedScale, hit);
            return;
        }
        exec.execute(new Runnable() {
            @Override
            public void run() {
                renderInto(page, wantedScale, cb, false);
            }
        });
    }

    /** Warms the cache for a neighbouring page so turning to it feels instant. */
    public void prefetch(final int page, final float scale) {
        if (closed || page < 0 || page >= pageCount) return;
        if (cache.get(key(page, scale)) != null) return;
        exec.execute(new Runnable() {
            @Override
            public void run() {
                renderInto(page, scale, null, false);
            }
        });
    }

    private void renderInto(final int page, final float wantedScale, final Callback cb,
                            boolean interactive) {
        if (closed) return;
        if (interactive && page != wantedPage) return; // the reader already moved on
        float scale = wantedScale;
        int w = Math.round(pageW[page] * scale);
        int h = Math.round(pageH[page] * scale);
        int longest = Math.max(w, h);
        if (longest > MAX_PIXELS) {
            float k = MAX_PIXELS / (float) longest;
            scale *= k;
            w = Math.round(pageW[page] * scale);
            h = Math.round(pageH[page] * scale);
        }
        w = Math.max(1, w);
        h = Math.max(1, h);
        Bitmap bmp = null;
        synchronized (lock) {
            if (closed) return;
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
        final Bitmap out = bmp;
        if (out != null) {
            synchronized (lock) {
                if (!closed) cache.put(key(page, wantedScale), out);
            }
        }
        if (cb != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    cb.onBitmap(page, wantedScale, out);
                }
            });
        }
    }

    @Override
    public void close() {
        closed = true;
        exec.shutdownNow();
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
