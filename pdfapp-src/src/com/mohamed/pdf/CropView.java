package com.mohamed.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** Shows a captured photo and lets four corner handles shape the page to keep. */
public class CropView extends View {

    private Bitmap bitmap;
    private final float[] quad = new float[8];
    private final RectF dst = new RectF();

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint dimPaint = new Paint();
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path quadPath = new Path();
    private final Region quadRegion = new Region();
    private final float[] viewPts = new float[8];

    private int activeHandle = -1;
    private boolean movingWhole = false;
    private float lastX, lastY;
    private float density = 1f;
    private int accent = 0xFF2F6BFF;

    public CropView(Context c) {
        super(c);
        init(c);
    }

    public CropView(Context c, AttributeSet a) {
        super(c, a);
        init(c);
    }

    private void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
        dimPaint.setColor(0xB3000000);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(dp(2f));
        edgePaint.setColor(accent);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setColor(0x55FFFFFF);
        handleFill.setColor(Color.WHITE);
        handleFill.setStyle(Paint.Style.FILL);
        handleStroke.setStyle(Paint.Style.STROKE);
        handleStroke.setStrokeWidth(dp(2.5f));
        handleStroke.setColor(accent);
    }

    private float dp(float v) {
        return v * density;
    }

    public void setBitmap(Bitmap b) {
        bitmap = b;
        if (b != null) {
            System.arraycopy(QuadCrop.defaultQuad(b.getWidth(), b.getHeight()), 0, quad, 0, 8);
        }
        layoutDst();
        invalidate();
    }

    public void reset() {
        if (bitmap != null) {
            System.arraycopy(QuadCrop.defaultQuad(bitmap.getWidth(), bitmap.getHeight()), 0, quad, 0, 8);
            invalidate();
        }
    }

    public void selectAll() {
        if (bitmap != null) {
            System.arraycopy(QuadCrop.fullQuad(bitmap.getWidth(), bitmap.getHeight()), 0, quad, 0, 8);
            invalidate();
        }
    }

    public float[] getQuad() {
        return quad.clone();
    }

    public boolean hasImage() {
        return bitmap != null;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutDst();
    }

    private void layoutDst() {
        dst.setEmpty();
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float pad = dp(8f);
        float availW = getWidth() - pad * 2;
        float availH = getHeight() - pad * 2;
        float s = Math.min(availW / bitmap.getWidth(), availH / bitmap.getHeight());
        float w = bitmap.getWidth() * s;
        float h = bitmap.getHeight() * s;
        float left = (getWidth() - w) / 2f;
        float top = (getHeight() - h) / 2f;
        dst.set(left, top, left + w, top + h);
    }

    private float toViewX(float sx) {
        return dst.left + sx * dst.width() / bitmap.getWidth();
    }

    private float toViewY(float sy) {
        return dst.top + sy * dst.height() / bitmap.getHeight();
    }

    private float toSrcX(float vx) {
        return (vx - dst.left) * bitmap.getWidth() / dst.width();
    }

    private float toSrcY(float vy) {
        return (vy - dst.top) * bitmap.getHeight() / dst.height();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bitmap == null || dst.isEmpty()) return;
        canvas.drawBitmap(bitmap, null, dst, bmpPaint);
        canvas.drawRect(0, 0, getWidth(), getHeight(), dimPaint);
        buildViewPoints();
        quadPath.reset();
        quadPath.moveTo(viewPts[0], viewPts[1]);
        quadPath.lineTo(viewPts[2], viewPts[3]);
        quadPath.lineTo(viewPts[4], viewPts[5]);
        quadPath.lineTo(viewPts[6], viewPts[7]);
        quadPath.close();

        canvas.save();
        canvas.clipPath(quadPath);
        canvas.drawBitmap(bitmap, null, dst, bmpPaint);
        canvas.restore();

        canvas.save();
        canvas.clipPath(quadPath);
        for (int i = 1; i <= 2; i++) {
            float t = i / 3f;
            float tx = lerp(viewPts[0], viewPts[2], t), ty = lerp(viewPts[1], viewPts[3], t);
            float bx = lerp(viewPts[6], viewPts[4], t), by = lerp(viewPts[7], viewPts[5], t);
            canvas.drawLine(tx, ty, bx, by, gridPaint);
            float lx = lerp(viewPts[0], viewPts[6], t), ly = lerp(viewPts[1], viewPts[7], t);
            float rx = lerp(viewPts[2], viewPts[4], t), ry = lerp(viewPts[3], viewPts[5], t);
            canvas.drawLine(lx, ly, rx, ry, gridPaint);
        }
        canvas.restore();

        canvas.drawPath(quadPath, edgePaint);
        for (int i = 0; i < 4; i++) {
            canvas.drawCircle(viewPts[i * 2], viewPts[i * 2 + 1], dp(11f), handleFill);
            canvas.drawCircle(viewPts[i * 2], viewPts[i * 2 + 1], dp(11f), handleStroke);
        }
    }

    private void buildViewPoints() {
        for (int i = 0; i < 4; i++) {
            viewPts[i * 2] = toViewX(quad[i * 2]);
            viewPts[i * 2 + 1] = toViewY(quad[i * 2 + 1]);
        }
    }

    private boolean insideQuad(float vx, float vy) {
        quadRegion.setEmpty();
        quadRegion.setPath(quadPath, new Region(0, 0, Math.max(1, getWidth()), Math.max(1, getHeight())));
        return quadRegion.contains((int) vx, (int) vy);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                buildViewPoints();
                float best = Float.MAX_VALUE;
                int bestIdx = -1;
                for (int i = 0; i < 4; i++) {
                    float dx = e.getX() - viewPts[i * 2];
                    float dy = e.getY() - viewPts[i * 2 + 1];
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d < best) {
                        best = d;
                        bestIdx = i;
                    }
                }
                if (best <= dp(34f)) {
                    activeHandle = bestIdx;
                    movingWhole = false;
                } else if (insideQuad(e.getX(), e.getY())) {
                    activeHandle = -1;
                    movingWhole = true;
                    lastX = e.getX();
                    lastY = e.getY();
                } else {
                    return true;
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (activeHandle >= 0) {
                    float sx = clampF(toSrcX(e.getX()), 0, bitmap.getWidth());
                    float sy = clampF(toSrcY(e.getY()), 0, bitmap.getHeight());
                    quad[activeHandle * 2] = sx;
                    quad[activeHandle * 2 + 1] = sy;
                    invalidate();
                } else if (movingWhole) {
                    float dxs = (e.getX() - lastX) * bitmap.getWidth() / dst.width();
                    float dys = (e.getY() - lastY) * bitmap.getHeight() / dst.height();
                    lastX = e.getX();
                    lastY = e.getY();
                    float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
                    float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                    for (int i = 0; i < 4; i++) {
                        minX = Math.min(minX, quad[i * 2]);
                        maxX = Math.max(maxX, quad[i * 2]);
                        minY = Math.min(minY, quad[i * 2 + 1]);
                        maxY = Math.max(maxY, quad[i * 2 + 1]);
                    }
                    dxs = clampF(dxs, -minX, bitmap.getWidth() - maxX);
                    dys = clampF(dys, -minY, bitmap.getHeight() - maxY);
                    for (int i = 0; i < 4; i++) {
                        quad[i * 2] += dxs;
                        quad[i * 2 + 1] += dys;
                    }
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                activeHandle = -1;
                movingWhole = false;
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }

    private static float clampF(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
