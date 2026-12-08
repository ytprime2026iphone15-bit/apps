package com.mohamed.pdf;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Recently opened documents, kept in SharedPreferences. */
public class Recents {
    private static final String PREF = "recents";
    private static final String KEY = "list";
    private static final int MAX = 12;

    public static class Item {
        public String uri;
        public String name;
        public long ts;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.uri = o.optString("u", "");
                it.name = o.optString("n", "");
                it.ts = o.optLong("t", 0);
                if (!it.uri.isEmpty()) out.add(it);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void add(Context c, String uri, String name) {
        List<Item> items = load(c);
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).uri.equals(uri)) items.remove(i);
        }
        Item it = new Item();
        it.uri = uri;
        it.name = name;
        it.ts = System.currentTimeMillis();
        items.add(0, it);
        while (items.size() > MAX) items.remove(items.size() - 1);
        save(c, items);
    }

    public static void remove(Context c, String uri) {
        List<Item> items = load(c);
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).uri.equals(uri)) items.remove(i);
        }
        save(c, items);
    }

    private static void save(Context c, List<Item> items) {
        JSONArray arr = new JSONArray();
        for (Item it : items) {
            try {
                JSONObject o = new JSONObject();
                o.put("u", it.uri);
                o.put("n", it.name);
                o.put("t", it.ts);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        prefs(c).edit().putString(KEY, arr.toString()).apply();
    }
}
