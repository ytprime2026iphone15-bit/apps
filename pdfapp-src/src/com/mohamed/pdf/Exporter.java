package com.mohamed.pdf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import com.tom_roush.pdfbox.util.Matrix;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Writes the annotated document to a new PDF.
 *
 * The first choice keeps the original pages untouched and adds the marks as real vector
 * content on top, so the result stays sharp and small. If a PDF is too unusual for the
 * Java parser, it falls back to drawing every page into a new PDF so saving always works.
 */
public class Exporter {

    public interface Progress {
        void onProgress(int done, int total);
    }

    public static void export(PdfSession session, Map<Integer, List<Annotation>> anns, File dst, Progress p)
            throws Exception {
        try {
            vector(session.file, anns, dst, p);
            if (dst.length() > 0) return;
        } catch (Throwable ignored) {
        }
        dst.delete();
        raster(session, anns, dst, p);
    }

    // ---------------------------------------------------------------- vector

    private static void vector(File src, Map<Integer, List<Annotation>> anns, File dst, Progress p)
            throws Exception {
        PDDocument doc = PDDocument.load(src, MemoryUsageSetting.setupMixed(32L * 1024L * 1024L));
        try {
            List<Integer> pages = new ArrayList<>(anns.keySet());
            Collections.sort(pages);
            int total = pages.size();
            int done = 0;
            for (Integer idxObj : pages) {
                int idx = idxObj;
                List<Annotation> list = anns.get(idxObj);
                if (list == null || list.isEmpty()) continue;
                if (idx < 0 || idx >= doc.getNumberOfPages()) continue;
                drawPage(doc, doc.getPage(idx), list);
                done++;
                if (p != null) p.onProgress(done, total);
            }
            doc.save(dst);
        } finally {
            try {
                doc.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void drawPage(PDDocument doc, PDPage page, List<Annotation> list) throws IOException {
        PDRectangle box = page.getCropBox();
        if (box == null) box = page.getMediaBox();
        if (box == null) box = PDRectangle.A4;
        int rot = ((page.getRotation() % 360) + 360) % 360;
        if (rot % 90 != 0) rot = 0;
        float bw = box.getWidth();
        float bh = box.getHeight();
        boolean swap = rot == 90 || rot == 270;
        float W = swap ? bh : bw;
        float H = swap ? bw : bh;
        float bx = box.getLowerLeftX();
        float by = box.getLowerLeftY();

        PDPageContentStream cs = new PDPageContentStream(doc, page,
                PDPageContentStream.AppendMode.APPEND, true, true);
        try {
            for (Annotation a : list) {
                if (a == null || a.isEmpty()) continue;
                if (a.type == Annotation.WHITE) {
                    drawWhiteMark(cs, a, rot, bw, bh, W, H, bx, by);
                } else if (a.type == Annotation.IMAGE) {
                    drawImageMark(doc, cs, a, rot, bw, bh, W, H, bx, by);
                } else if (a.type == Annotation.TEXT) {
                    drawTextMark(doc, cs, a, rot, bw, bh, W, H, bx, by);
                } else {
                    drawStrokeMark(cs, a, rot, bw, bh, W, H, bx, by);
                }
            }
        } finally {
            cs.close();
        }
    }

    /** Maps a point in display space (top-left origin, in points) to PDF user space. */
    private static float[] mapPoint(float px, float py, int rot, float bw, float bh, float bx, float by) {
        float x;
        float y;
        switch (rot) {
            case 90:
                x = py;
                y = px;
                break;
            case 180:
                x = bw - px;
                y = py;
                break;
            case 270:
                x = bw - py;
                y = bh - px;
                break;
            default:
                x = px;
                y = bh - py;
                break;
        }
        return new float[]{bx + x, by + y};
    }

    private static void drawStrokeMark(PDPageContentStream cs, Annotation a, int rot,
                                       float bw, float bh, float W, float H, float bx, float by)
            throws IOException {
        cs.saveGraphicsState();
        try {
            if (a.type == Annotation.MARK) {
                PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
                gs.setNonStrokingAlphaConstant(0.32f);
                gs.setStrokingAlphaConstant(0.32f);
                cs.setGraphicsStateParameters(gs);
            }
            cs.setLineCapStyle(1);
            cs.setLineJoinStyle(1);
            cs.setLineWidth(Math.max(0.4f, a.width * W));
            cs.setStrokingColor(Color.red(a.color) / 255f, Color.green(a.color) / 255f,
                    Color.blue(a.color) / 255f);
            boolean started = false;
            for (int i = 0; i + 1 < a.pts.length; i += 2) {
                float[] u = mapPoint(a.pts[i] * W, a.pts[i + 1] * H, rot, bw, bh, bx, by);
                if (!started) {
                    cs.moveTo(u[0], u[1]);
                    started = true;
                } else {
                    cs.lineTo(u[0], u[1]);
                }
            }
            if (started) cs.stroke();
        } finally {
            cs.restoreGraphicsState();
        }
    }

    /** Fills the box with paper white, hiding whatever was printed under it. */
    private static void drawWhiteMark(PDPageContentStream cs, Annotation a, int rot,
                                      float bw, float bh, float W, float H, float bx, float by)
            throws IOException {
        float x0 = Math.min(a.pts[0], a.pts[2]) * W;
        float x1 = Math.max(a.pts[0], a.pts[2]) * W;
        float y0 = Math.min(a.pts[1], a.pts[3]) * H;
        float y1 = Math.max(a.pts[1], a.pts[3]) * H;
        float[] p00 = mapPoint(x0, y0, rot, bw, bh, bx, by);
        float[] p10 = mapPoint(x1, y0, rot, bw, bh, bx, by);
        float[] p11 = mapPoint(x1, y1, rot, bw, bh, bx, by);
        float[] p01 = mapPoint(x0, y1, rot, bw, bh, bx, by);
        cs.saveGraphicsState();
        try {
            cs.setNonStrokingColor(1f, 1f, 1f);
            cs.moveTo(p00[0], p00[1]);
            cs.lineTo(p10[0], p10[1]);
            cs.lineTo(p11[0], p11[1]);
            cs.lineTo(p01[0], p01[1]);
            cs.closePath();
            cs.fill();
        } finally {
            cs.restoreGraphicsState();
        }
    }

    /** Drops a picture into the box, keeping its proportions. */
    private static void drawImageMark(PDDocument doc, PDPageContentStream cs, Annotation a, int rot,
                                      float bw, float bh, float W, float H, float bx, float by)
            throws IOException {
        Bitmap bmp = Images.get(a.text);
        if (bmp == null || bmp.isRecycled()) return;
        PDImageXObject img;
        try {
            img = LosslessFactory.createFromImage(doc, bmp);
        } catch (Throwable t) {
            return;
        }
        float x0 = Math.min(a.pts[0], a.pts[2]) * W;
        float x1 = Math.max(a.pts[0], a.pts[2]) * W;
        float y0 = Math.min(a.pts[1], a.pts[3]) * H;
        float y1 = Math.max(a.pts[1], a.pts[3]) * H;
        float scale = Math.min((x1 - x0) / bmp.getWidth(), (y1 - y0) / bmp.getHeight());
        float wPt = bmp.getWidth() * scale;
        float hPt = bmp.getHeight() * scale;
        float left = x0 + ((x1 - x0) - wPt) / 2f;
        float top = y0 + ((y1 - y0) - hPt) / 2f;

        float[] bl = mapPoint(left, top + hPt, rot, bw, bh, bx, by);
        float[] right = mapPoint(left + 1f, top + hPt, rot, bw, bh, bx, by);
        float[] up = mapPoint(left, top + hPt - 1f, rot, bw, bh, bx, by);
        Matrix m = new Matrix(
                (right[0] - bl[0]) * wPt, (right[1] - bl[1]) * wPt,
                (up[0] - bl[0]) * hPt, (up[1] - bl[1]) * hPt,
                bl[0], bl[1]);
        cs.saveGraphicsState();
        try {
            cs.drawImage(img, m);
        } finally {
            cs.restoreGraphicsState();
        }
    }

    private static void drawTextMark(PDDocument doc, PDPageContentStream cs, Annotation a, int rot,
                                     float bw, float bh, float W, float H, float bx, float by)
            throws IOException {
        String t = a.text == null ? "" : a.text;
        if (t.trim().isEmpty()) return;
        float sizePt = Math.max(2f, a.textSize * H);
        final float render = 4f; // pixels per point while rasterising the glyphs

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(a.color);
        paint.setTextSize(sizePt * render);
        paint.setTypeface(Typeface.DEFAULT);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float tw = Math.max(1f, paint.measureText(t));
        float th = Math.max(1f, fm.descent - fm.ascent);
        int pad = 3;
        int pxW = (int) Math.ceil(tw) + pad * 2;
        int pxH = (int) Math.ceil(th) + pad * 2;
        Bitmap bmp = Bitmap.createBitmap(Math.max(1, pxW), Math.max(1, pxH), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawText(t, pad, pad - fm.ascent, paint);

        PDImageXObject img;
        try {
            img = LosslessFactory.createFromImage(doc, bmp);
        } finally {
            bmp.recycle();
        }

        float wPt = pxW / render;
        float hPt = pxH / render;
        float xPt = a.x * W;
        float yPt = a.y * H;

        float[] bl = mapPoint(xPt, yPt + hPt, rot, bw, bh, bx, by);
        float[] right = mapPoint(xPt + 1f, yPt + hPt, rot, bw, bh, bx, by);
        float[] up = mapPoint(xPt, yPt + hPt - 1f, rot, bw, bh, bx, by);

        Matrix m = new Matrix(
                (right[0] - bl[0]) * wPt, (right[1] - bl[1]) * wPt,
                (up[0] - bl[0]) * hPt, (up[1] - bl[1]) * hPt,
                bl[0], bl[1]);
        cs.saveGraphicsState();
        try {
            cs.drawImage(img, m);
        } finally {
            cs.restoreGraphicsState();
        }
    }

    // ---------------------------------------------------------------- raster

    private static void raster(PdfSession session, Map<Integer, List<Annotation>> anns, File dst, Progress p)
            throws Exception {
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(session.file, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(pfd);
        PdfDocument out = new PdfDocument();
        try {
            int n = renderer.getPageCount();
            Paint blit = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            for (int i = 0; i < n; i++) {
                PdfRenderer.Page pg = renderer.openPage(i);
                int wPt = 1;
                int hPt = 1;
                Bitmap bmp = null;
                try {
                    wPt = Math.max(1, pg.getWidth());
                    hPt = Math.max(1, pg.getHeight());
                    float scale = Math.min(2.2f, 2400f / Math.max(wPt, hPt));
                    int pw = Math.max(1, Math.round(wPt * scale));
                    int ph = Math.max(1, Math.round(hPt * scale));
                    bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(0xFFFFFFFF);
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.setScale(scale, scale);
                    pg.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                } finally {
                    pg.close();
                }
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(wPt, hPt, i + 1).create();
                PdfDocument.Page page = out.startPage(info);
                Canvas c = page.getCanvas();
                if (bmp != null) {
                    c.drawBitmap(bmp, null, new RectF(0, 0, wPt, hPt), blit);
                    bmp.recycle();
                }
                drawOnCanvas(c, anns.get(i), wPt, hPt);
                out.finishPage(page);
                if (p != null) p.onProgress(i + 1, n);
            }
            FileOutputStream fos = new FileOutputStream(dst);
            try {
                out.writeTo(fos);
            } finally {
                fos.close();
            }
        } finally {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
            try {
                renderer.close();
            } catch (Throwable ignored) {
            }
            try {
                pfd.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void drawOnCanvas(Canvas c, List<Annotation> list, float W, float H) {
        if (list == null) return;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (Annotation a : list) {
            if (a == null || a.isEmpty()) continue;
            if (a.isBox()) {
                RectF box = new RectF(Math.min(a.pts[0], a.pts[2]) * W, Math.min(a.pts[1], a.pts[3]) * H,
                        Math.max(a.pts[0], a.pts[2]) * W, Math.max(a.pts[1], a.pts[3]) * H);
                if (a.type == Annotation.WHITE) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFFFFFFFF);
                    c.drawRect(box, paint);
                } else {
                    Bitmap pic = Images.get(a.text);
                    if (pic != null && !pic.isRecycled()) {
                        c.drawBitmap(pic, null, PdfPageView.fit(pic, box), paint);
                    }
                }
                continue;
            }
            if (a.type == Annotation.TEXT) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(a.color);
                paint.setTextSize(a.textSize * H);
                paint.setTypeface(Typeface.DEFAULT);
                Paint.FontMetrics fm = paint.getFontMetrics();
                c.drawText(a.text == null ? "" : a.text, a.x * W, a.y * H - fm.ascent, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(Math.max(0.5f, a.width * W));
                paint.setColor(a.color);
                paint.setAlpha(a.type == Annotation.MARK ? 90 : 255);
                Path path = new Path();
                boolean started = false;
                for (int i = 0; i + 1 < a.pts.length; i += 2) {
                    float x = a.pts[i] * W;
                    float y = a.pts[i + 1] * H;
                    if (!started) {
                        path.moveTo(x, y);
                        started = true;
                    } else {
                        path.lineTo(x, y);
                    }
                }
                if (started) c.drawPath(path, paint);
                paint.setAlpha(255);
            }
        }
    }
}
