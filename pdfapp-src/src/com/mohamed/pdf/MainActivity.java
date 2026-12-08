package com.mohamed.pdf;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_OPEN = 11;

    private LinearLayout recentList;
    private TextView emptyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        recentList = findViewById(R.id.recentList);
        emptyText = findViewById(R.id.emptyText);
        findViewById(R.id.openBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFile();
            }
        });
        findViewById(R.id.scanBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ScanActivity.class));
            }
        });
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri uri = intent.getData();
            open(uri, displayName(uri), intent.getType());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "text/plain"});
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            Toast.makeText(this, R.string.open_failed, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            open(uri, displayName(uri));
        }
    }

    private void open(Uri uri, String name) {
        open(uri, name, null);
    }

    private void open(Uri uri, String name, String mime) {
        if (name == null || name.trim().isEmpty()) name = "document.pdf";
        Recents.add(this, uri.toString(), name);
        boolean office = Office.isOfficeName(name)
                || (mime != null && !"application/pdf".equals(mime) && Office.isOfficeMime(mime));
        Intent i = new Intent(this, office ? TextDocActivity.class : PdfActivity.class);
        i.setData(uri);
        i.putExtra(TextDocActivity.EXTRA_URI, uri.toString());
        i.putExtra(TextDocActivity.EXTRA_NAME, name);
        startActivity(i);
    }

    private String displayName(Uri uri) {
        try {
            ContentResolver cr = getContentResolver();
            Cursor c = cr.query(uri, null, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) {
                            String s = c.getString(idx);
                            if (s != null && !s.isEmpty()) return s;
                        }
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "document.pdf" : last;
    }

    private void refresh() {
        List<Recents.Item> items = Recents.load(this);
        recentList.removeAllViews();
        if (items.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            return;
        }
        emptyText.setVisibility(View.GONE);
        LayoutInflater inf = LayoutInflater.from(this);
        DateFormat df = DateFormat.getDateInstance(DateFormat.SHORT);
        for (final Recents.Item it : items) {
            View row = inf.inflate(R.layout.item_recent, recentList, false);
            TextView name = row.findViewById(R.id.itemName);
            TextView meta = row.findViewById(R.id.itemMeta);
            name.setText(it.name);
            meta.setText(df.format(new Date(it.ts)));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(Uri.parse(it.uri), it.name);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Recents.remove(MainActivity.this, it.uri);
                    refresh();
                    return true;
                }
            });
            recentList.addView(row);
        }
    }
}
