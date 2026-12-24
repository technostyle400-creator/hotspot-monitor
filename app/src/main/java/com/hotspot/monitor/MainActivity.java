package com.hotspot.monitor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private EditText nameEt, passEt;
    private Button startBtn, tabDevices, tabSites, tabApps;
    private TextView info, filterTv;
    private LinearLayout content;
    private RadioGroup modeRgView;
    private int tab; // 0 cihazlar, 1 siteler, 2 uygulamalar
    private String filterIp;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); h.postDelayed(this, 1500); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("hs", MODE_PRIVATE);
        if (!prefs.contains("pass")) prefs.edit().putString("pass", randomPass()).apply();

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });

        root.addView(label("Paylaşım yöntemi"));
        RadioGroup modeRg = new RadioGroup(this);
        RadioButton rbSystem = new RadioButton(this);
        rbSystem.setId(View.generateViewId());
        rbSystem.setText("Telefonun hotspot'u (önerilen)\nCihazlar ayar yapmadan internete girer");
        RadioButton rbP2p = new RadioButton(this);
        rbP2p.setId(View.generateViewId());
        rbP2p.setText("Wi-Fi Direct\nCihazlarda proxy ayarı gerekir");
        modeRg.addView(rbSystem);
        modeRg.addView(rbP2p);
        modeRg.check(isSystemMode() ? rbSystem.getId() : rbP2p.getId());
        modeRg.setOnCheckedChangeListener((g, id) ->
                prefs.edit().putString("mode", id == rbSystem.getId() ? "system" : "p2p").apply());
        root.addView(modeRg);
        modeRgView = modeRg;

        root.addView(label("Ağ adı"));
        nameEt = new EditText(this);
        nameEt.setSingleLine();
        nameEt.setText(prefs.getString("name", "Telefon"));
        root.addView(nameEt);
        root.addView(label("Şifre (en az 8 karakter)"));
        passEt = new EditText(this);
        passEt.setSingleLine();
        passEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        passEt.setText(prefs.getString("pass", ""));
        root.addView(passEt);

        CheckBox logCb = new CheckBox(this);
        logCb.setText("Geçen trafiği dosyaya kaydet (İndirilenler/HotspotMonitor)");
        logCb.setChecked(prefs.getBoolean("log", true));
        logCb.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("log", on).apply();
            if (HotspotService.running) { if (on) TrafficLog.start(this); else TrafficLog.stop(); }
        });
        root.addView(logCb);

        startBtn = new Button(this);
        startBtn.setOnClickListener(v -> toggle());
        root.addView(startBtn);

        info = new TextView(this);
        info.setTextSize(15);
        info.setTextIsSelectable(true);
        info.setPadding(dp(10), dp(10), dp(10), dp(10));
        info.setBackgroundColor(Color.rgb(232, 240, 254));
        root.addView(info);

        LinearLayout tabs = new LinearLayout(this);
        tabDevices = new Button(this);
        tabDevices.setText("Cihazlar");
        tabDevices.setOnClickListener(v -> { tab = 0; refresh(); });
        tabSites = new Button(this);
        tabSites.setText("Siteler");
        tabSites.setOnClickListener(v -> { tab = 1; refresh(); });
        tabApps = new Button(this);
        tabApps.setText("Uygulama");
        tabApps.setOnClickListener(v -> { tab = 2; refresh(); });
        Button more = new Button(this);
        more.setText("⋮");
        more.setOnClickListener(v -> menu());
        tabs.addView(tabDevices, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(tabSites, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(tabApps, new LinearLayout.LayoutParams(0, -2, 1));
        tabs.addView(more, new LinearLayout.LayoutParams(dp(56), -2));
        root.addView(tabs);

        filterTv = new TextView(this);
        filterTv.setTextColor(Color.rgb(25, 103, 210));
        filterTv.setPadding(0, dp(4), 0, dp(4));
        filterTv.setOnClickListener(v -> { filterIp = null; refresh(); });
        root.addView(filterTv);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content);

        setContentView(scroll);
        Updater.handleIntent(this, getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); Updater.handleIntent(this, i); }

    @Override protected void onResume() { super.onResume(); h.post(tick); Updater.check(this, false); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    // ---------- Başlat / durdur ----------

    private void toggle() {
        if (Updater.isBlocked()) { Updater.check(this, false); return; }
        if (HotspotService.running) {
            startService(new Intent(this, HotspotService.class).setAction(HotspotService.ACTION_STOP));
            h.postDelayed(this::refresh, 300);
            return;
        }
        String name = nameEt.getText().toString().replaceAll("[^A-Za-z0-9_-]", "");
        String pass = passEt.getText().toString();
        if (name.isEmpty()) name = "Telefon";
        if (pass.length() < 8 || pass.length() > 63) { toast("Şifre 8-63 karakter olmalı"); return; }
        prefs.edit().putString("name", name).putString("pass", pass).apply();

        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!isSystemMode()) {
            if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            else need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        List<String> missing = new ArrayList<>();
        for (String s : need) if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) missing.add(s);
        if (!missing.isEmpty()) { requestPermissions(missing.toArray(new String[0]), 1); return; }
        startHotspot();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        for (int i = 0; i < perms.length; i++) {
            boolean critical = perms[i].equals(Manifest.permission.NEARBY_WIFI_DEVICES)
                    || perms[i].equals(Manifest.permission.ACCESS_FINE_LOCATION);
            if (critical && res[i] != PackageManager.PERMISSION_GRANTED) {
                toast("Hotspot için bu izin gerekli");
                return;
            }
        }
        startHotspot();
    }

    private void startHotspot() {
        if (Build.VERSION.SDK_INT < 33 && !isSystemMode()) {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (!lm.isLocationEnabled()) toast("Android 12 ve altında Konum servisi açık olmalı");
        }
        Intent i = new Intent(this, HotspotService.class)
                .putExtra(HotspotService.EXTRA_NAME, prefs.getString("name", "Telefon"))
                .putExtra(HotspotService.EXTRA_PASS, prefs.getString("pass", ""))
                .putExtra(HotspotService.EXTRA_MODE, isSystemMode() ? "system" : "p2p");
        startForegroundService(i);
        h.postDelayed(this::refresh, 500);
    }

    // ---------- Ekranı yenile ----------

    private void refresh() {
        boolean on = HotspotService.running;
        startBtn.setText(on ? "HOTSPOT'U DURDUR" : "HOTSPOT'U BAŞLAT");
        nameEt.setEnabled(!on);
        passEt.setEnabled(!on);
        for (int k = 0; k < modeRgView.getChildCount(); k++) modeRgView.getChildAt(k).setEnabled(!on);
        if (on && HotspotService.needSettings) {
            HotspotService.needSettings = false;
            openTetherSettings();
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Durum: ").append(HotspotService.status);
        if (on && HotspotService.systemMode) {
            String ip = HotspotService.ownerIp;
            if (!HotspotService.ssid.isEmpty())
                sb.append("\n\nWi-Fi adı:  ").append(HotspotService.ssid).append("\nŞifre:  ").append(HotspotService.pass);
            else
                sb.append("\n\nWi-Fi adı ve şifre: telefonun hotspot ayarlarındaki gibi");
            if (HotspotService.rootActive) {
                sb.append("\n\n✅ Root: bağlı tüm cihazlar ve siteleri otomatik görünür. Cihazlarda ayar gerekmez.");
            } else if (HotspotService.status.startsWith("Açık")) {
                sb.append("\n\nCihazlar internete ayarsız girer. Sitelerinin burada görünmesi için cihazın Wi-Fi ayarında:")
                  .append("\n   Proxy: Manuel  •  Sunucu: ").append(ip).append("  •  Port: ").append(HotspotService.PORT)
                  .append("\n   veya Otomatik: http://").append(ip).append(':').append(HotspotService.PORT).append("/proxy.pac")
                  .append("\n(Telefon rootluysa bu ayar da gerekmez.)");
            }
        } else if (on && !HotspotService.ssid.isEmpty()) {
            String ip = HotspotService.ownerIp;
            sb.append("\n\nWi-Fi adı:  ").append(HotspotService.ssid)
              .append("\nŞifre:  ").append(HotspotService.pass)
              .append("\n\nBağlanan cihazda Wi-Fi ayarı → Proxy: Manuel")
              .append("\n   Sunucu: ").append(ip).append("   Port: ").append(HotspotService.PORT)
              .append("\nveya Proxy: Otomatik (PAC)")
              .append("\n   http://").append(ip).append(':').append(HotspotService.PORT).append("/proxy.pac");
            if (!HotspotService.p2pDevices.isEmpty()) {
                sb.append("\n\nWi-Fi Direct cihazları:");
                for (String d : HotspotService.p2pDevices) sb.append("\n • ").append(d);
            }
        }
        if (TrafficLog.isEnabled()) {
            sb.append("\n\n💾 Kayıt: Download/HotspotMonitor/")
              .append(TrafficLog.currentName != null ? TrafficLog.currentName : "…");
            if (TrafficLog.lastError != null) sb.append("\n⚠ Kayıt hatası: ").append(TrafficLog.lastError);
        }
        info.setText(sb);

        tabDevices.setTypeface(null, tab == 0 ? Typeface.BOLD : Typeface.NORMAL);
        tabSites.setTypeface(null, tab == 1 ? Typeface.BOLD : Typeface.NORMAL);
        tabApps.setTypeface(null, tab == 2 ? Typeface.BOLD : Typeface.NORMAL);
        filterTv.setVisibility(tab != 0 && filterIp != null ? View.VISIBLE : View.GONE);
        if (filterIp != null) filterTv.setText("Filtre: " + alias(filterIp) + "   ✕ (kaldırmak için dokun)");

        content.removeAllViews();
        if (tab == 1) showSites(); else if (tab == 2) showApps(); else showDevices();
    }

    private void showDevices() {
        List<Monitor.Client> list = new ArrayList<>(Monitor.clients.values());
        list.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
        if (list.isEmpty()) {
            content.addView(label("Henüz proxy kullanan cihaz yok.\nCihaz ağa bağlanıp proxy ayarını yapınca burada görünür."));
            return;
        }
        long now = System.currentTimeMillis();
        for (Monitor.Client c : list) {
            boolean active = c.active.get() > 0 || now - c.lastSeen < 60_000;
            TextView t = row();
            String apps = topApps(c, 4);
            t.setText((active ? "🟢 " : "⚪ ") + alias(c.ip) + "\n"
                    + (c.deviceInfo != null ? "📱 " + c.deviceInfo + "\n" : "")
                    + (c.mac != null ? "MAC " + c.mac + "\n" : "")
                    + c.ip + "  •  son: " + ago(now - c.lastSeen) + "\n"
                    + "↓ " + bytes(c.down.get()) + "   ↑ " + bytes(c.up.get())
                    + "   •  " + c.hosts.size() + " site  •  " + c.active.get() + " aktif bağlantı"
                    + (apps.isEmpty() ? "" : "\n🧩 " + apps));
            t.setOnClickListener(v -> deviceMenu(c.ip));
            t.setOnLongClickListener(v -> { rename(c.ip); return true; });
            content.addView(t);
        }
        content.addView(label("Dokun: siteler / uygulamalar  •  Basılı tut: isim ver"));
    }

    private void showSites() {
        List<Monitor.Visit> list = Monitor.visits(filterIp, 300);
        if (list.isEmpty()) { content.addView(label("Henüz site kaydı yok.")); return; }
        for (Monitor.Visit v : list) {
            TextView t = row();
            t.setText(timeFmt.format(new Date(v.time)) + "  " + alias(v.ip) + "\n"
                    + (v.kind.equals("HTTPS") ? "🔒 " : "🌐 ") + v.host + (v.count > 1 ? "   ×" + v.count : "")
                    + (v.app != null ? "\n🧩 " + v.app : ""));
            content.addView(t);
        }
    }

    private void showApps() {
        // uygulama adı -> {toplam istek, son kullanım, cihazlar}
        java.util.HashMap<String, long[]> stats = new java.util.HashMap<>();
        java.util.HashMap<String, java.util.TreeSet<String>> who = new java.util.HashMap<>();
        for (Monitor.Client c : Monitor.clients.values()) {
            if (filterIp != null && !c.ip.equals(filterIp)) continue;
            for (Monitor.AppStat a : c.apps.values()) {
                long[] st = stats.computeIfAbsent(a.name, k -> new long[2]);
                st[0] += a.count.get();
                st[1] = Math.max(st[1], a.lastSeen);
                who.computeIfAbsent(a.name, k -> new java.util.TreeSet<>()).add(alias(c.ip));
            }
        }
        if (stats.isEmpty()) {
            content.addView(label("Henüz tanınan uygulama yok.\nUygulamalar bağlandıkları sunuculardan tanınır."));
            return;
        }
        List<Map.Entry<String, long[]>> l = new ArrayList<>(stats.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]));
        long now = System.currentTimeMillis();
        for (Map.Entry<String, long[]> e : l) {
            boolean recent = now - e.getValue()[1] < 120_000;
            TextView t = row();
            t.setText((recent ? "🟢 " : "⚪ ") + e.getKey() + "   (" + e.getValue()[0] + " istek)\n"
                    + "son: " + ago(now - e.getValue()[1])
                    + (filterIp == null ? "  •  " + String.join(", ", who.get(e.getKey())) : ""));
            content.addView(t);
        }
        content.addView(label("🟢 = son 2 dakikada kullanıldı. Tahmin, bağlanılan sunuculara göre yapılır."));
    }

    private String topApps(Monitor.Client c, int n) {
        List<Monitor.AppStat> l = new ArrayList<>(c.apps.values());
        l.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, l.size()); i++) sb.append(i == 0 ? "" : ", ").append(l.get(i).name);
        if (l.size() > n) sb.append(" +").append(l.size() - n);
        return sb.toString();
    }

    private void deviceMenu(String ip) {
        new AlertDialog.Builder(this).setTitle(alias(ip))
                .setItems(new String[]{"Siteleri gör", "Uygulamaları gör", "İsim ver"}, (d, w) -> {
                    if (w == 2) { rename(ip); return; }
                    filterIp = ip;
                    tab = w == 0 ? 1 : 2;
                    refresh();
                }).show();
    }

    // ---------- Menü ----------

    private void menu() {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"Kayıt dosyasını aç", "Kayıt dosyasını paylaş", "Kayıtları dışa aktar (paylaş)",
                        "Ekrandaki kayıtları temizle", "En çok ziyaret edilenler", "Güncellemeleri kontrol et"}, (d, w) -> {
                    if (w == 0 || w == 1) logFile(w == 0);
                    else if (w == 2) export();
                    else if (w == 3) { Monitor.clear(); refresh(); }
                    else if (w == 4) topSites();
                    else Updater.check(this, true);
                }).show();
    }

    private boolean isSystemMode() { return "system".equals(prefs.getString("mode", "system")); }

    private void openTetherSettings() {
        toast("Mobil hotspot'u açın, sonra bu uygulamaya geri dönün");
        Intent[] tries = {
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings$TetherSettingsActivity"),
                new Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings$WifiTetherSettingsActivity"),
                new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
                new Intent(android.provider.Settings.ACTION_SETTINGS)
        };
        for (Intent i : tries) {
            try { startActivity(i); return; } catch (Exception ignored) {}
        }
    }

    private void logFile(boolean open) {
        android.net.Uri u = TrafficLog.currentUri;
        if (u == null) { toast("Kayıt dosyası yok. Hotspot açıkken ve kayıt seçiliyken oluşur."); return; }
        Intent i = open
                ? new Intent(Intent.ACTION_VIEW).setDataAndType(u, "text/csv")
                : new Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, u);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, open ? "Aç" : "Paylaş")); }
        catch (Exception e) { toast("Dosyayı açacak uygulama yok: Download/HotspotMonitor"); }
    }

    private void export() {
        StringBuilder sb = new StringBuilder("zaman,cihaz,ip,site,uygulama,tur,adet\n");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        for (Monitor.Visit v : Monitor.visits(null, Integer.MAX_VALUE))
            sb.append(f.format(new Date(v.time))).append(',').append(alias(v.ip)).append(',')
              .append(v.ip).append(',').append(v.host).append(',').append(v.app == null ? "" : v.app)
              .append(',').append(v.kind).append(',').append(v.count).append('\n');
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Hotspot site kayıtları")
                .putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(i, "Paylaş"));
    }

    private void topSites() {
        java.util.HashMap<String, Integer> totals = new java.util.HashMap<>();
        for (Monitor.Client c : Monitor.clients.values()) {
            if (filterIp != null && !c.ip.equals(filterIp)) continue;
            for (Map.Entry<String, java.util.concurrent.atomic.AtomicInteger> e : c.hosts.entrySet())
                totals.merge(e.getKey(), e.getValue().get(), Integer::sum);
        }
        List<Map.Entry<String, Integer>> l = new ArrayList<>(totals.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(40, l.size()); i++)
            sb.append(l.get(i).getValue()).append("  ").append(l.get(i).getKey()).append('\n');
        new AlertDialog.Builder(this).setTitle("En çok ziyaret edilenler")
                .setMessage(sb.length() == 0 ? "Kayıt yok" : sb).setPositiveButton("Tamam", null).show();
    }

    private void rename(String ip) {
        EditText et = new EditText(this);
        et.setText(prefs.getString("alias_" + ip, ""));
        new AlertDialog.Builder(this).setTitle(ip + " için isim").setView(et)
                .setPositiveButton("Kaydet", (d, w) -> {
                    prefs.edit().putString("alias_" + ip, et.getText().toString().trim()).apply();
                    refresh();
                }).setNegativeButton("İptal", null).show();
    }

    // ---------- Yardımcılar ----------

    private String alias(String ip) {
        String a = prefs.getString("alias_" + ip, "");
        return a.isEmpty() ? "Cihaz " + ip.substring(ip.lastIndexOf('.') + 1) : a;
    }

    private TextView row() {
        TextView t = new TextView(this);
        t.setTextSize(14);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        t.setBackgroundColor(Color.rgb(245, 245, 245));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.GRAY);
        t.setPadding(0, dp(8), 0, dp(2));
        t.setGravity(Gravity.START);
        return t;
    }

    private static String ago(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + " sn önce";
        if (s < 3600) return (s / 60) + " dk önce";
        return (s / 3600) + " sa önce";
    }

    private static String bytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }

    private static String randomPass() {
        String chars = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
