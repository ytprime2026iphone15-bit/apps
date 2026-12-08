import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * Desktop stand-in for Exporter.java: same geometry code, java.awt instead of android.
 * Builds PDFs with rotated pages and a shifted crop box, stamps marks at known
 * positions in display space, then renders the result and checks the pixels.
 */
public class GeoTest {

    static class A {
        int type; // 0 ink, 1 mark, 2 text
        int color;
        float width;
        float[] pts;
        String text;
        float size, x, y;
    }

    public static void main(String[] args) throws Exception {
        File dir = new File("/tmp/pbtest/out");
        dir.mkdirs();

        int[] rots = {0, 90, 180, 270};
        File src = new File(dir, "rot.pdf");
        makePdf(src, rots, false);
        Map<Integer, List<A>> anns = sampleAnnotations();
        File out = new File(dir, "rot-annotated.pdf");
        long t0 = System.currentTimeMillis();
        annotate(src, anns, out);
        System.out.println("annotate ms=" + (System.currentTimeMillis() - t0));
        check(out, rots, false);

        File src2 = new File(dir, "crop.pdf");
        makePdf(src2, new int[]{0, 90}, true);
        File out2 = new File(dir, "crop-annotated.pdf");
        Map<Integer, List<A>> anns2 = sampleAnnotations();
        anns2.remove(2);
        anns2.remove(3);
        annotate(src2, anns2, out2);
        check(out2, new int[]{0, 90}, true);

        bigTest(dir);
    }

    static Map<Integer, List<A>> sampleAnnotations() {
        Map<Integer, List<A>> m = new HashMap<>();
        for (int p = 0; p < 4; p++) {
            List<A> l = new ArrayList<>();
            // small red ink dot around (10%,10%)
            A ink = new A();
            ink.type = 0;
            ink.color = 0xFF0000;
            ink.width = 0.01f;
            ink.pts = new float[]{0.10f, 0.10f, 0.101f, 0.1005f};
            l.add(ink);
            // highlight band across the middle
            A mark = new A();
            mark.type = 1;
            mark.color = 0xFFFF00;
            mark.width = 0.04f;
            mark.pts = new float[]{0.2f, 0.5f, 0.8f, 0.5f};
            l.add(mark);
            // text near (60%,20%)
            A txt = new A();
            txt.type = 2;
            txt.color = 0x0000FF;
            txt.text = "AB";
            txt.size = 0.03f;
            txt.x = 0.6f;
            txt.y = 0.2f;
            l.add(txt);
            m.put(p, l);
        }
        return m;
    }

