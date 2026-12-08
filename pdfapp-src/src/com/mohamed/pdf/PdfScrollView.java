package com.mohamed.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Continuous vertical reading: every page stacked under the last, drawn only while it is on
 * screen and fetched ahead of the finger, so scrolling never waits on a render.
 */
public class PdfScrollView extends View {

    public interface Listener {
        void onRequestPage(int page, float scale);

        void onAdd(Annotation a, int page);

        void onErase(Annotation a, int page);

        void onTapForText(float nx, float ny, int page);

        void onTapText(Annotation a, int page);

        void onVisiblePage(int page);
    }

    private PdfSession session;
    private Listener listener;
    private Map<Integer, List<Annotation>> anns = new HashMap<>();

    private int mode = PdfPageView.MODE_VIEW;
    private int color = 0xFF101828;
    private float penWidth = 0.0035f;
    private float markWidth = 0.022f;
    private float textSize = 0.021f;

    private float scale = 1f;
    private float[] pageTop = new float[0];
    private float[] pageH = new float[0];
    private float contentH = 0f;
    private float scrollY = 0f;
    private float gap;
    private float margin;

    private android.util.LruCache<Integer, Bitmap> bitmaps;
    private final Set<Integer> requested = new HashSet<>();
    private int pendingScroll = -1;

    private final OverScroller scroller;
    private VelocityTracker tracker;
    private final Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean drawing = false;
    private int drawPage = -1;
    private boolean boxing = false;
    private float boxX0, boxY0, boxX1, boxY1;
    private String pendingImage;
    private final List<float[]> current = new ArrayList<>();
    private float downX, downY, lastY;
    private boolean moved = false;

    public PdfScrollView(Context c) {
        this(c, null);
    }

