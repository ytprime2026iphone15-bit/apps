package com.mohamed.pdf;

import android.graphics.Bitmap;

/**
 * Turns a four corner quad of a photo into a straight, upright page bitmap.
 * The mapping is a real homography (perspective), so a page photographed at an
 * angle comes out rectangular, the way a document scanner does it.
 */
public final class QuadCrop {

    /** Default quad: the source rectangle inset a little so the handles are reachable. */
    public static float[] defaultQuad(int w, int h) {
        float ix = w * 0.05f;
        float iy = h * 0.05f;
        return new float[]{ix, iy, w - ix, iy, w - ix, h - iy, ix, h - iy};
    }

    public static float[] fullQuad(int w, int h) {
        return new float[]{0, 0, w, 0, w, h, 0, h};
    }

    /**
     * @param src     source photo
     * @param q       quad in source pixels: TL, TR, BR, BL
     * @param enhance brighten paper / deepen ink
     * @param maxSide longest side of the result, in pixels
     */
    public static Bitmap crop(Bitmap src, float[] q, boolean enhance, int maxSide) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        float wTop = dist(q[0], q[1], q[2], q[3]);
        float wBottom = dist(q[6], q[7], q[4], q[5]);
        float hLeft = dist(q[0], q[1], q[6], q[7]);
        float hRight = dist(q[2], q[3], q[4], q[5]);
        float outWf = Math.max(wTop, wBottom);
        float outHf = Math.max(hLeft, hRight);
        if (outWf < 8f || outHf < 8f) return null;

        int outW = Math.round(outWf);
        int outH = Math.round(outHf);
        float longest = Math.max(outW, outH);
        if (longest > maxSide) {
            float k = maxSide / longest;
            outW = Math.max(8, Math.round(outW * k));
            outH = Math.max(8, Math.round(outH * k));
        }

        // H maps unit square coordinates straight to source pixels, which is
        // exactly the lookup a crop needs: for each output pixel, find the
        // source pixel it came from.
        double[] h = squareToQuad(q);
        if (h == null) return null;

        int[] sp = new int[sw * sh];
        src.getPixels(sp, 0, sw, 0, 0, sw, sh);
        int[] op = new int[outW * outH];

        for (int y = 0; y < outH; y++) {
            double v = (y + 0.5) / outH;
            int row = y * outW;
            for (int x = 0; x < outW; x++) {
                double u = (x + 0.5) / outW;
                double d = h[6] * u + h[7] * v + h[8];
                if (d == 0) d = 1e-9;
                double sx = (h[0] * u + h[1] * v + h[2]) / d;
                double sy = (h[3] * u + h[4] * v + h[5]) / d;
                op[row + x] = sample(sp, sw, sh, sx, sy);
            }
        }
        if (enhance) enhanceInPlace(op);
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        out.setPixels(op, 0, outW, 0, 0, outW, outH);
        return out;
    }

    private static float dist(float x1, float y1, float x2, float y2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** Maps (0,0)->q0, (1,0)->q1, (1,1)->q2, (0,1)->q3. Row major 3x3. */
    public static double[] squareToQuad(float[] q) {
        double x0 = q[0], y0 = q[1];
        double x1 = q[2], y1 = q[3];
        double x2 = q[4], y2 = q[5];
        double x3 = q[6], y3 = q[7];
        double dx1 = x1 - x2, dx2 = x3 - x2, dx3 = x0 - x1 + x2 - x3;
        double dy1 = y1 - y2, dy2 = y3 - y2, dy3 = y0 - y1 + y2 - y3;
        double a, b, c, d, e, f, g, hh;
        if (Math.abs(dx3) < 1e-9 && Math.abs(dy3) < 1e-9) {
            a = x1 - x0; b = x2 - x1; c = x0;
            d = y1 - y0; e = y2 - y1; f = y0;
            g = 0; hh = 0;
        } else {
            double den = dx1 * dy2 - dx2 * dy1;
            if (Math.abs(den) < 1e-9) return null;
            g = (dx3 * dy2 - dx2 * dy3) / den;
            hh = (dx1 * dy3 - dx3 * dy1) / den;
            a = x1 - x0 + g * x1;
            b = x3 - x0 + hh * x3;
            c = x0;
            d = y1 - y0 + g * y1;
            e = y3 - y0 + hh * y3;
            f = y0;
        }
        return new double[]{a, b, c, d, e, f, g, hh, 1};
    }

    public static double[] invert3(double[] m) {
        if (m == null) return null;
        double a = m[0], b = m[1], c = m[2];
        double d = m[3], e = m[4], f = m[5];
        double g = m[6], h = m[7], i = m[8];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        if (Math.abs(det) < 1e-12) return null;
        double k = 1.0 / det;
        return new double[]{
                (e * i - f * h) * k, (c * h - b * i) * k, (b * f - c * e) * k,
                (f * g - d * i) * k, (a * i - c * g) * k, (c * d - a * f) * k,
                (d * h - e * g) * k, (b * g - a * h) * k, (a * e - b * d) * k
        };
    }

    private static int sample(int[] px, int w, int h, double x, double y) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        float fx = (float) (x - x0);
        float fy = (float) (y - y0);
        int x1 = clampInt(x0 + 1, 0, w - 1);
        int y1 = clampInt(y0 + 1, 0, h - 1);
        int cx0 = clampInt(x0, 0, w - 1);
        int cy0 = clampInt(y0, 0, h - 1);
        int p00 = px[cy0 * w + cx0];
        int p10 = px[cy0 * w + x1];
        int p01 = px[y1 * w + cx0];
        int p11 = px[y1 * w + x1];
        int a = bilerp(p00 >>> 24, p10 >>> 24, p01 >>> 24, p11 >>> 24, fx, fy);
        int r = bilerp((p00 >> 16) & 0xFF, (p10 >> 16) & 0xFF, (p01 >> 16) & 0xFF, (p11 >> 16) & 0xFF, fx, fy);
        int g = bilerp((p00 >> 8) & 0xFF, (p10 >> 8) & 0xFF, (p01 >> 8) & 0xFF, (p11 >> 8) & 0xFF, fx, fy);
        int b = bilerp(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, fx, fy);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int bilerp(int c00, int c10, int c01, int c11, float fx, float fy) {
        float top = c00 + (c10 - c00) * fx;
        float bottom = c01 + (c11 - c01) * fx;
        int v = Math.round(top + (bottom - top) * fy);
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static int stretch(int v, int lo, float scale) {
        int r = Math.round((v - lo) * scale);
        return r < 0 ? 0 : (r > 255 ? 255 : r);
    }

    /**
     * Whitens the paper without touching the ink: the gain is set so the bright
     * end of the histogram (the paper) lands near white, and it is only ever
     * raised, never lowered, so thin text does not get washed out.
     */
    static void enhanceInPlace(int[] px) {
        int[] hist = new int[256];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int lum = (((p >> 16) & 0xFF) * 77 + ((p >> 8) & 0xFF) * 151 + (p & 0xFF) * 28) >> 8;
            hist[lum]++;
        }
        int total = px.length;
        int cut = (int) (total * 0.90f);
        int paper = 255;
        int acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= cut) { paper = i; break; }
        }
        if (paper >= 244) return;
        float gain = Math.min(2.6f, 250f / Math.max(1, paper));
        if (gain < 1.03f) return;
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = p >>> 24;
            int r = stretch((p >> 16) & 0xFF, 0, gain);
            int g = stretch((p >> 8) & 0xFF, 0, gain);
            int b = stretch(p & 0xFF, 0, gain);
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
    }

    private QuadCrop() {
    }
}