    static void makePdf(File f, int[] rots, boolean cropOffset) throws Exception {
        PDDocument doc = new PDDocument();
        for (int r : rots) {
            PDRectangle box = new PDRectangle(595, 842);
            PDPage page = new PDPage(box);
            page.setRotation(r);
            if (cropOffset) {
                page.setMediaBox(new PDRectangle(0, 0, 700, 950));
                page.setCropBox(new PDRectangle(50, 60, 595, 842));
            }
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            cs.setStrokingColor(Color.GRAY);
            cs.setLineWidth(1);
            PDRectangle b = page.getCropBox();
            cs.addRect(b.getLowerLeftX() + 20, b.getLowerLeftY() + 20, b.getWidth() - 40, b.getHeight() - 40);
            cs.stroke();
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA_BOLD, 24);
            cs.newLineAtOffset(b.getLowerLeftX() + 40, b.getLowerLeftY() + b.getHeight() - 60);
            cs.showText("page rot=" + r);
            cs.endText();
            cs.close();
        }
        doc.save(f);
        doc.close();
    }

    static void annotate(File src, Map<Integer, List<A>> anns, File dst) throws Exception {
        PDDocument doc = PDDocument.load(src);
        for (Map.Entry<Integer, List<A>> e : anns.entrySet()) {
            PDPage page = doc.getPage(e.getKey());
            PDRectangle box = page.getCropBox();
            int rot = ((page.getRotation() % 360) + 360) % 360;
            if (rot % 90 != 0) rot = 0;
            float bw = box.getWidth(), bh = box.getHeight();
            boolean swap = rot == 90 || rot == 270;
            float W = swap ? bh : bw, H = swap ? bw : bh;
            float bx = box.getLowerLeftX(), by = box.getLowerLeftY();

            PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, true, true);
            for (A a : e.getValue()) {
                if (a.type == 2) textMark(doc, cs, a, rot, bw, bh, W, H, bx, by);
                else strokeMark(cs, a, rot, bw, bh, W, H, bx, by);
            }
            cs.close();
        }
        doc.save(dst);
        doc.close();
    }

    static float[] mapPoint(float px, float py, int rot, float bw, float bh, float bx, float by) {
        float x, y;
        switch (rot) {
            case 90: x = py; y = px; break;
            case 180: x = bw - px; y = py; break;
            case 270: x = bw - py; y = bh - px; break;
            default: x = px; y = bh - py; break;
        }
        return new float[]{bx + x, by + y};
    }

    static void strokeMark(PDPageContentStream cs, A a, int rot, float bw, float bh,
                           float W, float H, float bx, float by) throws Exception {
        cs.saveGraphicsState();
        if (a.type == 1) {
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.32f);
            gs.setStrokingAlphaConstant(0.32f);
            cs.setGraphicsStateParameters(gs);
        }
        cs.setLineCapStyle(1);
        cs.setLineJoinStyle(1);
        cs.setLineWidth(Math.max(0.4f, a.width * W));
        Color c = new Color(a.color);
        cs.setStrokingColor(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f);
        boolean started = false;
        for (int i = 0; i + 1 < a.pts.length; i += 2) {
            float[] u = mapPoint(a.pts[i] * W, a.pts[i + 1] * H, rot, bw, bh, bx, by);
            if (!started) { cs.moveTo(u[0], u[1]); started = true; } else cs.lineTo(u[0], u[1]);
        }
        if (started) cs.stroke();
        cs.restoreGraphicsState();
    }

    static void textMark(PDDocument doc, PDPageContentStream cs, A a, int rot, float bw, float bh,
                         float W, float H, float bx, float by) throws Exception {
        float sizePt = Math.max(2f, a.size * H);
        float render = 4f;
        int pxSize = Math.round(sizePt * render);
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g0 = probe.createGraphics();
        g0.setFont(new Font("SansSerif", Font.PLAIN, pxSize));
        FontMetrics fm = g0.getFontMetrics();
        float tw = Math.max(1f, fm.stringWidth(a.text));
        float th = Math.max(1f, fm.getDescent() + fm.getAscent());
        g0.dispose();
        int pad = 3;
        int pxW = (int) Math.ceil(tw) + pad * 2;
        int pxH = (int) Math.ceil(th) + pad * 2;
        BufferedImage img = new BufferedImage(pxW, pxH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(new Font("SansSerif", Font.PLAIN, pxSize));
        g.setColor(new Color(a.color));
        g.drawString(a.text, pad, pad + fm.getAscent());
        g.dispose();

        PDImageXObject pd = LosslessFactory.createFromImage(doc, img);
        float wPt = pxW / render, hPt = pxH / render;
        float xPt = a.x * W, yPt = a.y * H;
        float[] bl = mapPoint(xPt, yPt + hPt, rot, bw, bh, bx, by);
        float[] right = mapPoint(xPt + 1f, yPt + hPt, rot, bw, bh, bx, by);
        float[] up = mapPoint(xPt, yPt + hPt - 1f, rot, bw, bh, bx, by);
        Matrix m = new Matrix(
                (right[0] - bl[0]) * wPt, (right[1] - bl[1]) * wPt,
                (up[0] - bl[0]) * hPt, (up[1] - bl[1]) * hPt,
                bl[0], bl[1]);
        cs.saveGraphicsState();
        cs.drawImage(pd, m);
        cs.restoreGraphicsState();
    }

    // ------------------------------------------------------------------ check

    static void check(File f, int[] rots, boolean cropOffset) throws Exception {
        PDDocument doc = PDDocument.load(f);
        PDFRenderer r = new PDFRenderer(doc);
        System.out.println("pages=" + doc.getNumberOfPages());
        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            BufferedImage im = r.renderImageWithDPI(i, 72);
            int W = im.getWidth(), H = im.getHeight();
            int redAt = countNear(im, (int) (0.10 * W), (int) (0.10 * H), 6, Color.RED);
            int yellowBand = countYellow(im, (int) (0.5 * W), (int) (0.5 * H), 8);
            int blueText = countBlue(im, (int) (0.62 * W), (int) (0.22 * H), 30);
            System.out.printf("page %d rot=%d size=%dx%d redDot=%d yellowBand=%d blueText=%d%n",
                    i, rots[i % rots.length], W, H, redAt, yellowBand, blueText);
            ImageIO.write(im, "png", new File(f.getParentFile(), f.getName().replace(".pdf", "-p" + i + ".png")));
        }
        doc.close();
    }

    static int countNear(BufferedImage im, int cx, int cy, int rad, Color want) {
        int n = 0;
        for (int y = cy - rad; y <= cy + rad; y++) {
            for (int x = cx - rad; x <= cx + rad; x++) {
                if (x < 0 || y < 0 || x >= im.getWidth() || y >= im.getHeight()) continue;
                Color c = new Color(im.getRGB(x, y));
                if (c.getRed() > 150 && c.getGreen() < 110 && c.getBlue() < 110) n++;
            }
        }
        return n;
    }

    static int countYellow(BufferedImage im, int cx, int cy, int rad) {
        int n = 0;
        for (int y = cy - rad; y <= cy + rad; y++) {
            for (int x = cx - 60; x <= cx + 60; x++) {
                if (x < 0 || y < 0 || x >= im.getWidth() || y >= im.getHeight()) continue;
                Color c = new Color(im.getRGB(x, y));
                if (c.getRed() > 200 && c.getGreen() > 200 && c.getBlue() < 215) n++;
            }
        }
        return n;
    }

    static int countBlue(BufferedImage im, int cx, int cy, int rad) {
        int n = 0;
        for (int y = cy - rad; y <= cy + rad; y++) {
            for (int x = cx - rad; x <= cx + rad; x++) {
                if (x < 0 || y < 0 || x >= im.getWidth() || y >= im.getHeight()) continue;
                Color c = new Color(im.getRGB(x, y));
                if (c.getBlue() > 150 && c.getRed() < 120 && c.getGreen() < 120) n++;
            }
        }
        return n;
    }

    static void bigTest(File dir) throws Exception {
        File src = new File(dir, "big.pdf");
        PDDocument doc = new PDDocument();
        for (int i = 0; i < 320; i++) {
            PDPage page = new PDPage(PDRectangle.A4);
            page.setRotation(i % 2 == 0 ? 0 : 90);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA, 12);
            cs.newLineAtOffset(60, 760);
            for (int k = 0; k < 20; k++) {
                cs.showText("page " + i + " line " + k + " some document text for the test");
                cs.newLineAtOffset(0, -14);
            }
            cs.endText();
            cs.close();
        }
        doc.save(src);
        doc.close();
        Map<Integer, List<A>> anns = new HashMap<>();
        anns.put(0, sampleAnnotations().get(0));
        anns.put(160, sampleAnnotations().get(1));
        anns.put(319, sampleAnnotations().get(2));
        File out = new File(dir, "big-annotated.pdf");
        long t0 = System.currentTimeMillis();
        annotate(src, anns, out);
        long ms = System.currentTimeMillis() - t0;
        PDDocument chk = PDDocument.load(out);
        System.out.println("big: pages=" + chk.getNumberOfPages() + " exportMs=" + ms
                + " srcKB=" + src.length() / 1024 + " outKB=" + out.length() / 1024);
        chk.close();
    }
}
