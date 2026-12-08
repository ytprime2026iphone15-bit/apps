package com.mohamed.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows one PDF page and handles both navigation and annotating.
 * One finger draws when a drawing tool is selected, two fingers always zoom/pan.
 */
public class PdfPageView extends View {

    public static final int MODE_VIEW = 0;
    public static final int MODE_PEN = 1;
    public static final int MODE_MARK = 2;
    public static final int MODE_TEXT = 3;
    public static final int MODE_ERASE = 4;
    public static final int MODE_WHITE = 5;
    public static final int MODE_IMAGE = 6;

    public interface Listener {
        void onRequestRender(int page, float scale);

        void onAdd(Annotation a);

        void onErase(Annotation a);

        void onTapForText(float nx, float ny);

        void onTapText(Annotation a);

        void onSwipe(int dir);

        void onZoomChanged(float zoom);
    }

    private PdfSession session;
    private Listener listener;
    private int page = 0;
    private List<Annotation> anns = new ArrayList<>();

    private Bitmap bitmap;
    private int bitmapPage = -1;
    private float bitmapScale = 0f;
    private boolean pageLoading = false;

    private float zoom = 1f;
    private float panX = 0f;
    private float panY = 0f;

    private int mode = MODE_VIEW;
    private int color = 0xFF101828;
    private float penWidth = 0.0035f;
    private float markWidth = 0.022f;
    private float textSize = 0.021f;

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint paperPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;

