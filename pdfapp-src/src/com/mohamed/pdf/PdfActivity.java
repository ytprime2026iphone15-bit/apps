package com.mohamed.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PdfActivity extends Activity implements PdfPageView.Listener, PdfScrollView.Listener {

    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_NAME = "name";

    private static final int REQ_CREATE = 21;
    private static final int REQ_IMAGE = 22;

    private static final int[] COLORS = {
            0xFF101828, 0xFFE03131, 0xFF2F6BFF, 0xFF2F9E44,
            0xFFF08C00, 0xFF7048E8, 0xFFFFC400, 0xFF667085
    };
    private static final float[] WIDTHS = {0.0022f, 0.0035f, 0.0062f};

    /** Indexed by mode, so TOOL_IDS[PdfPageView.MODE_PEN] is the pen button. */
    private static final int[] TOOL_IDS = {
            R.id.toolView, R.id.toolPen, R.id.toolMark, R.id.toolText, R.id.toolErase,
            R.id.toolWhite, R.id.toolImage
    };

    private PdfPageView pageView;
    private PdfScrollView scrollView;
    private boolean scrollMode = false;
    private TextView titleView, subtitleView, pageChip, busyText;
    private View busy, colorScroll, undoBtn, redoBtn;
    private LinearLayout colorStrip;

    private PdfSession session;
    private Uri docUri;
    private String docName = "document.pdf";
    private File cacheFile;

    private final Map<Integer, List<Annotation>> anns = new HashMap<>();
    private final Deque<Edit> undoStack = new ArrayDeque<>();
    private final Deque<Edit> redoStack = new ArrayDeque<>();

    private boolean dirty = false;
    private boolean finishAfterSave = false;
    private int mode = PdfPageView.MODE_VIEW;
    /** The page the reader is on, in whichever mode is showing. Single source of truth. */
    private int currentPage = 0;
    private int color = COLORS[0];
    private float penWidth = WIDTHS[1];

    private final Handler ui = new Handler(Looper.getMainLooper());

    private static class Edit {
        final int page;
        final Annotation a;
        final boolean added;

        Edit(int page, Annotation a, boolean added) {
            this.page = page;
            this.a = a;
            this.added = added;
        }
    }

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

        setContentView(R.layout.activity_pdf);
        pageView = findViewById(R.id.pageView);
        scrollView = findViewById(R.id.scrollView);
        scrollView.setListener(this);
        titleView = findViewById(R.id.title);
        subtitleView = findViewById(R.id.subtitle);
        pageChip = findViewById(R.id.pageChip);
        busy = findViewById(R.id.busy);
        busyText = findViewById(R.id.busyText);
        colorScroll = findViewById(R.id.colorScroll);
        colorStrip = findViewById(R.id.colorStrip);
        undoBtn = findViewById(R.id.undoBtn);
        redoBtn = findViewById(R.id.redoBtn);

        titleView.setText(docName);
        pageView.setListener(this);

        findViewById(R.id.backBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmExit();
            }
        });
        findViewById(R.id.saveBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSave();
            }
        });
        findViewById(R.id.viewToggle).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setScrollMode(!scrollMode, true);
            }
        });
        pageChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askPage();
            }
        });
        findViewById(R.id.navPrev).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goTo(currentPage - 1);
            }
        });
        findViewById(R.id.navNext).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goTo(currentPage + 1);
            }
        });
        for (int i = 0; i < TOOL_IDS.length; i++) {
            final int m = i;
            findViewById(TOOL_IDS[i]).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setMode(m);
                }
            });
        }
        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doUndo();
            }
        });
        redoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRedo();
            }
        });

        buildColorStrip();
        setMode(PdfPageView.MODE_VIEW);
        load();
    }

    // ------------------------------------------------------------------ open

    private void load() {
        showBusy(getString(R.string.loading));
        final Uri uri = docUri;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "docs");
                    if (!dir.exists()) dir.mkdirs();
                    cacheFile = new File(dir, "doc_" + Math.abs(uri.toString().hashCode()) + ".pdf");
                    if (!cacheFile.exists() || cacheFile.length() == 0) {
                        InputStream in = getContentResolver().openInputStream(uri);
                        if (in == null) throw new java.io.IOException("no stream");
                        FileOutputStream fos = new FileOutputStream(cacheFile);
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                        fos.close();
                        in.close();
                    }
                    final PdfSession s = new PdfSession(cacheFile);
                    loadAnnotations();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            onReady(s);
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            hideBusy();
                            Toast.makeText(PdfActivity.this, R.string.open_failed, Toast.LENGTH_LONG).show();
                            finish();
                        }
                    });
                }
            }
        }).start();
    }

    private void onReady(PdfSession s) {
        session = s;
        currentPage = 0;
        pageView.setSession(s);
        scrollView.setSession(s);
        scrollView.setAnnotations(anns);
        setScrollMode(getPreferences(MODE_PRIVATE).getBoolean("scroll", false), false);
        subtitleView.setText(s.pageCount == 1 ? "PDF · صفحة واحدة" : "PDF · " + s.pageCount + " صفحة");
        pageView.setAnnotations(list(0));
        updateChip();
        updateUndoRedo();
        hideBusy();
    }

    private void setScrollMode(boolean on, boolean remember) {
        scrollMode = on;
        pageView.setVisibility(on ? View.GONE : View.VISIBLE);
        scrollView.setVisibility(on ? View.VISIBLE : View.GONE);
        scrollView.setAnnotations(anns);
        scrollView.setMode(mode);
        scrollView.setColor(color);
        scrollView.setPenWidth(penWidth);
        if (session != null) {
            if (on) {
                scrollView.scrollToPage(currentPage);
            } else {
                currentPage = scrollView.getVisiblePage();
                pageView.setPage(currentPage);
                pageView.setAnnotations(list(currentPage));
            }
        }
        View toggle = findViewById(R.id.viewToggle);
        if (toggle instanceof ImageView) {
            ((ImageView) toggle).setColorFilter(getColor(on ? R.color.accent : R.color.ink_soft));
        }
        updateChip();
        if (remember) getPreferences(MODE_PRIVATE).edit().putBoolean("scroll", on).apply();
    }

    private void refreshViews() {
        pageView.setAnnotations(list(pageView.getPage()));
        scrollView.setAnnotations(anns);
    }

    private void addTo(int page, Annotation a) {
        list(page).add(a);
        undoStack.push(new Edit(page, a, true));
        redoStack.clear();
        dirty = true;
        refreshViews();
        updateUndoRedo();
    }

    @Override
    public void onRequestPage(int page, float scale) {
        if (session == null) return;
        session.requestPage(page, scale, new PdfSession.Callback() {
            @Override
            public void onBitmap(int p, float sc, Bitmap b) {
                scrollView.onPageBitmap(p, sc, b);
            }
        });
    }

    @Override
    public void onAdd(Annotation a, int page) {
        addTo(page, a);
    }

    @Override
    public void onErase(Annotation a, int page) {
        List<Annotation> l = list(page);
        if (l.remove(a)) {
            undoStack.push(new Edit(page, a, false));
            redoStack.clear();
            dirty = true;
            refreshViews();
            updateUndoRedo();
        }
    }

    @Override
    public void onTapForText(float nx, float ny, int page) {
        showTextDialog(null, nx, ny, page);
    }

    @Override
    public void onTapText(Annotation a, int page) {
        showTextDialog(a, a.x, a.y, page);
    }

    @Override
    public void onVisiblePage(int page) {
        currentPage = page;
        updateChip();
    }

    private List<Annotation> list(int page) {
        List<Annotation> l = anns.get(page);
        if (l == null) {
            l = new ArrayList<>();
            anns.put(page, l);
        }
        return l;
    }

    private int totalMarks() {
        int n = 0;
        for (List<Annotation> l : anns.values()) n += l.size();
        return n;
    }

    private File annFile() {
        return new File(getFilesDir(), "anns_" + Math.abs(docUri.toString().hashCode()) + ".json");
    }

    private void loadAnnotations() {
        File f = annFile();
        if (!f.exists()) return;
        try {
            byte[] buf = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
            in.close();
            org.json.JSONObject root = new org.json.JSONObject(new String(buf, "UTF-8"));
            java.util.Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                try {
                    int page = Integer.parseInt(k);
                    anns.put(page, Annotation.listFromJson(root.optString(k, "[]")));
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void saveAnnotations() {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            for (Map.Entry<Integer, List<Annotation>> e : anns.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                root.put(String.valueOf(e.getKey()), new org.json.JSONArray(Annotation.listToJson(e.getValue())));
            }
            FileOutputStream fos = new FileOutputStream(annFile());
            fos.write(root.toString().getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    // ----------------------------------------------------------------- tools

    private void setMode(int m) {
        mode = m;
        pageView.setMode(m);
        scrollView.setMode(m);
        if (m == PdfPageView.MODE_IMAGE) pickImage();
        for (int i = 0; i < TOOL_IDS.length; i++) {
            LinearLayout btn = findViewById(TOOL_IDS[i]);
            boolean selected = i == m;
            btn.setSelected(selected);
            int tint = getColor(selected ? R.color.accent : R.color.ink_soft);
            View icon = btn.getChildAt(0);
            View label = btn.getChildAt(1);
            if (icon instanceof ImageView) ((ImageView) icon).setColorFilter(tint);
            if (label instanceof TextView) ((TextView) label).setTextColor(tint);
        }
        boolean show = m == PdfPageView.MODE_PEN || m == PdfPageView.MODE_MARK
                || m == PdfPageView.MODE_TEXT;
        colorScroll.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Picks a picture from the gallery, then the next drag on the page places it. */
    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_IMAGE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.open_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void placeImage(Uri uri) {
        try {
            File dir = new File(getFilesDir(), "imgs");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "img_" + System.currentTimeMillis() + ".jpg");
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new java.io.IOException("no stream");
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            fos.close();
            in.close();
            pageView.setPendingImage(out.getAbsolutePath());
            scrollView.setPendingImage(out.getAbsolutePath());
            Toast.makeText(this, R.string.place_image, Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, R.string.open_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void buildColorStrip() {
        colorStrip.removeAllViews();
        int cell = (int) dp(34);
        for (int i = 0; i < COLORS.length; i++) {
            final int c = COLORS[i];
            View dot = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, cell);
            lp.setMargins((int) dp(3), 0, (int) dp(3), 0);
            dot.setLayoutParams(lp);
            dot.setTag("c" + c);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    color = c;
                    pageView.setColor(c);
                    scrollView.setColor(c);
                    styleDots();
                }
            });
            colorStrip.addView(dot);
        }
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams((int) dp(14), 1));
        colorStrip.addView(gap);
        for (int i = 0; i < WIDTHS.length; i++) {
            final float w = WIDTHS[i];
            android.widget.FrameLayout box = new android.widget.FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, cell);
            lp.setMargins((int) dp(3), 0, (int) dp(3), 0);
            box.setLayoutParams(lp);
            box.setTag("w" + i);
            View inner = new View(this);
            int d = (int) dp(6 + i * 5);
            android.widget.FrameLayout.LayoutParams ilp =
                    new android.widget.FrameLayout.LayoutParams(d, d, android.view.Gravity.CENTER);
            inner.setLayoutParams(ilp);
            GradientDrawable ig = new GradientDrawable();
            ig.setShape(GradientDrawable.OVAL);
            ig.setColor(0xFF101828);
            inner.setBackground(ig);
            box.addView(inner);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    penWidth = w;
                    pageView.setPenWidth(w);
                    scrollView.setPenWidth(w);
                    styleDots();
                }
            });
            colorStrip.addView(box);
        }
        styleDots();
    }

    private void styleDots() {
        for (int i = 0; i < colorStrip.getChildCount(); i++) {
            View v = colorStrip.getChildAt(i);
            Object tag = v.getTag();
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            if (tag instanceof String && ((String) tag).startsWith("c")) {
                int c = (int) Long.parseLong(((String) tag).substring(1));
                boolean sel = c == color;
                g.setColor(c);
                g.setStroke((int) dp(sel ? 3 : 1), sel ? getColor(R.color.accent) : 0x22000000);
                v.setBackground(g);
            } else if (tag instanceof String && ((String) tag).startsWith("w")) {
                int idx = Integer.parseInt(((String) tag).substring(1));
                boolean sel = Math.abs(WIDTHS[idx] - penWidth) < 0.00001f;
                g.setColor(sel ? 0x112F6BFF : 0x00000000);
                g.setStroke((int) dp(sel ? 2 : 1), sel ? getColor(R.color.accent) : 0x22000000);
                v.setBackground(g);
            }
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    // -------------------------------------------------------------- page view

    @Override
    public void onRequestRender(int page, float scale) {
        if (session == null) return;
        session.request(page, scale, new PdfSession.Callback() {
            @Override
            public void onBitmap(int p, float s, Bitmap bitmap) {
                pageView.setBitmap(p, s, bitmap);
            }
        });
        // warm the pages on either side so a turn is instant
        session.prefetch(page + 1, scale);
        session.prefetch(page - 1, scale);
    }

    @Override
    public void onAdd(Annotation a) {
        addTo(pageView.getPage(), a);
    }

    @Override
    public void onErase(Annotation a) {
        onErase(a, pageView.getPage());
    }

    @Override
    public void onTapForText(float nx, float ny) {
        showTextDialog(null, nx, ny, pageView.getPage());
    }

    @Override
    public void onTapText(Annotation a) {
        showTextDialog(a, a.x, a.y, pageView.getPage());
    }

    @Override
    public void onSwipe(int dir) {
        goTo(currentPage + dir);
    }

    @Override
    public void onZoomChanged(float zoom) {
    }

    private void goTo(int target) {
        if (session == null) return;
        int np = Math.max(0, Math.min(session.pageCount - 1, target));
        currentPage = np;
        if (scrollMode) {
            scrollView.scrollToPage(np);
            updateChip();
            return;
        }
        int from = pageView.getPage();
        if (np != from) {
            pageView.setPage(np);
            pageView.setAnnotations(list(np));
            pageView.animatePage(np > from ? 1 : -1);
        }
        updateChip();
    }

    private void updateChip() {
        if (session == null) return;
        if (!scrollMode) currentPage = pageView.getPage();
        pageChip.setText(getString(R.string.page_of, currentPage + 1, session.pageCount));
    }

    private void askPage() {
        if (session == null) return;
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("1 - " + session.pageCount);
        input.setText(String.valueOf(currentPage + 1));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle(R.string.go_to_page)
                .setView(padView(input))
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            int p = Integer.parseInt(input.getText().toString().trim());
                            goTo(p - 1);
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private View padView(View v) {
        LinearLayout box = new LinearLayout(this);
        int p = (int) dp(18);
        box.setPadding(p, p / 2, p, 0);
        box.addView(v, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private void showTextDialog(final Annotation existing, final float nx, final float ny, final int page) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(2);
        input.setHint(R.string.text_hint);
        if (existing != null && existing.text != null) {
            input.setText(existing.text);
            input.setSelection(input.getText().length());
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(R.string.tool_text)
                .setView(padView(input))
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String t = input.getText().toString().trim();
                        if (t.isEmpty()) return;
                        if (existing != null) {
                            existing.text = t;
                            dirty = true;
                            refreshViews();
                        } else {
                            addTo(page, Annotation.text(color, nx, ny, pageView.getTextSize(), t));
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null);
        if (existing != null) {
            b.setNeutralButton(R.string.delete, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    onErase(existing, page);
                }
            });
        }
        AlertDialog dlg = b.create();
        dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
    }

    // ------------------------------------------------------------------ undo

    private void doUndo() {
        if (undoStack.isEmpty()) return;
        Edit e = undoStack.pop();
        List<Annotation> l = list(e.page);
        if (e.added) l.remove(e.a);
        else l.add(e.a);
        redoStack.push(e);
        dirty = true;
        refreshViews();
        updateUndoRedo();
    }

    private void doRedo() {
        if (redoStack.isEmpty()) return;
        Edit e = redoStack.pop();
        List<Annotation> l = list(e.page);
        if (e.added) l.add(e.a);
        else l.remove(e.a);
        undoStack.push(e);
        dirty = true;
        refreshViews();
        updateUndoRedo();
    }

    private void updateUndoRedo() {
        undoBtn.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        redoBtn.setAlpha(redoStack.isEmpty() ? 0.35f : 1f);
    }

    // ------------------------------------------------------------------ save

    private void startSave() {
        if (session == null) return;
        if (totalMarks() == 0) {
            Toast.makeText(this, R.string.no_changes, Toast.LENGTH_SHORT).show();
            return;
        }
        String base = docName;
        if (base.toLowerCase().endsWith(".pdf")) base = base.substring(0, base.length() - 4);
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, getString(R.string.export_name, base));
        try {
            startActivityForResult(i, REQ_CREATE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CREATE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            exportTo(data.getData());
        } else if (requestCode == REQ_IMAGE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                placeImage(data.getData());
            } else if (mode == PdfPageView.MODE_IMAGE) {
                setMode(PdfPageView.MODE_VIEW);
            }
        }
    }

    private void exportTo(final Uri target) {
        final Map<Integer, List<Annotation>> snapshot = new HashMap<>();
        for (Map.Entry<Integer, List<Annotation>> e : anns.entrySet()) {
            if (!e.getValue().isEmpty()) snapshot.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        showBusy(getString(R.string.saving));
        new Thread(new Runnable() {
            @Override
            public void run() {
                File tmp = new File(getCacheDir(), "export_" + System.currentTimeMillis() + ".pdf");
                try {
                    Exporter.export(session, snapshot, tmp, new Exporter.Progress() {
                        @Override
                        public void onProgress(final int done, final int total) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    busyText.setText(getString(R.string.saving) + " " + done + "/" + total);
                                }
                            });
                        }
                    });
                    OutputStream os = getContentResolver().openOutputStream(target);
                    if (os == null) throw new java.io.IOException("no target");
                    FileInputStream fis = new FileInputStream(tmp);
                    byte[] buf = new byte[128 * 1024];
                    int n;
                    while ((n = fis.read(buf)) > 0) os.write(buf, 0, n);
                    fis.close();
                    os.flush();
                    os.close();
                    tmp.delete();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            hideBusy();
                            dirty = false;
                            Toast.makeText(PdfActivity.this, R.string.saved, Toast.LENGTH_LONG).show();
                            if (finishAfterSave) finish();
                        }
                    });
                } catch (final Throwable t) {
                    tmp.delete();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            hideBusy();
                            Toast.makeText(PdfActivity.this, R.string.save_failed, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------ misc

    private void showBusy(String text) {
        busyText.setText(text);
        busy.setVisibility(View.VISIBLE);
    }

    private void hideBusy() {
        busy.setVisibility(View.GONE);
    }

    private void confirmExit() {
        if (!dirty || totalMarks() == 0) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.unsaved_title)
                .setMessage(R.string.unsaved_body)
                .setPositiveButton(R.string.save_and_close, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        finishAfterSave = true;
                        startSave();
                    }
                })
                .setNeutralButton(R.string.close_without, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        dirty = false;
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

    @Override
    protected void onPause() {
        super.onPause();
        saveAnnotations();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        saveAnnotations();
        if (session != null) {
            session.close();
            session = null;
        }
    }
}
