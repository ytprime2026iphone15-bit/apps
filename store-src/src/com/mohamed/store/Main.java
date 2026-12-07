package com.mohamed.store;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.File;
import java.util.*;

public class Main extends Activity {
  static boolean fg = false; static Main cur;
  static void poke() { final Main m = cur; if (m != null) m.runOnUiThread(new Runnable() { public void run() { m.load(false); } }); }
  static void fail(final String s) { final Main m = cur; if (m != null) m.runOnUiThread(new Runnable() { public void run() { m.banner(s, true); m.load(false); } }); }

  // ---- palette ----
  static final int BG = 0xFF0A0A0F, SURF = 0xFF15151F, SURF2 = 0xFF1F1F2C, LINE = 0xFF272735,
      TXT = 0xFFF4F4FA, SUB = 0xFF8C8CA6, MUTED = 0xFF5E5E76,
      GOLD = 0xFFE7C069, GOLD_D = 0xFFB98F2E, INK = 0xFF14140E,
      GREEN = 0xFF63D08B, AMBER = 0xFFF3C45C, RED = 0xFFEF7B7B;

  LinearLayout list, hero;
  TextView bn;
  JSONArray apps;
  Handler h = new Handler(Looper.getMainLooper());
  Map<String, String> busy = new HashMap<String, String>();

  int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

