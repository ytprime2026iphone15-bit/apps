package android.graphics;

public class Bitmap {
    public enum Config { ARGB_8888 }
    public int w, h;
    public int[] px;

    private Bitmap(int w, int h) {
        this.w = w; this.h = h; this.px = new int[w * h];
    }

    public static Bitmap createBitmap(int w, int h, Config c) {
        return new Bitmap(w, h);
    }

    public int getWidth() { return w; }
    public int getHeight() { return h; }

    public void getPixels(int[] out, int off, int stride, int x, int y, int ww, int hh) {
        for (int j = 0; j < hh; j++) {
            for (int i = 0; i < ww; i++) {
                out[off + j * stride + i] = px[(y + j) * w + (x + i)];
            }
        }
    }

    public void setPixels(int[] in, int off, int stride, int x, int y, int ww, int hh) {
        for (int j = 0; j < hh; j++) {
            for (int i = 0; i < ww; i++) {
                px[(y + j) * w + (x + i)] = in[off + j * stride + i];
            }
        }
    }
}
