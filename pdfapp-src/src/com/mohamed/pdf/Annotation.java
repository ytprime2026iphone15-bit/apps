package com.mohamed.pdf;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One mark on a page. All coordinates are normalised to the visible page (0..1). */
public class Annotation {
    public static final int INK = 0;
    public static final int MARK = 1;
    public static final int TEXT = 2;

    public int type;
    public int color;
    /** stroke width as a fraction of the page width */
    public float width;
    /** flattened normalised x,y pairs */
    public float[] pts;
    /** TEXT only */
    public String text;
    /** TEXT only: font size as a fraction of the page height */
    public float textSize;
    /** TEXT only: top-left corner, normalised */
    public float x, y;

    public static Annotation stroke(int type, int color, float width, List<float[]> points) {
        Annotation a = new Annotation();
        a.type = type;
        a.color = color;
        a.width = width;
        a.pts = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            float[] p = points.get(i);
            a.pts[i * 2] = p[0];
            a.pts[i * 2 + 1] = p[1];
        }
        return a;
    }

    public static Annotation text(int color, float x, float y, float size, String text) {
        Annotation a = new Annotation();
        a.type = TEXT;
        a.color = color;
        a.x = x;
        a.y = y;
        a.textSize = size;
        a.text = text;
        a.pts = new float[0];
        return a;
    }

    public boolean isEmpty() {
        if (type == TEXT) return text == null || text.trim().isEmpty();
        return pts == null || pts.length < 4;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("t", type);
        o.put("c", color);
        o.put("w", width);
        if (type == TEXT) {
            o.put("s", text);
            o.put("z", textSize);
            o.put("x", x);
            o.put("y", y);
        } else {
            JSONArray arr = new JSONArray();
            for (float f : pts) arr.put((double) f);
            o.put("p", arr);
        }
        return o;
    }

    public static Annotation fromJson(JSONObject o) {
        Annotation a = new Annotation();
        a.type = o.optInt("t", INK);
        a.color = o.optInt("c", 0xFF101828);
        a.width = (float) o.optDouble("w", 0.0035);
        if (a.type == TEXT) {
            a.text = o.optString("s", "");
            a.textSize = (float) o.optDouble("z", 0.022);
            a.x = (float) o.optDouble("x", 0);
            a.y = (float) o.optDouble("y", 0);
            a.pts = new float[0];
        } else {
            JSONArray arr = o.optJSONArray("p");
            if (arr == null) arr = new JSONArray();
            a.pts = new float[arr.length()];
            for (int i = 0; i < arr.length(); i++) a.pts[i] = (float) arr.optDouble(i, 0);
        }
        return a;
    }

    public static String listToJson(List<Annotation> list) {
        JSONArray arr = new JSONArray();
        for (Annotation a : list) {
            try {
                arr.put(a.toJson());
            } catch (JSONException ignored) {
            }
        }
        return arr.toString();
    }

    public static List<Annotation> listFromJson(String s) {
        List<Annotation> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(fromJson(o));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }
}