  Drawable shape(int fill, int radiusDp, int strokeCol) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(fill);
    g.setCornerRadius(dp(radiusDp));
    if (strokeCol != 0) g.setStroke(dp(1), strokeCol);
    return g;
  }
  Drawable shape(int fill, int radiusDp) { return shape(fill, radiusDp, 0); }

  Drawable press(Drawable content, int radiusDp) {
    GradientDrawable mask = new GradientDrawable();
    mask.setColor(0xFFFFFFFF);
    mask.setCornerRadius(dp(radiusDp));
    return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask);
  }

  Drawable heroBg() {
    GradientDrawable g = new GradientDrawable();
    g.setColors(new int[]{0xFF241D13, 0xFF16161F});
    g.setOrientation(GradientDrawable.Orientation.TL_BR);
    g.setCornerRadius(dp(22));
    g.setStroke(dp(1), 0x66E7C069);
    return g;
  }

  TextView tv(String t, float sz, int col) {
    TextView v = new TextView(this);
    v.setText(t); v.setTextSize(sz); v.setTextColor(col);
    v.setTextDirection(View.TEXT_DIRECTION_RTL);
    return v;
  }
  TextView medium(String t, float sz, int col) {
    TextView v = tv(t, sz, col);
    v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return v;
  }
  TextView pillButton(String t, boolean primary) {
    TextView v = medium(t, 13.5f, primary ? INK : TXT);
    v.setGravity(Gravity.CENTER);
    v.setPadding(dp(18), dp(9), dp(18), dp(9));
    v.setBackground(press(primary ? shape(GOLD, 100) : shape(0x00000000, 100, LINE), 100));
    v.setClickable(true);
    v.setFocusable(true);
    return v;
  }
  TextView badge(String t, int col) {
    TextView v = medium(t, 10.5f, col);
    v.setGravity(Gravity.CENTER);
    v.setPadding(dp(9), dp(3), dp(9), dp(3));
    int fill = (col & 0x00FFFFFF) | 0x1F000000;
    v.setBackground(shape(fill, 100));
    return v;
  }
  LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
  LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }
  LinearLayout.LayoutParams marg(LinearLayout.LayoutParams p, int l, int t, int r, int b) {
    p.setMargins(dp(l), dp(t), dp(r), dp(b));
    return p;
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b); cur = this;
    getWindow().setStatusBarColor(BG);
    getWindow().setNavigationBarColor(BG);
    getWindow().setBackgroundDrawable(new ColorDrawable(BG));

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(BG);
    root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

    // ---- header ----
    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setPadding(dp(20), dp(20), dp(20), dp(6));

    LinearLayout titles = new LinearLayout(this);
    titles.setOrientation(LinearLayout.VERTICAL);
    TextView t = medium("متجر التطبيقات", 22, TXT);
    titles.addView(t);
    TextView s = tv("تطبيقات سامر، بتتحدث لوحدها", 12, SUB);
    s.setPadding(0, dp(3), 0, 0);
    titles.addView(s);
    head.addView(titles, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

    TextView refresh = medium("تحديث", 12.5f, TXT);
    refresh.setGravity(Gravity.CENTER);
    refresh.setPadding(dp(14), dp(9), dp(14), dp(9));
    refresh.setBackground(press(shape(SURF2, 100, LINE), 100));
    refresh.setClickable(true);
    refresh.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { load(true); } });
    head.addView(refresh);
    root.addView(head);

    // ---- banner ----
    bn = medium("", 12.5f, 0xFF1A1206);
    bn.setGravity(Gravity.CENTER);
    bn.setVisibility(View.GONE);
    bn.setPadding(dp(14), dp(11), dp(14), dp(11));
    bn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { bn.setVisibility(View.GONE); } });
    root.addView(bn, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 16, 4, 16, 0));

    // ---- scrolling body ----
    ScrollView sv = new ScrollView(this);
    sv.setVerticalScrollBarEnabled(false);
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(16), dp(14), dp(16), dp(28));

    hero = new LinearLayout(this);
    hero.setOrientation(LinearLayout.VERTICAL);
    body.addView(hero, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, 0, 0));

    TextView section = medium("كل التطبيقات", 11.5f, MUTED);
    section.setLetterSpacing(0.08f);
    body.addView(section, marg(lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), 4, 22, 0, 10));

    list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    body.addView(list);

    TextView foot = tv("المتجر بيتحقق من التحديثات لوحده كل ٦ ساعات", 11, MUTED);
    foot.setGravity(Gravity.CENTER);
    body.addView(foot, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 22, 0, 0));

    sv.addView(body);
    root.addView(sv, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    setContentView(root);

    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    Core.schedule(this);
  }

  void banner(String m, boolean error) {
    bn.setText(m);
    bn.setBackground(shape(error ? 0xFFFFD9D9 : 0xFFFFE9B8, 14));
    bn.setVisibility(View.VISIBLE);
  }

  @Override protected void onResume() { super.onResume(); fg = true; cur = this; load(true); }
  @Override protected void onPause() { super.onPause(); fg = false; }
  boolean canInstall() { return getPackageManager().canRequestPackageInstalls(); }

  void load(final boolean net) {
    if (!net && apps != null) { render(); return; }
    if (apps == null) {
      list.removeAllViews();
      LinearLayout w = new LinearLayout(this);
      w.setOrientation(LinearLayout.VERTICAL);
      w.setGravity(Gravity.CENTER);
      w.setPadding(0, dp(40), 0, 0);
      ProgressBar sp = new ProgressBar(this);
      sp.setIndeterminateTintList(ColorStateList.valueOf(GOLD));
      w.addView(sp, lp(dp(30), dp(30)));
      TextView x = tv("جاري تحميل القائمة…", 14, SUB);
      x.setGravity(Gravity.CENTER);
      w.addView(x, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 14, 0, 0));
      list.addView(w);
    }
    new Thread(new Runnable() { public void run() {
      try { final JSONArray a = Core.apps(); runOnUiThread(new Runnable() { public void run() { apps = a; render(); } }); }
      catch (final Throwable e) { runOnUiThread(new Runnable() { public void run() {
        if (apps == null) {
          list.removeAllViews();
          LinearLayout w = new LinearLayout(Main.this);
          w.setOrientation(LinearLayout.VERTICAL);
          w.setBackground(shape(SURF, 20, LINE));
          w.setPadding(dp(18), dp(20), dp(18), dp(20));
          w.addView(medium("تعذر تحميل القائمة", 15, TXT));
          TextView x = tv("اتأكد من الإنترنت وجرّب زر التحديث. (" + e.getMessage() + ")", 12.5f, SUB);
          x.setPadding(0, dp(6), 0, 0);
          w.addView(x);
          list.addView(w);
        } else banner("تعذر تحديث القائمة: " + e.getMessage(), true);
      } }); }
    } }).start();
  }

  boolean selfTried = false;
  void selfUpdate() {
    try {
      if (selfTried || apps == null || !canInstall()) return;
      for (int i = 0; i < apps.length(); i++) {
        final JSONObject a = apps.getJSONObject(i);
        if (!a.getString("id").equals(getPackageName()) || a.getInt("versionCode") <= Core.installedVC(this, getPackageName())) continue;
        selfTried = true;
        banner("فيه تحديث للمتجر نفسه، جاري تحميله. اضغط تأكيد لما أندرويد يسأل", false);
        new Thread(new Runnable() { public void run() {
          try { Core.install(Main.this, Core.download(Main.this, a, null), getPackageName(), "متجر التطبيقات"); }
          catch (final Throwable e) { runOnUiThread(new Runnable() { public void run() { banner("فشل تحديث المتجر: " + e.getMessage(), true); } }); }
        } }).start();
      }
    } catch (Throwable e) {}
  }

  void render() {
    selfUpdate();
    hero.removeAllViews();
    list.removeAllViews();
    if (apps == null) return;

    int total = 0, installed = 0, updates = 0;
    for (int i = 0; i < apps.length(); i++) {
      try {
        JSONObject a = apps.getJSONObject(i);
        int have = Core.installedVC(this, a.getString("id"));
        total++;
        if (have >= 0) installed++;
        if (have >= 0 && have < a.getInt("versionCode")) updates++;
      } catch (Throwable e) {}
    }

    // ---- status card ----
    hero.setBackground(heroBg());
    hero.setPadding(dp(18), dp(16), dp(18), dp(16));

    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    View dot = new View(this);
    dot.setBackground(shape(updates > 0 ? AMBER : GREEN, 100));
    row.addView(dot, marg(lp(dp(8), dp(8)), 0, 0, 8, 0));
    row.addView(medium(updates > 0 ? (updates == 1 ? "فيه تحديث متاح" : "فيه " + updates + " تحديثات متاحة") : "كل التطبيقات محدثة", 16, TXT),
        lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    hero.addView(row);

    String sub = total + (total == 1 ? " تطبيق" : " تطبيقات") + " في المتجر";
    if (installed > 0) sub += " • " + installed + " مثبت عندك";
    TextView st = tv(sub, 12, SUB);
    st.setPadding(0, dp(6), 0, 0);
    hero.addView(st);

    if (updates > 0) {
      TextView all = pillButton("تحديث الكل", true);
      all.setPadding(dp(18), dp(12), dp(18), dp(12));
      all.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { updateAll(); } });
      hero.addView(all, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 14, 0, 0));
    }

    if (!canInstall()) list.addView(permCard());

    for (int i = 0; i < apps.length(); i++) {
      try { list.addView(card(apps.getJSONObject(i))); }
      catch (Throwable e) { list.addView(tv("خطأ في القائمة: " + e.getMessage(), 13, RED)); }
    }
  }

  View permCard() {
    LinearLayout c = new LinearLayout(this);
    c.setOrientation(LinearLayout.VERTICAL);
    c.setBackground(shape(0x22EF7B7B, 20, 0x55EF7B7B));
    c.setPadding(dp(16), dp(14), dp(16), dp(14));
    c.addView(medium("المتجر محتاج إذن التثبيت", 14.5f, TXT));
    TextView d = tv("أندرويد بيسمح مرة واحدة بس: فعّل \"السماح من هذا المصدر\" وارجع للمتجر.", 12, SUB);
    d.setPadding(0, dp(5), 0, dp(10));
    c.addView(d);
    TextView b = pillButton("فتح الإعدادات", true);
    b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
    } });
    c.addView(b, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    c.setLayoutParams(marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, 0, 10));
    return c;
  }

  String emojiFor(String pkg) {
    if (pkg.contains("salah")) return "🕌";
    if (pkg.contains("router")) return "📶";
    if (pkg.contains("store")) return "🛍";
    if (pkg.contains("music")) return "🎵";
    if (pkg.contains("tracker")) return "📈";
    if (pkg.contains("ricoh") || pkg.contains("print")) return "🖨";
    return "📦";
  }
  int[] colorsFor(String pkg) {
    if (pkg.contains("salah")) return new int[]{0xFF3C8161, 0xFF1E4634};
    if (pkg.contains("router")) return new int[]{0xFF3F74AC, 0xFF223F5E};
    if (pkg.contains("store")) return new int[]{GOLD, GOLD_D};
    if (pkg.contains("music")) return new int[]{0xFF8E5BB5, 0xFF4B2E63};
    if (pkg.contains("tracker")) return new int[]{0xFFB5763F, 0xFF5E3A1E};
    return new int[]{0xFF4E4E6B, 0xFF2B2B3D};
  }

  View card(final JSONObject a) throws Exception {
    final String pkg = a.getString("id"), name = a.optString("name", pkg);
    final int have = Core.installedVC(this, pkg), vc = a.getInt("versionCode");
    final boolean needs = have < vc;

    LinearLayout c = new LinearLayout(this);
    c.setOrientation(LinearLayout.VERTICAL);
    c.setBackground(press(shape(SURF, 20, LINE), 20));
    c.setPadding(dp(15), dp(14), dp(15), dp(14));

    // row: icon + name/desc
    LinearLayout top = new LinearLayout(this);
    top.setOrientation(LinearLayout.HORIZONTAL);
    top.setGravity(Gravity.CENTER_VERTICAL);

    TextView av = tv(emojiFor(pkg), 21, 0xFFFFFFFF);
    av.setGravity(Gravity.CENTER);
    GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colorsFor(pkg));
    g.setCornerRadius(dp(16));
    av.setBackground(g);
    top.addView(av, lp(dp(48), dp(48)));

    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    col.addView(medium(name, 16.5f, TXT));
    String d = a.optString("desc", "");
    if (d.length() > 0) {
      TextView x = tv(d, 12, SUB);
      x.setMaxLines(2);
      x.setEllipsize(TextUtils.TruncateAt.END);
      x.setPadding(0, dp(3), 0, 0);
      col.addView(x);
    }
    top.addView(col, marg(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 12, 0, 0, 0));
    c.addView(top);

    // new-version note
    String n = a.optString("notes", "");
    if (n.length() > 0 && needs) {
      TextView x = tv("الجديد: " + n, 11.5f, 0xFFC6C6D8);
      x.setMaxLines(2);
      x.setEllipsize(TextUtils.TruncateAt.END);
      x.setPadding(0, dp(9), 0, 0);
      c.addView(x);
    }

    // row: status + version + action
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(0, dp(12), 0, 0);

    String label, ver; int col2;
    if (have < 0) { label = "غير مثبت"; col2 = SUB; ver = "الإصدار " + a.optString("versionName") + " • " + sz(a.optLong("size")); }
    else if (needs) { label = "تحديث متاح"; col2 = AMBER; ver = Core.installedVN(this, pkg) + " ← " + a.optString("versionName") + " • " + sz(a.optLong("size")); }
    else { label = "مثبت"; col2 = GREEN; ver = Core.installedVN(this, pkg) + " • " + sz(a.optLong("size")); }

    row.addView(badge(label, col2));
    TextView vt = tv(ver, 11, MUTED);
    vt.setSingleLine(true);
    vt.setEllipsize(TextUtils.TruncateAt.END);
    row.addView(vt, marg(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 8, 0, 8, 0));

    final TextView b;
    if (busy.containsKey(pkg)) { b = pillButton(busy.get(pkg), false); b.setEnabled(false); b.setAlpha(0.6f); }
    else if (have < 0) b = pillButton("تثبيت", true);
    else if (needs) b = pillButton("تحديث", true);
    else if (pkg.equals(getPackageName())) { b = pillButton("الحالي", false); b.setEnabled(false); b.setAlpha(0.5f); }
    else if (getPackageManager().getLaunchIntentForPackage(pkg) != null) b = pillButton("فتح", false);
    else { b = pillButton("مثبت", false); b.setEnabled(false); b.setAlpha(0.5f); }
    row.addView(b);
    c.addView(row);

    if (have >= 0 && needs) {
      TextView x = tv(Core.canSilent(this, pkg) ? "التحديث بيتم لوحده (أندرويد ١٢+)" : "أندرويد هيطلب تأكيدك", 10.5f, MUTED);
      x.setPadding(0, dp(7), 0, 0);
      c.addView(x);
    }

    final ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    pb.setMax(100);
    pb.setProgressTintList(ColorStateList.valueOf(GOLD));
    pb.setProgressBackgroundTintList(ColorStateList.valueOf(SURF2));
    pb.setVisibility(View.GONE);
    c.addView(pb, marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)), 0, 12, 0, 0));

    final TextView msg = tv("", 11.5f, AMBER);
    msg.setVisibility(View.GONE);
    c.addView(msg);

    final boolean canOpen = have >= 0 && !needs && !pkg.equals(getPackageName());
    b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
      if (!needs) {
        if (canOpen) { Intent li = getPackageManager().getLaunchIntentForPackage(pkg); if (li != null) startActivity(li); }
        return;
      }
      go(a, b, pb, msg);
    } });

    c.setLayoutParams(marg(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, 0, 10));
    return c;
  }

  String sz(long b) { return b > 1048576 ? String.format(Locale.US, "%.1f", b / 1048576.0) + " ميجا" : (b / 1024) + " كيلو"; }

  void go(final JSONObject a, final TextView b, final ProgressBar pb, final TextView msg) {
    final String pkg = a.optString("id");
    if (!canInstall()) { banner("اسمح للمتجر بالتثبيت الأول (من الكارت الأحمر فوق)", true); render(); return; }
    busy.put(pkg, "جاري التحميل…");
    b.setEnabled(false); b.setText("جاري التحميل…"); b.setAlpha(0.6f);
    pb.setVisibility(View.VISIBLE);
    new Thread(new Runnable() { public void run() {
      try {
        File f = Core.download(Main.this, a, new Core.Prog() { public void on(final int p) { runOnUiThread(new Runnable() { public void run() { pb.setProgress(p); } }); } });
        runOnUiThread(new Runnable() { public void run() { b.setText("جاري التثبيت…"); pb.setVisibility(View.GONE); } });
        Core.install(Main.this, f, pkg, a.optString("name", pkg));
      } catch (final Throwable e) {
        runOnUiThread(new Runnable() { public void run() { busy.remove(pkg); pb.setVisibility(View.GONE); banner("فشل: " + e.getMessage(), true); render(); } });
        return;
      }
      h.postDelayed(new Runnable() { public void run() { busy.remove(pkg); render(); } }, 25000);
    } }).start();
  }

  void updateAll() {
    if (apps == null) return;
    if (!canInstall()) { banner("اسمح للمتجر بالتثبيت الأول", true); return; }
    banner("بدأ تحديث كل التطبيقات اللي لها تحديث…", false);
    new Thread(new Runnable() { public void run() {
      try {
        for (int i = 0; i < apps.length(); i++) {
          JSONObject a = apps.getJSONObject(i); String pkg = a.getString("id");
          if (pkg.equals(getPackageName())) continue;
          int have = Core.installedVC(Main.this, pkg);
          if (have < 0 || a.getInt("versionCode") <= have) continue;
          try { Core.install(Main.this, Core.download(Main.this, a, null), pkg, a.optString("name", pkg)); Thread.sleep(2500); }
          catch (Throwable e) { fail(a.optString("name", pkg) + ": " + e.getMessage()); }
        }
      } catch (Throwable e) {}
    } }).start();
  }
}