    public PdfScrollView(Context c, AttributeSet a) {
        super(c, a);
        setBackgroundColor(0xFFF3F4F7);
        scroller = new OverScroller(c);
        int maxKb = (int) Math.min(Integer.MAX_VALUE / 2, Runtime.getRuntime().maxMemory() / 1024L / 6L);
        bitmaps = new android.util.LruCache<Integer, Bitmap>(Math.max(4 * 1024, maxKb)) {
            @Override
            protected int sizeOf(Integer key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        gap = dp(10);
        margin = dp(6);
        paper.setColor(0xFFFFFFFF);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setAnnotations(Map<Integer, List<Annotation>> a) {
        anns = a;
        invalidate();
    }

    public void setMode(int m) {
        mode = m;
    }

    public void setColor(int c) {
        color = c;
    }

    /** The picture the next drag on a page will drop. */
    public void setPendingImage(String path) {
        pendingImage = path;
    }

    public void setPenWidth(float w) {
        penWidth = w;
    }

    public float getTextSize() {
        return textSize;
    }

    public void setSession(PdfSession s) {
        session = s;
        bitmaps.evictAll();
        requested.clear();
        scrollY = 0f;
        layoutPages();
        invalidate();
    }

    public void clearBitmaps() {
        bitmaps.evictAll();
        requested.clear();
    }

    private void layoutPages() {
        if (session == null || getWidth() == 0) return;
        int n = session.pageCount;
        pageTop = new float[n];
        pageH = new float[n];
        float w = getWidth() - margin * 2f;
        float y = margin;
        for (int i = 0; i < n; i++) {
            float pw = session.width(i);
            float ph = session.height(i);
            float h = w * (ph / pw);
            pageTop[i] = y;
            pageH[i] = h;
            y += h + gap;
        }
        contentH = y;
        if (n > 0) scale = w / session.width(0);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutPages();
        clampScroll();
        if (pendingScroll >= 0 && pageTop.length > 0) {
            int p = Math.max(0, Math.min(pageTop.length - 1, pendingScroll));
            pendingScroll = -1;
            scrollY = pageTop[p] - margin;
            clampScroll();
        }
        requestVisible();
    }

    public int getVisiblePage() {
        if (session == null || pageTop.length == 0) return 0;
        float probe = scrollY + getHeight() * 0.35f;
        for (int i = pageTop.length - 1; i >= 0; i--) {
            if (probe >= pageTop[i]) return i;
        }
        return 0;
    }

    public void scrollToPage(int page) {
        if (session == null) return;
        if (pageTop.length == 0 || getWidth() == 0) {
            // not measured yet: remember the page and land on it once we are
            pendingScroll = page;
            return;
        }
        int p = Math.max(0, Math.min(pageTop.length - 1, page));
        pendingScroll = -1;
        scrollY = pageTop[p] - margin;
        clampScroll();
        requestVisible();
        invalidate();
    }

    public void scrollByPage(int dir) {
        scrollToPage(getVisiblePage() + dir);
    }

    private void clampScroll() {
        float max = Math.max(0, contentH - getHeight());
        if (scrollY < 0) scrollY = 0;
        if (scrollY > max) scrollY = max;
    }

    public void onPageBitmap(int page, float s, Bitmap b) {
        requested.remove(page);
        if (b != null) bitmaps.put(page, b);
        invalidate();
    }

    private void requestVisible() {
        if (session == null || listener == null || getHeight() == 0) return;
        float top = scrollY - getHeight();
        float bottom = scrollY + getHeight() * 2f;
        for (int i = 0; i < pageTop.length; i++) {
            float pTop = pageTop[i];
            float pBottom = pTop + pageH[i];
            if (pBottom < top || pTop > bottom) continue;
            if (bitmaps.get(i) != null) continue;
            if (requested.contains(i)) continue;
            requested.add(i);
            float s = (getWidth() - margin * 2f) / session.width(i);
            listener.onRequestPage(i, s);
        }
        if (listener != null) listener.onVisiblePage(getVisiblePage());
    }

    private RectF rectOf(int page) {
        float w = getWidth() - margin * 2f;
        return new RectF(margin, pageTop[page] - scrollY, margin + w, pageTop[page] - scrollY + pageH[page]);
    }

    private int pageAt(float y) {
        float contentY = y + scrollY;
        for (int i = 0; i < pageTop.length; i++) {
            if (contentY >= pageTop[i] && contentY <= pageTop[i] + pageH[i]) return i;
        }
        return -1;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (session == null || pageTop.length == 0) return;
        for (int i = 0; i < pageTop.length; i++) {
            float pTop = pageTop[i] - scrollY;
            float pBottom = pTop + pageH[i];
            if (pBottom < 0 || pTop > getHeight()) continue;
            RectF r = rectOf(i);
            paper.setColor(0x18000000);
            canvas.drawRect(r.left + 2f, r.top + 3f, r.right + 2f, r.bottom + 3f, paper);
            paper.setColor(0xFFFFFFFF);
            canvas.drawRect(r, paper);
            Bitmap b = bitmaps.get(i);
            if (b != null && !b.isRecycled()) {
                canvas.drawBitmap(b, null, r, bmpPaint);
            }
            drawAnnotations(canvas, r, i);
            if (boxing && drawPage == i) {
                paper.setColor(0x33FFFFFF);
                canvas.drawRect(r.left + Math.min(boxX0, boxX1) * r.width(),
                        r.top + Math.min(boxY0, boxY1) * r.height(),
                        r.left + Math.max(boxX0, boxX1) * r.width(),
                        r.top + Math.max(boxY0, boxY1) * r.height(), paper);
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeWidth(dp(1.5f));
                ink.setColor(0xFF2F6BFF);
                canvas.drawRect(r.left + Math.min(boxX0, boxX1) * r.width(),
                        r.top + Math.min(boxY0, boxY1) * r.height(),
                        r.left + Math.max(boxX0, boxX1) * r.width(),
                        r.top + Math.max(boxY0, boxY1) * r.height(), ink);
                ink.setStyle(Paint.Style.FILL);
            }
            if (drawing && drawPage == i && current.size() > 1) {
                drawStroke(canvas, r, current, mode == PdfPageView.MODE_MARK ? markWidth : penWidth,
                        color, mode == PdfPageView.MODE_MARK);
            }
        }
    }

    private void drawAnnotations(Canvas canvas, RectF r, int page) {
        List<Annotation> list = anns.get(page);
        if (list == null) return;
        float w = r.width();
        float h = r.height();
        for (int i = 0; i < list.size(); i++) {
            Annotation a = list.get(i);
            if (a == null || a.isEmpty()) continue;
            if (a.isBox()) {
                RectF box = new RectF(r.left + Math.min(a.pts[0], a.pts[2]) * w,
                        r.top + Math.min(a.pts[1], a.pts[3]) * h,
                        r.left + Math.max(a.pts[0], a.pts[2]) * w,
                        r.top + Math.max(a.pts[1], a.pts[3]) * h);
                if (a.type == Annotation.WHITE) {
                    paper.setColor(0xFFFFFFFF);
                    canvas.drawRect(box, paper);
                } else {
                    Bitmap pic = Images.get(a.text);
                    if (pic != null && !pic.isRecycled()) {
                        canvas.drawBitmap(pic, null, PdfPageView.fit(pic, box), bmpPaint);
                    }
                }
                continue;
            }
            if (a.type == Annotation.TEXT) {
                txt.setColor(a.color);
                txt.setTextSize(a.textSize * h);
                Paint.FontMetrics fm = txt.getFontMetrics();
                canvas.drawText(a.text, r.left + a.x * w, r.top + a.y * h - fm.ascent, txt);
            } else {
                List<float[]> pts = new ArrayList<>();
                for (int j = 0; j + 1 < a.pts.length; j += 2) {
                    pts.add(new float[]{a.pts[j], a.pts[j + 1]});
                }
                drawStroke(canvas, r, pts, a.width, a.color, a.type == Annotation.MARK);
            }
        }
    }

    private void drawStroke(Canvas canvas, RectF r, List<float[]> pts, float widthFrac, int color,
                            boolean mark) {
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
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStrokeWidth(Math.max(dp(1.2f), widthFrac * w));
        ink.setColor(color);
        ink.setAlpha(mark ? 90 : 255);
        canvas.drawPath(path, ink);
        ink.setAlpha(255);
    }

    private boolean isBoxMode() {
        return mode == PdfPageView.MODE_WHITE || mode == PdfPageView.MODE_IMAGE;
    }

    private float[] norm(float x, float y, int page) {
        RectF r = rectOf(page);
        if (r.width() <= 0 || r.height() <= 0) return new float[]{0f, 0f};
        return new float[]{(x - r.left) / r.width(), (y - r.top) / r.height()};
    }

    private void finishBox() {
        if (listener == null || drawPage < 0) return;
        RectF r = rectOf(drawPage);
        float w = Math.abs(boxX1 - boxX0) * r.width();
        float h = Math.abs(boxY1 - boxY0) * r.height();
        if (mode == PdfPageView.MODE_WHITE) {
            if (w < dp(8f) || h < dp(8f)) return;
            listener.onAdd(Annotation.box(Annotation.WHITE, boxX0, boxY0, boxX1, boxY1, null), drawPage);
        } else {
            if (pendingImage == null) return;
            if (w < dp(24f) || h < dp(24f)) return;
            listener.onAdd(Annotation.box(Annotation.IMAGE, boxX0, boxY0, boxX1, boxY1, pendingImage), drawPage);
            pendingImage = null;
        }
        invalidate();
    }

    private boolean isDrawMode() {
        return mode == PdfPageView.MODE_PEN || mode == PdfPageView.MODE_MARK;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (session == null) return false;
        if (tracker == null) tracker = VelocityTracker.obtain();
        tracker.addMovement(ev);
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                downX = ev.getX();
                downY = lastY = ev.getY();
                moved = false;
                drawing = isDrawMode();
                drawPage = pageAt(ev.getY());
                if (isBoxMode() && drawPage >= 0) {
                    float[] n = norm(ev.getX(), ev.getY(), drawPage);
                    boxX0 = boxX1 = n[0];
                    boxY0 = boxY1 = n[1];
                    boxing = true;
                    drawing = false;
                    invalidate();
                    return true;
                }
                current.clear();
                if (drawing && drawPage >= 0) addPoint(ev.getX(), ev.getY(), drawPage);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (boxing && drawPage >= 0) {
                    float[] n = norm(ev.getX(), ev.getY(), drawPage);
                    boxX1 = n[0];
                    boxY1 = n[1];
                    invalidate();
                    return true;
                }
                float dy = ev.getY() - lastY;
                if (Math.abs(ev.getY() - downY) > dp(6) || Math.abs(ev.getX() - downX) > dp(6)) moved = true;
                if (drawing && drawPage >= 0 && !moved) {
                    addPoint(ev.getX(), ev.getY(), drawPage);
                } else if (drawing && drawPage >= 0 && moved) {
                    // keep drawing while the finger stays on the same page
                    addPoint(ev.getX(), ev.getY(), drawPage);
                } else {
                    scrollY -= dy;
                    clampScroll();
                    requestVisible();
                }
                lastY = ev.getY();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (boxing) {
                    boxing = false;
                    finishBox();
                    if (tracker != null) {
                        tracker.recycle();
                        tracker = null;
                    }
                    return true;
                }
                if (drawing) {
                    finishStroke();
                } else if (!moved) {
                    handleTap(ev.getX(), ev.getY());
                } else {
                    tracker.computeCurrentVelocity(1000);
                    float vy = tracker.getYVelocity();
                    if (Math.abs(vy) > dp(120)) {
                        scroller.fling(0, (int) scrollY, 0, (int) -vy, 0, 0, 0,
                                (int) Math.max(0, contentH - getHeight()));
                        postInvalidateOnAnimation();
                    }
                }
                if (tracker != null) {
                    tracker.recycle();
                    tracker = null;
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                drawing = false;
                current.clear();
                if (tracker != null) {
                    tracker.recycle();
                    tracker = null;
                }
                invalidate();
                return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.getCurrY();
            clampScroll();
            requestVisible();
            postInvalidateOnAnimation();
        }
    }

    private void addPoint(float x, float y, int page) {
        RectF r = rectOf(page);
        if (r.width() <= 0 || r.height() <= 0) return;
        float nx = (x - r.left) / r.width();
        float ny = (y - r.top) / r.height();
        if (!current.isEmpty()) {
            float[] last = current.get(current.size() - 1);
            float dx = (nx - last[0]) * r.width();
            float dyy = (ny - last[1]) * r.height();
            if (dx * dx + dyy * dyy < 4f) return;
        }
        current.add(new float[]{nx, ny});
    }

    private void finishStroke() {
        if (current.size() >= 2 && drawPage >= 0 && listener != null) {
            Annotation a = Annotation.stroke(mode == PdfPageView.MODE_MARK ? Annotation.MARK : Annotation.INK,
                    color, mode == PdfPageView.MODE_MARK ? markWidth : penWidth, new ArrayList<>(current));
            listener.onAdd(a, drawPage);
        }
        current.clear();
        drawing = false;
        drawPage = -1;
        invalidate();
    }

    private void handleTap(float x, float y) {
        int page = pageAt(y);
        if (page < 0 || listener == null) return;
        RectF r = rectOf(page);
        if (!r.contains(x, y)) return;
        float nx = (x - r.left) / r.width();
        float ny = (y - r.top) / r.height();
        if (mode == PdfPageView.MODE_TEXT) {
            Annotation hit = findText(page, nx, ny, r);
            if (hit != null) listener.onTapText(hit, page);
            else listener.onTapForText(nx, ny, page);
        } else if (mode == PdfPageView.MODE_ERASE) {
            Annotation hit = findAny(page, x, y, r);
            if (hit != null) listener.onErase(hit, page);
        }
    }

    private Annotation findText(int page, float nx, float ny, RectF r) {
        List<Annotation> list = anns.get(page);
        if (list == null) return null;
        float w = r.width();
        float h = r.height();
        for (int i = list.size() - 1; i >= 0; i--) {
            Annotation a = list.get(i);
            if (a.type != Annotation.TEXT) continue;
            txt.setTextSize(a.textSize * h);
            float tw = txt.measureText(a.text == null ? "" : a.text);
            Paint.FontMetrics fm = txt.getFontMetrics();
            float th = fm.descent - fm.ascent;
            if (nx * w >= a.x * w - dp(8f) && nx * w <= a.x * w + tw + dp(8f)
                    && ny * h >= a.y * h - dp(6f) && ny * h <= a.y * h + th + dp(6f)) {
                return a;
            }
        }
        return null;
    }

    private Annotation findAny(int page, float x, float y, RectF r) {
        List<Annotation> list = anns.get(page);
        if (list == null) return null;
        float w = r.width();
        float h = r.height();
        for (int i = list.size() - 1; i >= 0; i--) {
            Annotation a = list.get(i);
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
                txt.setTextSize(a.textSize * h);
                float tw = txt.measureText(a.text == null ? "" : a.text);
                Paint.FontMetrics fm = txt.getFontMetrics();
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
                    if (dist(x, y, x1, y1, x2, y2) < tol) return a;
                }
            }
        }
        return null;
    }

    private static float dist(float px, float py, float x1, float y1, float x2, float y2) {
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
}
