package com.mohamed.pdf;

import android.app.Activity;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Read-only viewer for .docx, .xlsx and plain text, so "opens any file" is true without
 * leaving the app. Nothing here edits or saves; the original file is never touched.
 */
public class TextDocActivity extends Activity {

    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_NAME = "name";

    private TextView docText;
    private TextView sheetText;
    private View sheetScroll;
    private TextView titleView;
    private TextView subtitleView;
    private View busy;
    private TextView busyText;

    private Uri docUri;
    private String docName = "document";

    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String uriStr = getIntent().getStringExtra(EXTRA_URI);
        if (uriStr == null && getIntent().getData() != null) uriStr = getIntent().getData().toString();
        if (uriStr == null) {
            finish();
            return;
        }
        docUri = Uri.parse(uriStr);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (name != null && !name.trim().isEmpty()) docName = name;

        setContentView(R.layout.activity_text);
        docText = findViewById(R.id.docText);
        sheetText = findViewById(R.id.sheetText);
        sheetScroll = findViewById(R.id.sheetScroll);
        titleView = findViewById(R.id.title);
        subtitleView = findViewById(R.id.subtitle);
        busy = findViewById(R.id.busy);
        busyText = findViewById(R.id.busyText);

        titleView.setText(docName);
        subtitleView.setText(Office.describe(docName));
        findViewById(R.id.backBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        load();
    }

    private void load() {
        busyText.setText(getString(R.string.loading));
        busy.setVisibility(View.VISIBLE);
        final Uri uri = docUri;
        final String name = docName;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "docs");
                    if (!dir.exists()) dir.mkdirs();
                    File cache = new File(dir, "doc_" + Math.abs(uri.toString().hashCode()) + ext(name));
                    if (!cache.exists() || cache.length() == 0) {
                        InputStream in = getContentResolver().openInputStream(uri);
                        if (in == null) throw new java.io.IOException("no stream");
                        FileOutputStream fos = new FileOutputStream(cache);
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                        fos.close();
                        in.close();
                    }
                    final Object parsed = Office.open(cache, name);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            show(parsed);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            busy.setVisibility(View.GONE);
                            Toast.makeText(TextDocActivity.this, R.string.open_failed, Toast.LENGTH_LONG).show();
                            finish();
                        }
                    });
                }
            }
        }).start();
    }

    private static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? ".bin" : name.substring(i).toLowerCase();
    }

    @SuppressWarnings("unchecked")
    private void show(Object parsed) {
        busy.setVisibility(View.GONE);
        if (parsed instanceof String) {
            String s = (String) parsed;
            docText.setVisibility(View.VISIBLE);
            sheetScroll.setVisibility(View.GONE);
            docText.setText(s.isEmpty() ? getString(R.string.doc_empty) : s);
            subtitleView.setText("ملف نصي · " + countLines(s) + " سطر");
            return;
        }
        if (parsed instanceof List && !((List<?>) parsed).isEmpty()
                && ((List<?>) parsed).get(0) instanceof Office.Sheet) {
            List<Office.Sheet> sheets = (List<Office.Sheet>) parsed;
            docText.setVisibility(View.GONE);
            sheetScroll.setVisibility(View.VISIBLE);
            sheetText.setText(buildSheets(sheets));
            int rows = 0;
            for (Office.Sheet s : sheets) rows += s.rows.size();
            subtitleView.setText("إكسيل · " + sheets.size() + " ورقة · " + rows + " صف · قراءة فقط");
            return;
        }
        List<Office.Para> paras = (List<Office.Para>) parsed;
        docText.setVisibility(View.VISIBLE);
        sheetScroll.setVisibility(View.GONE);
        if (paras.isEmpty()) {
            docText.setText(getString(R.string.doc_empty));
            return;
        }
        docText.setText(buildParas(paras));
        int words = 0;
        for (Office.Para p : paras) {
            String t = p.text().trim();
            if (!t.isEmpty()) words += t.split("\\s+").length;
        }
        subtitleView.setText("وورد · " + paras.size() + " فقرة · " + words + " كلمة · قراءة فقط");
    }

    private static int countLines(String s) {
        int n = 1;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') n++;
        return n;
    }

    private CharSequence buildParas(List<Office.Para> paras) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Office.Para p : paras) {
            int start = sb.length();
            for (Office.Run r : p.runs) {
                int s = sb.length();
                sb.append(r.text);
                int e = sb.length();
                if (e > s) {
                    if (r.bold) sb.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (r.italic) sb.setSpan(new StyleSpan(Typeface.ITALIC), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (r.underline) sb.setSpan(new UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            int end = sb.length();
            if (p.heading > 0 && end > start) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(p.heading == 1 ? 1.45f : (p.heading == 2 ? 1.25f : 1.12f)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sb.append("\n\n");
        }
        return sb;
    }

    private CharSequence buildSheets(List<Office.Sheet> sheets) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (Office.Sheet sh : sheets) {
            int hs = sb.length();
            sb.append(sh.name).append('\n');
            sb.setSpan(new StyleSpan(Typeface.BOLD), hs, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int cols = Math.min(sh.width, 32);
            int[] w = new int[cols];
            for (String[] row : sh.rows) {
                for (int i = 0; i < cols && i < row.length; i++) {
                    String c = row[i] == null ? "" : row[i];
                    if (c.length() > 26) c = c.substring(0, 26);
                    if (c.length() > w[i]) w[i] = c.length();
                }
            }
            for (String[] row : sh.rows) {
                StringBuilder line = new StringBuilder();
                for (int i = 0; i < cols; i++) {
                    String c = i < row.length && row[i] != null ? row[i] : "";
                    if (c.length() > 26) c = c.substring(0, 25) + "…";
                    line.append(c);
                    if (i < cols - 1) {
                        for (int k = c.length(); k < w[i] + 2; k++) line.append(' ');
                    }
                }
                int ls = sb.length();
                sb.append(line);
                sb.append('\n');
                sb.setSpan(new android.text.style.TypefaceSpan("monospace"), ls, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sb.append('\n');
        }
        return sb;
    }
}
