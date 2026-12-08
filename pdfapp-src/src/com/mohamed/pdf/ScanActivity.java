package com.mohamed.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Camera -> crop -> page assembly -> PDF. */
public class ScanActivity extends Activity {

    private static final int REQ_CAPTURE = 31;
    private static final int MAX_SRC = 2000;
    private static final int MAX_OUT = 2000;
    private static final int A4_W = 595;
    private static final int A4_H = 842;
    private static final int A4_MARGIN = 18;

    static class Page {
        File orig;
        File out;
        Bitmap thumb;
    }

    private CropView cropView;
    private View cropActions, pagesActions, pagesPanel, busyOverlay;
    private TextView countChip, busyText, enhanceBtn, hintView;
    private LinearLayout thumbStrip;
    private HorizontalScrollView pagesScroll;

    private final List<Page> pages = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Uri pendingUri;
    private Bitmap workBitmap;
    private File workOrig;
    private int editingIndex = -1;
    private boolean enhance = true;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scan);
        cropView = findViewById(R.id.cropView);
        cropActions = findViewById(R.id.cropActions);
        pagesActions = findViewById(R.id.pagesActions);
        pagesPanel = findViewById(R.id.pagesPanel);
        thumbStrip = findViewById(R.id.thumbStrip);
        pagesScroll = findViewById(R.id.pagesScroll);
        countChip = findViewById(R.id.countChip);
        hintView = findViewById(R.id.pagesHint);
        busyOverlay = findViewById(R.id.busyOverlay);
        busyText = findViewById(R.id.busyText);
        enhanceBtn = findViewById(R.id.enhanceBtn);

        findViewById(R.id.scanBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmExit();
            }
        });
        findViewById(R.id.resetBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cropView.reset();
            }
        });
        findViewById(R.id.addPageBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyCrop();
            }
        });
        findViewById(R.id.newShotBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                capture();
            }
        });
        findViewById(R.id.savePdfBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePdf();
            }
        });
        enhanceBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                enhance = !enhance;
                styleEnhance();
            }
        });
        styleEnhance();

        if (savedInstanceState == null) {
            capture();
        } else {
            showPages();
        }
    }

    private void styleEnhance() {
        enhanceBtn.setTextColor(getColor(enhance ? R.color.accent : R.color.ink_soft));
    }

    // --------------------------------------------------------------- capture

    private void capture() {
        if (busy) return;
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "scan_" + System.currentTimeMillis() + ".jpg");
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        Uri target = null;
        try {
            target = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        } catch (Throwable ignored) {
        }
        if (target == null) {
            Toast.makeText(this, R.string.scan_camera_failed, Toast.LENGTH_LONG).show();
            if (pages.isEmpty()) finish();
            return;
        }
        pendingUri = target;
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        i.putExtra(MediaStore.EXTRA_OUTPUT, target);
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_CAPTURE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.scan_no_camera, Toast.LENGTH_LONG).show();
            dropPending();
            if (pages.isEmpty()) finish();
        }
    }

    private void dropPending() {
        if (pendingUri != null) {
            try {
                getContentResolver().delete(pendingUri, null, null);
            } catch (Throwable ignored) {
            }
            pendingUri = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK) {
            dropPending();
            if (workBitmap != null) return;
            if (pages.isEmpty()) finish();
            else showPages();
            return;
        }
        final Uri uri = pendingUri;
        final Bitmap thumbExtra = data != null && data.getExtras() != null
                ? (Bitmap) data.getExtras().get("data") : null;
        if (uri == null && thumbExtra == null) {
            if (pages.isEmpty()) finish();
            else showPages();
            return;
        }
        showBusy(getString(R.string.scan_working));
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                File orig = null;
                try {
                    if (uri != null) bmp = decode(uri, MAX_SRC);
                } catch (Throwable ignored) {
                }
                if (bmp == null && thumbExtra != null) bmp = thumbExtra;
                if (bmp != null) {
                    try {
                        File dir = scanDir();
                        orig = new File(dir, "orig_" + System.currentTimeMillis() + ".jpg");
                        writeJpeg(bmp, orig, 95);
                    } catch (Throwable ignored) {
                        orig = null;
                    }
                }
                final Bitmap fb = bmp;
                final File fo = orig;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        hideBusy();
                        dropPending();
                        if (fb == null) {
                            Toast.makeText(ScanActivity.this, R.string.scan_camera_failed, Toast.LENGTH_LONG).show();
                            if (pages.isEmpty()) finish();
                            else showPages();
                            return;
                        }
                        workBitmap = fb;
                        workOrig = fo;
                        editingIndex = -1;
                        showCrop();
                    }
                });
            }
        }).start();
    }

    private File scanDir() {
        File dir = new File(getCacheDir(), "scan");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private Bitmap decode(Uri uri, int maxSide) throws IOException {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) return null;
        try {
            BitmapFactory.decodeStream(in, null, probe);
        } finally {
            closeQuietly(in);
        }
        if (probe.outWidth <= 0 || probe.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(probe.outWidth, probe.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        in = getContentResolver().openInputStream(uri);
        if (in == null) return null;
        Bitmap b;
        try {
            b = BitmapFactory.decodeStream(in, null, o);
        } finally {
            closeQuietly(in);
        }
        if (b == null) return null;
        int rot = rotation(uri);
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }

    private Bitmap decodeFile(File f, int maxSide) {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), probe);
        if (probe.outWidth <= 0) return null;
        int sample = 1;
        while (Math.max(probe.outWidth, probe.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    private int rotation(Uri uri) {
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) return 0;
            ExifInterface exif = new ExifInterface(in);
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(in);
        }
        return 0;
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }

    private static void writeJpeg(Bitmap b, File f, int quality) throws IOException {
        FileOutputStream fos = new FileOutputStream(f);
        try {
            b.compress(Bitmap.CompressFormat.JPEG, quality, fos);
        } finally {
            fos.close();
        }
    }

    // ------------------------------------------------------------------ crop

    private void showCrop() {
        cropView.setBitmap(workBitmap);
        cropView.setVisibility(View.VISIBLE);
        pagesPanel.setVisibility(View.GONE);
        cropActions.setVisibility(View.VISIBLE);
        pagesActions.setVisibility(View.GONE);
        countChip.setText(getString(R.string.scan_page_count, pages.size() + (editingIndex >= 0 ? 0 : 1)));
        hintView.setVisibility(View.GONE);
    }

    private void showPages() {
        workBitmap = null;
        editingIndex = -1;
        cropView.setBitmap(null);
        cropView.setVisibility(View.GONE);
        pagesPanel.setVisibility(View.VISIBLE);
        cropActions.setVisibility(View.GONE);
        pagesActions.setVisibility(View.VISIBLE);
        countChip.setText(getString(R.string.scan_page_count, pages.size()));
        refreshStrip();
    }

    private void applyCrop() {
        if (workBitmap == null || busy) return;
        final Bitmap src = workBitmap;
        final float[] quad = cropView.getQuad();
        final boolean enh = enhance;
        showBusy(getString(R.string.scan_working));
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap out = null;
                File outFile = null;
                Bitmap thumb = null;
                try {
                    out = QuadCrop.crop(src, quad, enh, MAX_OUT);
                    if (out != null) {
                        outFile = new File(scanDir(), "page_" + System.currentTimeMillis() + ".jpg");
                        writeJpeg(out, outFile, 92);
                        int tw = Math.min(220, out.getWidth());
                        int th = Math.max(1, Math.round(out.getHeight() * (tw / (float) out.getWidth())));
                        thumb = Bitmap.createScaledBitmap(out, tw, th, true);
                    }
                } catch (Throwable ignored) {
                }
                final Bitmap fo = out;
                final File ff = outFile;
                final Bitmap ft = thumb;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        hideBusy();
                        if (fo == null || ff == null) {
                            Toast.makeText(ScanActivity.this, R.string.scan_failed, Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (editingIndex >= 0 && editingIndex < pages.size()) {
                            Page p = pages.get(editingIndex);
                            if (p.out != null && p.out.exists()) p.out.delete();
                            p.out = ff;
                            p.thumb = ft;
                        } else {
                            Page p = new Page();
                            p.orig = workOrig;
                            p.out = ff;
                            p.thumb = ft;
                            pages.add(p);
                        }
                        if (workBitmap != null && workBitmap != fo) {
                            // keep the source for re-cropping through workOrig only
                        }
                        workBitmap = null;
                        editingIndex = -1;
                        showPages();
                    }
                });
            }
        }).start();
    }

    private void refreshStrip() {
        thumbStrip.removeAllViews();
        for (int i = 0; i < pages.size(); i++) {
            thumbStrip.addView(makeThumb(i));
        }
        if (pages.isEmpty()) {
            hintView.setVisibility(View.VISIBLE);
        } else {
            hintView.setVisibility(View.VISIBLE);
        }
    }

    private View makeThumb(final int index) {
        FrameLayout box = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(86), dp(116));
        lp.setMarginEnd(dp(10));
        box.setLayoutParams(lp);

        ImageView iv = new ImageView(this);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        iv.setLayoutParams(ilp);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundResource(R.drawable.bg_card);
        iv.setImageBitmap(pages.get(index).thumb);
        box.addView(iv);

        TextView badge = new TextView(this);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMarginStart(dp(6));
        blp.topMargin = dp(6);
        badge.setLayoutParams(blp);
        badge.setText(String.valueOf(index + 1));
        badge.setTextSize(11f);
        badge.setTextColor(Color.WHITE);
        badge.setBackgroundResource(R.drawable.bg_chip);
        badge.setPadding(dp(6), dp(1), dp(6), dp(1));
        box.addView(badge);

        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pageMenu(index);
            }
        });
        return box;
    }

    private void pageMenu(final int index) {
        if (index < 0 || index >= pages.size()) return;
        final String[] items = new String[]{
                getString(R.string.scan_recrop),
                getString(R.string.scan_move_left),
                getString(R.string.scan_move_right),
                getString(R.string.scan_delete_page)
        };
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.scan_page_menu, index + 1))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) recrop(index);
                        else if (which == 1) move(index, -1);
                        else if (which == 2) move(index, 1);
                        else delete(index);
                    }
                })
                .show();
    }

    private void recrop(final int index) {
        final Page p = pages.get(index);
        if (p.orig == null || !p.orig.exists()) {
            Toast.makeText(this, R.string.scan_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        showBusy(getString(R.string.scan_working));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = decodeFile(p.orig, MAX_SRC);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        hideBusy();
                        if (b == null) {
                            Toast.makeText(ScanActivity.this, R.string.scan_failed, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        workBitmap = b;
                        workOrig = p.orig;
                        editingIndex = index;
                        showCrop();
                    }
                });
            }
        }).start();
    }

    private void move(int index, int dir) {
        int to = index + dir;
        if (to < 0 || to >= pages.size()) return;
        Page p = pages.remove(index);
        pages.add(to, p);
        refreshStrip();
    }

    private void delete(int index) {
        Page p = pages.remove(index);
        if (p.out != null && p.out.exists()) p.out.delete();
        refreshStrip();
        countChip.setText(getString(R.string.scan_page_count, pages.size()));
        if (pages.isEmpty()) {
            showPages();
            capture();
        }
    }

    // ------------------------------------------------------------------- pdf

    private void savePdf() {
        if (pages.isEmpty() || busy) return;
        final List<File> files = new ArrayList<>();
        for (Page p : pages) files.add(p.out);
        showBusy(getString(R.string.scan_building));
        new Thread(new Runnable() {
            @Override
            public void run() {
                File pdf = null;
                String err = null;
                try {
                    pdf = buildPdf(files);
                } catch (Throwable t) {
                    err = t.toString();
                }
                final File f = pdf;
                final String e = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        hideBusy();
                        if (f == null) {
                            Toast.makeText(ScanActivity.this, R.string.scan_failed, Toast.LENGTH_LONG).show();
                            return;
                        }
                        String name = "scan-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".pdf";
                        Uri out = publish(f, name);
                        if (out == null) {
                            Toast.makeText(ScanActivity.this, R.string.scan_failed, Toast.LENGTH_LONG).show();
                            return;
                        }
                        Recents.add(ScanActivity.this, out.toString(), name);
                        Intent i = new Intent(ScanActivity.this, PdfActivity.class);
                        i.setData(out);
                        i.putExtra(PdfActivity.EXTRA_URI, out.toString());
                        i.putExtra(PdfActivity.EXTRA_NAME, name);
                        startActivity(i);
                        finish();
                    }
                });
            }
        }).start();
    }

    private File buildPdf(List<File> files) throws IOException {
        PdfDocument doc = new PdfDocument();
        try {
            for (int i = 0; i < files.size(); i++) {
                Bitmap b = decodeFile(files.get(i), 2200);
                if (b == null) continue;
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(A4_W, A4_H, i + 1).create();
                PdfDocument.Page page = doc.startPage(info);
                Canvas c = page.getCanvas();
                c.drawColor(Color.WHITE);
                float availW = A4_W - A4_MARGIN * 2f;
                float availH = A4_H - A4_MARGIN * 2f;
                float s = Math.min(availW / b.getWidth(), availH / b.getHeight());
                float w = b.getWidth() * s;
                float h = b.getHeight() * s;
                RectF r = new RectF((A4_W - w) / 2f, (A4_H - h) / 2f, (A4_W + w) / 2f, (A4_H + h) / 2f);
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                c.drawBitmap(b, null, r, p);
                doc.finishPage(page);
                b.recycle();
            }
            File dir = scanDir();
            File out = new File(dir, "scan_out.pdf");
            FileOutputStream fos = new FileOutputStream(out);
            try {
                doc.writeTo(fos);
            } finally {
                fos.close();
            }
            return out;
        } finally {
            doc.close();
        }
    }

    private Uri publish(File src, String name) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
        cv.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
        cv.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        } catch (Throwable ignored) {
        }
        if (uri == null) return Uri.fromFile(src);
        try {
            OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) throw new IOException("no stream");
            InputStream in = new FileInputStream(src);
            byte[] buf = new byte[64 * 1024];
            int n;
            try {
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            } finally {
                closeQuietly(in);
                closeQuietly(os);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, done, null, null);
            return uri;
        } catch (Throwable t) {
            try {
                getContentResolver().delete(uri, null, null);
            } catch (Throwable ignored) {
            }
            return Uri.fromFile(src);
        }
    }

    // ------------------------------------------------------------------ misc

    private void confirmExit() {
        if (pages.isEmpty() && workBitmap == null) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.scan_discard_title)
                .setMessage(R.string.scan_discard_body)
                .setPositiveButton(R.string.scan_discard_yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        finish();
                    }
                })
                .setNegativeButton(R.string.keep_editing, null)
                .show();
    }

    @Override
    public void onBackPressed() {
        confirmExit();
    }

    private void showBusy(String text) {
        busy = true;
        busyText.setText(text);
        busyOverlay.setVisibility(View.VISIBLE);
    }

    private void hideBusy() {
        busy = false;
        busyOverlay.setVisibility(View.GONE);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (workBitmap != null) workBitmap.recycle();
    }
}