    private boolean drawing = false;
    private boolean boxing = false;
    private float boxX0, boxY0, boxX1, boxY1;
    private String pendingImage;
    private final List<float[]> current = new ArrayList<>();
    private float downX, downY, lastX, lastY;
    private boolean moved = false;
    private float totalDx = 0f;
    private int pendingPage = -1;
    private float pendingScale = 0f;
    private int retries = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    /** If the page on screen never arrives, ask again instead of leaving a blank sheet. */
    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            if (session == null) return;
            if (bitmap != null && bitmapPage == page) return;
            if (retries >= 2) return;
            retries++;
            pendingPage = -1;
            requestRender();
        }
    };

    private final Runnable renderNow = new Runnable() {
        @Override
        public void run() {
            requestRender();
        }
    };

    public PdfPageView(Context context) {
        this(context, null);
    }

    public PdfPageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(0xFFF3F4F7);
        paperPaint.setColor(0xFFFFFFFF);
        paperPaint.setStyle(Paint.Style.FILL);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if (session == null) return false;
                RectF r = pageRect();
                if (r.width() <= 0 || r.height() <= 0) return false;
                float fx = d.getFocusX();
                float fy = d.getFocusY();
                float nx = (fx - r.left) / r.width();
                float ny = (fy - r.top) / r.height();
                float before = zoom;
                zoom = clamp(zoom * d.getScaleFactor(), 1f, 9f);
                if (Math.abs(before - zoom) < 0.0005f) return true;
                float pw = session.width(page);
                float ph = session.height(page);
                float fit = Math.min(getWidth() / pw, getHeight() / ph);
                float s = fit * zoom;
                float w = pw * s;
                float h = ph * s;
                panX = fx - nx * w - (getWidth() - w) / 2f;
                panY = fy - ny * h - (getHeight() - h) / 2f;
                clampPan();
                invalidate();
                if (listener != null) listener.onZoomChanged(zoom);
                scheduleRender(220);
                return true;
            }
        });
        scaleDetector.setQuickScaleEnabled(true);

        tapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (mode != MODE_VIEW || session == null) return false;
                if (zoom > 1.05f) {
                    zoom = 1f;
                    panX = 0;
                    panY = 0;
                } else {
                    zoomPageAt(e.getX(), e.getY(), 2.6f);
                }
                invalidate();
                if (listener != null) listener.onZoomChanged(zoom);
                scheduleRender(120);
                return true;
            }
        });
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setSession(PdfSession s) {
        session = s;
        page = 0;
        zoom = 1f;
        panX = 0;
        panY = 0;
        bitmap = null;
        bitmapPage = -1;
        bitmapScale = 0f;
        pendingPage = -1;
        retries = 0;
        ui.removeCallbacks(watchdog);
        invalidate();
        scheduleRender(0);
    }

    public PdfSession getSession() {
        return session;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int p) {
        if (session == null) return;
        int np = Math.max(0, Math.min(session.pageCount - 1, p));
        if (np == page && bitmap != null && bitmapPage == np) return;
        if (np != page) {
            // never keep drawing the page we just left: an empty sheet that fills in reads
            // as a turn, the old sheet stretched to the new page size does not
            bitmap = null;
            bitmapPage = -1;
            bitmapScale = 0f;
            zoom = 1f;
            panX = 0;
            panY = 0;
        }
        page = np;
        pendingPage = -1;
        retries = 0;
        pageLoading = true;
        invalidate();
        scheduleRender(0);
    }

    /** Small slide so a page turn reads as motion instead of a jump. */
    public void animatePage(int dir) {
        if (getWidth() == 0) return;
        setTranslationX(dir * getWidth() * 0.14f);
        animate().translationX(0f).setDuration(190)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    public void setAnnotations(List<Annotation> list) {
        anns = list == null ? new ArrayList<Annotation>() : list;
        invalidate();
    }

    public void setMode(int m) {
        mode = m;
        invalidate();
    }

    public int getMode() {
        return mode;
    }

    /** The picture the next drag on the page will drop. */
    public void setPendingImage(String path) {
        pendingImage = path;
    }

    public void setColor(int c) {
        color = c;
    }

    public int getColor() {
        return color;
    }

    public void setPenWidth(float w) {
        penWidth = w;
    }

    public float getPenWidth() {
        return penWidth;
    }

    public float getZoom() {
        return zoom;
    }

    public void setBitmap(int p, float scale, Bitmap b) {
        if (p != page) return;
        if (b == null) {
            // this page could not be drawn: show an empty sheet, never the previous page
            if (bitmapPage != p) {
                bitmap = null;
                bitmapScale = 0f;
            }
            pageLoading = false;
            invalidate();
            return;
        }
        if (bitmapPage != p || bitmap == null || scale > bitmapScale + 0.001f) {
            bitmap = b;
            bitmapPage = p;
            bitmapScale = scale;
            invalidate();
        }
        pageLoading = false;
        retries = 0;
        if (scale >= pendingScale * 0.92f) {
            pendingPage = -1;
            ui.removeCallbacks(watchdog);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public RectF pageRect() {
        if (session == null || getWidth() == 0 || getHeight() == 0) return new RectF();
        float pw = session.width(page);
        float ph = session.height(page);
        float fit = Math.min(getWidth() / pw, getHeight() / ph);
        float s = fit * zoom;
        float w = pw * s;
        float h = ph * s;
        float left = (getWidth() - w) / 2f + panX;
        float top = (getHeight() - h) / 2f + panY;
        return new RectF(left, top, left + w, top + h);
    }

    private void clampPan() {
        if (session == null) return;
        float pw = session.width(page);
        float ph = session.height(page);
        float fit = Math.min(getWidth() / pw, getHeight() / ph);
        float s = fit * zoom;
        float maxX = Math.max(0f, (pw * s - getWidth()) / 2f);
        float maxY = Math.max(0f, (ph * s - getHeight()) / 2f);
        panX = clamp(panX, -maxX, maxX);
        panY = clamp(panY, -maxY, maxY);
    }

    private void zoomPageAt(float fx, float fy, float target) {
        RectF r = pageRect();
        if (r.width() <= 0 || r.height() <= 0) return;
        float nx = (fx - r.left) / r.width();
        float ny = (fy - r.top) / r.height();
        zoom = target;
        float pw = session.width(page);
        float ph = session.height(page);
        float fit = Math.min(getWidth() / pw, getHeight() / ph);
        float s = fit * zoom;
        float w = pw * s;
        float h = ph * s;
        panX = fx - nx * w - (getWidth() - w) / 2f;
        panY = fy - ny * h - (getHeight() - h) / 2f;
        clampPan();
    }

    private void scheduleRender(long delay) {
        removeCallbacks(renderNow);
        postDelayed(renderNow, delay);
    }

    private void requestRender() {
        if (listener == null || session == null || getWidth() == 0 || getHeight() == 0) return;
        float pw = session.width(page);
        float ph = session.height(page);
        float fit = Math.min(getWidth() / pw, getHeight() / ph);
        float density = getResources().getDisplayMetrics().density;
        float target = Math.min(fit * zoom * 1.4f, Math.max(density * 2.5f, fit * 1.6f));
        float longestPt = Math.max(pw, ph);
        target = Math.min(target, 2400f / longestPt);
        if (bitmap != null && bitmapPage == page && bitmapScale >= target * 0.92f) return;
        // already asked for this page at this size: wait for it instead of piling up
        // renders, but never drop the request without a way to ask again
        if (pendingPage == page && Math.abs(pendingScale - target) < target * 0.05f) return;
        pendingPage = page;
        pendingScale = target;
        listener.onRequestRender(page, target);
        ui.removeCallbacks(watchdog);
        ui.postDelayed(watchdog, 1400);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clampPan();
        scheduleRender(0);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (session == null) return;
        RectF r = pageRect();
        if (r.width() <= 0 || r.height() <= 0) return;

        // soft shadow under the page
        paperPaint.setColor(0x18000000);
        canvas.drawRect(r.left + 2f, r.top + 3f, r.right + 2f, r.bottom + 3f, paperPaint);

        if (bitmap != null && !bitmap.isRecycled()) {
            canvas.drawBitmap(bitmap, null, r, bitmapPaint);
        } else {
            paperPaint.setColor(0xFFFFFFFF);
            canvas.drawRect(r, paperPaint);
            if (pageLoading) {
                inkPaint.setStyle(Paint.Style.STROKE);
                inkPaint.setStrokeWidth(dp(2f));
                inkPaint.setColor(0x332F6BFF);
                canvas.drawRect(r, inkPaint);
                inkPaint.setStyle(Paint.Style.FILL);
            }
        }

        drawAnnotations(canvas, r);

        if (boxing) {
            paperPaint.setColor(0x33FFFFFF);
            canvas.drawRect(r.left + Math.min(boxX0, boxX1) * r.width(),
                    r.top + Math.min(boxY0, boxY1) * r.height(),
                    r.left + Math.max(boxX0, boxX1) * r.width(),
                    r.top + Math.max(boxY0, boxY1) * r.height(), paperPaint);
            inkPaint.setStyle(Paint.Style.STROKE);
            inkPaint.setStrokeWidth(dp(1.5f));
            inkPaint.setColor(0xFF2F6BFF);
            canvas.drawRect(r.left + Math.min(boxX0, boxX1) * r.width(),
                    r.top + Math.min(boxY0, boxY1) * r.height(),
                    r.left + Math.max(boxX0, boxX1) * r.width(),
                    r.top + Math.max(boxY0, boxY1) * r.height(), inkPaint);
            inkPaint.setStyle(Paint.Style.FILL);
        }

        if (drawing && current.size() > 1) {
            drawStroke(canvas, r, current, mode == MODE_MARK ? markWidth : penWidth, color, mode == MODE_MARK);
        }
    }

    private void drawAnnotations(Canvas canvas, RectF r) {
        float w = r.width();
        float h = r.height();
        for (int i = 0; i < anns.size(); i++) {
            Annotation a = anns.get(i);
            if (a == null || a.isEmpty()) continue;
            if (a.isBox()) {
                RectF box = new RectF(r.left + Math.min(a.pts[0], a.pts[2]) * w,
                        r.top + Math.min(a.pts[1], a.pts[3]) * h,
                        r.left + Math.max(a.pts[0], a.pts[2]) * w,
                        r.top + Math.max(a.pts[1], a.pts[3]) * h);
                if (a.type == Annotation.WHITE) {
                    paperPaint.setColor(0xFFFFFFFF);
                    canvas.drawRect(box, paperPaint);
                } else {
                    Bitmap pic = Images.get(a.text);
                    if (pic != null && !pic.isRecycled()) {
                        canvas.drawBitmap(pic, null, fit(pic, box), bitmapPaint);
                    }
                }
                continue;
            }
            if (a.type == Annotation.TEXT) {
                textPaint.setColor(a.color);
                textPaint.setTextSize(a.textSize * h);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                canvas.drawText(a.text, r.left + a.x * w, r.top + a.y * h - fm.ascent, textPaint);
            } else {
                List<float[]> pts = new ArrayList<>();
                for (int j = 0; j + 1 < a.pts.length; j += 2) {
                    pts.add(new float[]{a.pts[j], a.pts[j + 1]});
                }
                drawStroke(canvas, r, pts, a.width, a.color, a.type == Annotation.MARK);
            }
        }
    }

    /** Fits a picture inside a box without stretching it. */
    static RectF fit(Bitmap pic, RectF box) {
        float bw = box.width();
        float bh = box.height();
        float scale = Math.min(bw / pic.getWidth(), bh / pic.getHeight());
        float w = pic.getWidth() * scale;
        float h = pic.getHeight() * scale;
        float left = box.left + (bw - w) / 2f;
        float top = box.top + (bh - h) / 2f;
        return new RectF(left, top, left + w, top + h);
    }

    private void drawStroke(Canvas canvas, RectF r, List<float[]> pts, float widthFrac, int color, boolean mark) {
        if (pts.size() < 2) return;
        float w = r.width();
        float h = r.height();
        Path path = new Path();
        boolean started = false;
        for (int i = 0; i < pts.size(); i++) {
            float[] p = pts.get(i);
            float px = r.left + p[0] * w;
            float py = r.top + p[1] * h;
            if (!started) {
                path.moveTo(px, py);
                started = true;
            } else {
                path.lineTo(px, py);
            }
        }
        inkPaint.setStyle(Paint.Style.STROKE);
        inkPaint.setStrokeCap(Paint.Cap.ROUND);
        inkPaint.setStrokeJoin(Paint.Join.ROUND);
        inkPaint.setStrokeWidth(Math.max(dp(1.2f), widthFrac * w));
        inkPaint.setColor(color);
        inkPaint.setAlpha(mark ? 90 : 255);
        canvas.drawPath(path, inkPaint);
        inkPaint.setAlpha(255);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private boolean isBoxMode() {
        return mode == MODE_WHITE || mode == MODE_IMAGE;
    }

    private float[] norm(float x, float y) {
        RectF r = pageRect();
        if (r.width() <= 0 || r.height() <= 0) return new float[]{0f, 0f};
        return new float[]{(x - r.left) / r.width(), (y - r.top) / r.height()};
    }

    private void finishBox() {
        if (listener == null) return;
        float w = Math.abs(boxX1 - boxX0);
        float h = Math.abs(boxY1 - boxY0);
        if (mode == MODE_WHITE) {
            if (w * pageRect().width() < dp(8f) || h * pageRect().height() < dp(8f)) return;
            listener.onAdd(Annotation.box(Annotation.WHITE, boxX0, boxY0, boxX1, boxY1, null));
        } else {
            if (pendingImage == null) return;
            if (w * pageRect().width() < dp(24f) || h * pageRect().height() < dp(24f)) return;
            listener.onAdd(Annotation.box(Annotation.IMAGE, boxX0, boxY0, boxX1, boxY1, pendingImage));
            pendingImage = null;
        }
        invalidate();
    }

    private boolean isDrawMode() {
        return mode == MODE_PEN || mode == MODE_MARK;
    }

    private void addPoint(float x, float y) {
        RectF r = pageRect();
        if (r.width() <= 0 || r.height() <= 0) return;
        float nx = (x - r.left) / r.width();
        float ny = (y - r.top) / r.height();
        if (!current.isEmpty()) {
            float[] last = current.get(current.size() - 1);
            float dx = (nx - last[0]) * r.width();
            float dy = (ny - last[1]) * r.height();
            if (dx * dx + dy * dy < 4f) return;
        }
        current.add(new float[]{nx, ny});
    }

    private void finishStroke() {
        if (current.size() >= 2) {
            Annotation a = Annotation.stroke(mode == MODE_MARK ? Annotation.MARK : Annotation.INK,
                    color, mode == MODE_MARK ? markWidth : penWidth, new ArrayList<>(current));
            current.clear();
            if (listener != null) listener.onAdd(a);
        } else {
            current.clear();
        }
        drawing = false;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (session == null) return false;
        scaleDetector.onTouchEvent(ev);
        tapDetector.onTouchEvent(ev);
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (isBoxMode() && pageRect().contains(ev.getX(), ev.getY())) {
                    float[] n = norm(ev.getX(), ev.getY());
                    boxX0 = boxX1 = n[0];
                    boxY0 = boxY1 = n[1];
                    boxing = true;
                    drawing = false;
                    invalidate();
                    return true;
                }
                downX = lastX = ev.getX();
                downY = lastY = ev.getY();
                moved = false;
                totalDx = 0f;
                drawing = isDrawMode() && !scaleDetector.isInProgress();
                if (drawing) {
                    current.clear();
                    addPoint(ev.getX(), ev.getY());
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (drawing) {
                    drawing = false;
                    current.clear();
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (boxing) {
                    float[] n = norm(ev.getX(), ev.getY());
                    boxX1 = n[0];
                    boxY1 = n[1];
                    invalidate();
                    return true;
                }
                if (drawing && ev.getPointerCount() == 1 && !scaleDetector.isInProgress()) {
                    addPoint(ev.getX(), ev.getY());
                    invalidate();
                } else if (!scaleDetector.isInProgress()) {
                    float dx = ev.getX() - lastX;
                    float dy = ev.getY() - lastY;
                    if (Math.abs(dx) > 2f || Math.abs(dy) > 2f) moved = true;
                    totalDx += dx;
                    if (zoom > 1.01f) {
                        panX += dx;
                        panY += dy;
                        clampPan();
                        invalidate();
                    }
                    lastX = ev.getX();
                    lastY = ev.getY();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (boxing) {
                    boxing = false;
                    finishBox();
                    return true;
                }
                if (drawing) {
                    finishStroke();
                } else if (!moved) {
                    handleTap(downX, downY);
                } else if (mode == MODE_VIEW && zoom <= 1.02f && Math.abs(totalDx) > dp(54f)
                        && Math.abs(totalDx) > Math.abs(downY - ev.getY()) * 1.2f) {
                    if (listener != null) listener.onSwipe(totalDx < 0 ? 1 : -1);
                }
                drawing = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                drawing = false;
                boxing = false;
                current.clear();
                invalidate();
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void handleTap(float x, float y) {
        RectF r = pageRect();
        if (!r.contains(x, y) || listener == null) return;
        float nx = (x - r.left) / r.width();
        float ny = (y - r.top) / r.height();
        if (mode == MODE_TEXT) {
            Annotation hit = findText(nx, ny, r);
            if (hit != null) listener.onTapText(hit);
            else listener.onTapForText(nx, ny);
        } else if (mode == MODE_ERASE) {
            Annotation hit = findAny(x, y, r);
            if (hit != null) listener.onErase(hit);
        }
    }

    private Annotation findText(float nx, float ny, RectF r) {
        float w = r.width();
        float h = r.height();
        for (int i = anns.size() - 1; i >= 0; i--) {
            Annotation a = anns.get(i);
            if (a.type != Annotation.TEXT) continue;
            textPaint.setTextSize(a.textSize * h);
            float tw = textPaint.measureText(a.text == null ? "" : a.text);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float th = fm.descent - fm.ascent;
            float left = a.x * w;
            float top = a.y * h;
            if (nx * w >= left - dp(8f) && nx * w <= left + tw + dp(8f)
                    && ny * h >= top - dp(6f) && ny * h <= top + th + dp(6f)) {
                return a;
            }
        }
        return null;
    }

    private Annotation findAny(float x, float y, RectF r) {
        float w = r.width();
        float h = r.height();
        for (int i = anns.size() - 1; i >= 0; i--) {
            Annotation a = anns.get(i);
            if (a.isBox()) {
                float tol = dp(8f);
                float left = r.left + Math.min(a.pts[0], a.pts[2]) * w;
                float right = r.left + Math.max(a.pts[0], a.pts[2]) * w;
                float top = r.top + Math.min(a.pts[1], a.pts[3]) * h;
                float bottom = r.top + Math.max(a.pts[1], a.pts[3]) * h;
                if (x >= left - tol && x <= right + tol && y >= top - tol && y <= bottom + tol) return a;
                continue;
            }
            if (a.type == Annotation.TEXT) {
                textPaint.setTextSize(a.textSize * h);
                float tw = textPaint.measureText(a.text == null ? "" : a.text);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float th = fm.descent - fm.ascent;
                if (x >= r.left + a.x * w - dp(8f) && x <= r.left + a.x * w + tw + dp(8f)
                        && y >= r.top + a.y * h - dp(6f) && y <= r.top + a.y * h + th + dp(6f)) {
                    return a;
                }
            } else {
                float tol = Math.max(dp(14f), a.width * w);
                for (int j = 0; j + 3 < a.pts.length; j += 2) {
                    float x1 = r.left + a.pts[j] * w;
                    float y1 = r.top + a.pts[j + 1] * h;
                    float x2 = r.left + a.pts[j + 2] * w;
                    float y2 = r.top + a.pts[j + 3] * h;
                    if (distToSegment(x, y, x1, y1, x2, y2) < tol) return a;
                }
            }
        }
        return null;
    }

    private static float distToSegment(float px, float py, float x1, float y1, float x2, float y2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len2 = dx * dx + dy * dy;
        float t = 0f;
        if (len2 > 0.0001f) {
            t = ((px - x1) * dx + (py - y1) * dy) / len2;
            t = t < 0f ? 0f : (t > 1f ? 1f : t);
        }
        float cx = x1 + t * dx;
        float cy = y1 + t * dy;
        float ex = px - cx;
        float ey = py - cy;
        return (float) Math.sqrt(ex * ex + ey * ey);
    }

    public float getTextSize() {
        return textSize;
    }
}
