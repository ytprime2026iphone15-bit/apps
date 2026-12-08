package com.mohamed.pdf;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

/** Decoded pictures for the image-insert tool, kept small and shared by both viewers. */
public final class Images {

    private static final int MAX_SIDE = 1600;

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount());
        }
    };

    private Images() {
    }

    public static Bitmap get(String path) {
        if (path == null || path.isEmpty()) return null;
        Bitmap b = CACHE.get(path);
        if (b != null && !b.isRecycled()) return b;
        try {
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, probe);
            int longest = Math.max(probe.outWidth, probe.outHeight);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 1;
            while (longest / o.inSampleSize > MAX_SIDE) o.inSampleSize *= 2;
            b = BitmapFactory.decodeFile(path, o);
            if (b != null) CACHE.put(path, b);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void forget(String path) {
        if (path != null) CACHE.remove(path);
    }
}
