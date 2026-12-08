import android.graphics.Bitmap;
import com.mohamed.pdf.QuadCrop;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

public class ScanTest {
    static Bitmap toBitmap(BufferedImage im) {
        Bitmap b = Bitmap.createBitmap(im.getWidth(), im.getHeight(), Bitmap.Config.ARGB_8888);
        im.getRGB(0, 0, im.getWidth(), im.getHeight(), b.px, 0, im.getWidth());
        return b;
    }

    static BufferedImage toImage(Bitmap b) {
        BufferedImage im = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
        im.setRGB(0, 0, b.getWidth(), b.getHeight(), b.px, 0, b.getWidth());
        return im;
    }

    static double meanDiff(BufferedImage a, BufferedImage b) {
        long sum = 0; int n = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                sum += Math.abs(((p >> 16) & 255) - ((q >> 16) & 255));
                sum += Math.abs(((p >> 8) & 255) - ((q >> 8) & 255));
                sum += Math.abs((p & 255) - (q & 255));
                n += 3;
            }
        }
        return (double) sum / n;
    }

    static BufferedImage flatPage(int w, int h) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xFAFAF7));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(0xE8E6DF));
        for (int i = 0; i < 14; i++) g.drawLine(60, 120 + i * 40, w - 60 - (i % 3) * 90, 120 + i * 40);
        g.setColor(new Color(0xD32F2F)); g.fillRect(40, 30, 90, 60);
        g.setColor(new Color(0x1976D2)); g.fillRect(w - 130, 30, 90, 60);
        g.setColor(new Color(0x1B5E20)); g.fillRect(40, h - 90, 90, 60);
        g.setColor(new Color(0xF9A825)); g.fillRect(w - 130, h - 90, 90, 60);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(4f));
        g.drawRect(2, 2, w - 4, h - 4);
        g.dispose();
        return im;
    }

    static BufferedImage photoOf(BufferedImage page, float[] q, int pw, int ph) {
        BufferedImage out = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(0x40474F));
        g.fillRect(0, 0, pw, ph);
        g.dispose();
        double[] h = QuadCrop.squareToQuad(q);
        double[] inv = QuadCrop.invert3(h);
        int[] pagePx = page.getRGB(0, 0, page.getWidth(), page.getHeight(), null, 0, page.getWidth());
        int[] outPx = out.getRGB(0, 0, pw, ph, null, 0, pw);
        for (int y = 0; y < ph; y++) {
            for (int x = 0; x < pw; x++) {
                double d = inv[6] * x + inv[7] * y + inv[8];
                if (d == 0) d = 1e-9;
                double u = (inv[0] * x + inv[1] * y + inv[2]) / d;
                double v = (inv[3] * x + inv[4] * y + inv[5]) / d;
                if (u < 0 || u > 1 || v < 0 || v > 1) continue;
                int sx = (int) Math.min(page.getWidth() - 1, Math.max(0, Math.round(u * page.getWidth())));
                int sy = (int) Math.min(page.getHeight() - 1, Math.max(0, Math.round(v * page.getHeight())));
                outPx[y * pw + x] = pagePx[sy * page.getWidth() + sx];
            }
        }
        out.setRGB(0, 0, pw, ph, outPx, 0, pw);
        return out;
    }

    static void mapCheck(float[] q) {
        double[] h = QuadCrop.squareToQuad(q);
        double[][] uv = {{0, 0}, {1, 0}, {1, 1}, {0, 1}, {0.5, 0.5}};
        for (int i = 0; i < uv.length; i++) {
            double u = uv[i][0], v = uv[i][1];
            double d = h[6] * u + h[7] * v + h[8];
            double X = (h[0] * u + h[1] * v + h[2]) / d;
            double Y = (h[3] * u + h[4] * v + h[5]) / d;
            if (i < 4) System.out.printf("  corner %d -> (%.2f, %.2f) expected (%.2f, %.2f)%n", i, X, Y, q[i * 2], q[i * 2 + 1]);
            else System.out.printf("  centre   -> (%.2f, %.2f)%n", X, Y);
        }
    }

    public static void main(String[] a) throws Exception {
        BufferedImage page = flatPage(600, 800);
        Bitmap flat = toBitmap(page);
        Bitmap idOut = QuadCrop.crop(flat, QuadCrop.fullQuad(page.getWidth(), page.getHeight()), false, 1200);
        System.out.println("identity size " + idOut.getWidth() + "x" + idOut.getHeight()
                + " meanDiff=" + String.format("%.2f", meanDiff(toImage(idOut), page)));

        float[] sub = {100, 100, 500, 100, 500, 700, 100, 700};
        Bitmap subOut = QuadCrop.crop(flat, sub, false, 1200);
        System.out.println("subrect size " + subOut.getWidth() + "x" + subOut.getHeight()
                + " meanDiff=" + String.format("%.2f", meanDiff(toImage(subOut), page.getSubimage(100, 100, 400, 600))));

        float[] quad = {120, 90, 760, 150, 700, 1010, 160, 940};
        BufferedImage photo = photoOf(page, quad, 900, 1100);
        ImageIO.write(photo, "png", new File("/tmp/pbtest/scanout/photo.png"));
        System.out.println("analytic mapping:");
        mapCheck(quad);
        Bitmap back = QuadCrop.crop(toBitmap(photo), quad, false, 2000);
        System.out.println("roundtrip size " + back.getWidth() + "x" + back.getHeight());
        BufferedImage backImg = toImage(back);
        BufferedImage pageScaled = new BufferedImage(back.getWidth(), back.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pageScaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(page, 0, 0, back.getWidth(), back.getHeight(), null);
        g.dispose();
        System.out.println("roundtrip meanDiff=" + String.format("%.2f", meanDiff(backImg, pageScaled)));
        ImageIO.write(backImg, "png", new File("/tmp/pbtest/scanout/crop_plain.png"));

        Bitmap enhanced = QuadCrop.crop(toBitmap(photo), quad, true, 2000);
        BufferedImage en = toImage(enhanced);
        ImageIO.write(en, "png", new File("/tmp/pbtest/scanout/crop_enhanced.png"));
        long lum = 0; int n = 0;
        for (int y = en.getHeight() / 4; y < en.getHeight() * 3 / 4; y += 3)
            for (int x = en.getWidth() / 4; x < en.getWidth() * 3 / 4; x += 3) {
                int p = en.getRGB(x, y);
                lum += (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 151 + (p & 255) * 28) >> 8;
                n++;
            }
        System.out.println("enhanced mean luminance = " + (lum / Math.max(1, n)));

        // dim photo: same scene at 55% brightness, then enhanced
        BufferedImage dim = new BufferedImage(photo.getWidth(), photo.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < photo.getHeight(); y++)
            for (int x = 0; x < photo.getWidth(); x++) {
                int p = photo.getRGB(x, y);
                int r = (int) (((p >> 16) & 255) * 0.55), gg = (int) (((p >> 8) & 255) * 0.55), b = (int) ((p & 255) * 0.55);
                dim.setRGB(x, y, (0xFF << 24) | (r << 16) | (gg << 8) | b);
            }
        ImageIO.write(dim, "png", new File("/tmp/pbtest/scanout/photo_dim.png"));
        Bitmap dimEnh = QuadCrop.crop(toBitmap(dim), quad, true, 2000);
        BufferedImage dimEnhImg = toImage(dimEnh);
        ImageIO.write(dimEnhImg, "png", new File("/tmp/pbtest/scanout/crop_dim_enhanced.png"));
        int paperLum = 0, inkLum = 255, cnt = 0;
        for (int y = 0; y < dimEnhImg.getHeight(); y++)
            for (int x = 0; x < dimEnhImg.getWidth(); x++) {
                int p = dimEnhImg.getRGB(x, y);
                int l = (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 151 + (p & 255) * 28) >> 8;
                paperLum += l; if (l < inkLum) inkLum = l; cnt++;
            }
        System.out.println("dim enhanced: mean=" + (paperLum / cnt) + " darkest=" + inkLum);

        long t0 = System.nanoTime();
        for (int i = 0; i < 3; i++) QuadCrop.crop(toBitmap(photo), quad, true, 2000);
        System.out.println("crop ms avg (900x1100 source) = " + ((System.nanoTime() - t0) / 3_000_000));
    }
}
