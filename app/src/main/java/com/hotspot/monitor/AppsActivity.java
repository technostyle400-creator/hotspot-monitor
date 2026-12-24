package com.hotspot.monitor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Bu telefona yüklü tüm uygulamaları ve cihaz bilgisini gösterir. */
public class AppsActivity extends Activity {
    static final int BG = MainActivity.BG, CARD = MainActivity.CARD, CARD2 = MainActivity.CARD2,
            TXT = MainActivity.TXT, SUB = MainActivity.SUB, PRIMARY = MainActivity.PRIMARY,
            GREEN = MainActivity.GREEN, RED = MainActivity.RED;

    static final class App {
        String label, pkg, ver;
        long first, last;
        boolean system, enabled, launchable;
        Drawable icon;
    }

    private final List<App> all = new ArrayList<>();
    private final SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
    private LinearLayout list;
    private TextView header;
    private EditText search;
    private boolean includeSystem;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout rootCol = new LinearLayout(this);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        rootCol.setBackgroundColor(BG);

        header = new TextView(this);
        header.setTextColor(TXT);
        header.setTextSize(13);
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        header.setText(deviceInfo() + "\nUygulamalar yükleniyor…");
        rootCol.addView(header);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setPadding(dp(12), 0, dp(12), dp(8));
        search = new EditText(this);
        search.setHint("Uygulama ara…");
        search.setSingleLine();
        search.setTextColor(TXT);
        search.setHintTextColor(SUB);
        search.setTextSize(14);
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(CARD2);
        sg.setCornerRadius(dp(10));
        search.setBackground(sg);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable s) { render(); }
        });
        controls.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        TextView sysBtn = new TextView(this);
        sysBtn.setOnClickListener(v -> { includeSystem = !includeSystem; styleSys(sysBtn); render(); });
        styleSys(sysBtn);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = dp(8);
        controls.addView(sysBtn, sp);
        rootCol.addView(controls);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), 0, dp(12), dp(24));
        scroll.addView(list);
        rootCol.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        rootCol.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(s.left, s.top, s.right, 0);
            return WindowInsets.CONSUMED;
        });
        setContentView(rootCol);

        loadApps();
    }

    private void styleSys(TextView t) {
        t.setText(includeSystem ? "Sistem: açık" : "Sistem: kapalı");
        t.setTextColor(includeSystem ? GREEN : SUB);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(11), dp(12), dp(11));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD2);
        g.setCornerRadius(dp(10));
        t.setBackground(g);
    }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<PackageInfo> pkgs = pm.getInstalledPackages(0);
            List<App> loaded = new ArrayList<>();
            for (PackageInfo pi : pkgs) {
                try {
                    ApplicationInfo ai = pi.applicationInfo;
                    if (ai == null) continue;
                    App a = new App();
                    a.pkg = pi.packageName;
                    a.label = String.valueOf(pm.getApplicationLabel(ai));
                    a.ver = pi.versionName != null ? pi.versionName : "?";
                    a.first = pi.firstInstallTime;
                    a.last = pi.lastUpdateTime;
                    a.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    a.enabled = ai.enabled;
                    a.launchable = pm.getLaunchIntentForPackage(pi.packageName) != null;
                    a.icon = ai.loadIcon(pm);
                    loaded.add(a);
                } catch (Exception ignored) {}
            }
            loaded.sort((x, y) -> x.label.compareToIgnoreCase(y.label));
            all.clear();
            all.addAll(loaded);
            h.post(this::render);
        }).start();
    }

    private void render() {
        String q = search.getText().toString().toLowerCase().trim();
        List<App> show = new ArrayList<>();
        int user = 0, sys = 0;
        for (App a : all) {
            if (a.system) sys++; else user++;
            if (!includeSystem && a.system) continue;
            if (!q.isEmpty() && !a.label.toLowerCase().contains(q) && !a.pkg.toLowerCase().contains(q)) continue;
            show.add(a);
        }
        header.setText(deviceInfo() + "\nToplam " + all.size() + " uygulama  •  " + user + " kullanıcı, " + sys
                + " sistem  •  gösterilen: " + show.size());

        list.removeAllViews();
        for (App a : show) list.addView(row(a));
    }

    private View row(App a) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(14));
        r.setBackground(g);
        r.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);

        ImageView icon = new ImageView(this);
        if (a.icon != null) icon.setImageDrawable(a.icon);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(44), dp(44));
        il.rightMargin = dp(12);
        r.addView(icon, il);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(a.label + (a.enabled ? "" : "  (devre dışı)"));
        name.setTextColor(a.enabled ? TXT : SUB);
        name.setTextSize(15);
        name.setTypeface(null, Typeface.BOLD);
        col.addView(name);
        TextView meta = new TextView(this);
        meta.setText(a.pkg + "\nv" + a.ver + "  •  " + (a.system ? "sistem" : "kullanıcı")
                + "  •  kurulum " + df.format(new Date(a.first))
                + (a.last != a.first ? "  •  güncelleme " + df.format(new Date(a.last)) : ""));
        meta.setTextColor(SUB);
        meta.setTextSize(12);
        col.addView(meta);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        r.setOnClickListener(v -> appMenu(a));
        return r;
    }

    private void appMenu(App a) {
        List<String> items = new ArrayList<>();
        if (a.launchable) items.add("Aç");
        items.add("Uygulama bilgisi (ayarlar)");
        items.add("Play Store'da aç");
        if (!a.system) items.add("Kaldır");
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(a.label).setItems(items.toArray(new String[0]), (d, w) -> {
                    String it = items.get(w);
                    try {
                        switch (it) {
                            case "Aç":
                                startActivity(getPackageManager().getLaunchIntentForPackage(a.pkg)); break;
                            case "Uygulama bilgisi (ayarlar)":
                                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:" + a.pkg))); break;
                            case "Play Store'da aç":
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + a.pkg))); break;
                            case "Kaldır":
                                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); break;
                        }
                    } catch (Exception e) { toast("Yapılamadı: " + e.getMessage()); }
                }).setNegativeButton("Kapat", null).show();
    }

    private String deviceInfo() {
        long[] st = storage();
        return "📱 " + Build.MANUFACTURER + " " + Build.MODEL
                + "  •  Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\n💾 Depolama: " + gb(st[0] - st[1]) + " dolu / " + gb(st[0]) + " toplam";
    }

    private long[] storage() {
        try {
            android.os.StatFs s = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            long total = s.getBlockCountLong() * s.getBlockSizeLong();
            long free = s.getAvailableBlocksLong() * s.getBlockSizeLong();
            return new long[]{total, free};
        } catch (Exception e) { return new long[]{0, 0}; }
    }

    private static String gb(long b) {
        if (b <= 0) return "?";
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.0f MB", b / 1048576.0);
        return String.format(Locale.US, "%.1f GB", b / 1073741824.0);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
