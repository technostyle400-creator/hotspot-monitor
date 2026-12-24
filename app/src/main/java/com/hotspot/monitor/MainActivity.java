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
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.LinearLayout;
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
    // Renk paleti (koyu tema)
    static final int BG = 0xFF0E1420, CARD = 0xFF1A2232, CARD2 = 0xFF222D40,
            PRIMARY = 0xFF6366F1, VIOLET = 0xFF8B5CF6, GREEN = 0xFF22C55E, RED = 0xFFEF4444,
            AMBER = 0xFFF59E0B, TXT = 0xFFECF0F6, SUB = 0xFF8A97AD, LINE = 0xFF2A3647;

    private SharedPreferences prefs;
    private EditText nameEt, passEt;
    private TextView startBtn, heroStatus, heroDetail, heroSpeed;
    private LinearLayout content, modeBox, setupBox;
    private final TextView[] tabBtns = new TextView[3];
    private int tab;
    private String filterIp;
    private boolean setupCollapsed;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); h.postDelayed(this, 1000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("hs", MODE_PRIVATE);
        if (!prefs.contains("pass")) prefs.edit().putString("pass", randomPass()).apply();
        Monitor.init(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        root.setPadding(p, p, p, dp(28));
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            root.setPadding(p + s.left, p + s.top, p + s.right, dp(28) + s.bottom);
            return WindowInsets.CONSUMED;
        });

        buildHeader(root);
        buildSetup(root);
        buildTabs(root);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content);

        setContentView(scroll);
        Updater.handleIntent(this, getIntent());
    }

    // ---------- Üst bölümler ----------

    private void buildHeader(LinearLayout root) {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{PRIMARY, VIOLET});
        g.setCornerRadius(dp(22));
        hero.setBackground(g);
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));

        TextView title = new TextView(this);
        title.setText("Hotspot Monitor");
        title.setTextColor(0xCCFFFFFF);
        title.setTextSize(13);
        title.setLetterSpacing(0.08f);
        hero.addView(title);

        heroStatus = new TextView(this);
        heroStatus.setTextColor(Color.WHITE);
        heroStatus.setTextSize(23);
        heroStatus.setTypeface(null, Typeface.BOLD);
        heroStatus.setPadding(0, dp(2), 0, 0);
        hero.addView(heroStatus);

        heroDetail = new TextView(this);
        heroDetail.setTextColor(0xEEFFFFFF);
        heroDetail.setTextSize(13);
        heroDetail.setTextIsSelectable(true);
        heroDetail.setPadding(0, dp(8), 0, 0);
        hero.addView(heroDetail);

        heroSpeed = new TextView(this);
        heroSpeed.setTextColor(Color.WHITE);
        heroSpeed.setTextSize(14);
        heroSpeed.setTypeface(null, Typeface.BOLD);
        heroSpeed.setPadding(0, dp(10), 0, 0);
        hero.addView(heroSpeed);

        root.addView(hero);
        spacer(root, 12);

        startBtn = new TextView(this);
        startBtn.setGravity(Gravity.CENTER);
        startBtn.setTextSize(16);
        startBtn.setTypeface(null, Typeface.BOLD);
        startBtn.setTextColor(Color.WHITE);
        startBtn.setPadding(0, dp(15), 0, dp(15));
        startBtn.setOnClickListener(v -> toggle());
        root.addView(startBtn);
        spacer(root, 12);
    }

    private void buildSetup(LinearLayout root) {
        // Başlık satırı (dokununca ayarları gizle/göster)
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setPadding(dp(4), dp(2), dp(4), dp(6));
        TextView h1 = new TextView(this);
        h1.setText("AYARLAR");
        h1.setTextColor(SUB);
        h1.setTextSize(12);
        h1.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        headerRow.addView(h1, lp);
        TextView chevron = new TextView(this);
        chevron.setTextColor(SUB);
        chevron.setTextSize(12);
        headerRow.addView(chevron);
        headerRow.setOnClickListener(v -> { setupCollapsed = !setupCollapsed; refresh(); });
        root.addView(headerRow);
        this.chevron = chevron;

        setupBox = new LinearLayout(this);
        setupBox.setOrientation(LinearLayout.VERTICAL);
        card(setupBox);

        // Mod seçimi: iki büyük seçilebilir kutu
        modeBox = new LinearLayout(this);
        modeBox.setOrientation(LinearLayout.VERTICAL);
        setupBox.addView(modeBox);
        rebuildModes();

        setupBox.addView(fieldLabel("Ağ adı"));
        nameEt = input(prefs.getString("name", "Telefon"), false);
        setupBox.addView(nameEt);
        setupBox.addView(fieldLabel("Şifre (en az 8 karakter)"));
        passEt = input(prefs.getString("pass", ""), true);
        setupBox.addView(passEt);

        TextView logRow = new TextView(this);
        styleToggleRow(logRow, "Geçen trafiği dosyaya kaydet", prefs.getBoolean("log", true));
        logRow.setOnClickListener(v -> {
            boolean on = !prefs.getBoolean("log", true);
            prefs.edit().putBoolean("log", on).apply();
            styleToggleRow(logRow, "Geçen trafiği dosyaya kaydet", on);
            if (HotspotService.running) { if (on) TrafficLog.start(this); else TrafficLog.stop(); }
        });
        setupBox.addView(logRow);

        TextView menuBtn = new TextView(this);
        menuBtn.setText("⋮  Diğer (kayıtlar, engeller, güncelleme)");
        menuBtn.setTextColor(PRIMARY);
        menuBtn.setTextSize(14);
        menuBtn.setPadding(dp(4), dp(12), dp(4), dp(2));
        menuBtn.setOnClickListener(v -> menu());
        setupBox.addView(menuBtn);

        root.addView(setupBox);
        spacer(root, 10);
    }

    private TextView chevron;

    private void rebuildModes() {
        modeBox.removeAllViews();
        boolean sys = isSystemMode();
        modeBox.addView(modeOption(true, "Telefonun hotspot'u", "Önerilen. Cihazlar ayar yapmadan girer.", sys));
        spacer(modeBox, 8);
        modeBox.addView(modeOption(false, "Wi-Fi Direct", "Cihazlarda proxy ayarı gerekir.", !sys));
        spacer(modeBox, 4);
    }

    private View modeOption(boolean system, String title, String sub, boolean selected) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(selected ? 0x332F6CF6 : CARD2);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(selected ? 2 : 1), selected ? PRIMARY : LINE);
        box.setBackground(g);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView t = new TextView(this);
        t.setText((selected ? "●  " : "○  ") + title);
        t.setTextColor(selected ? TXT : SUB);
        t.setTextSize(15);
        t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        box.addView(t);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(SUB);
        s.setTextSize(12);
        s.setPadding(dp(22), dp(2), 0, 0);
        box.addView(s);
        box.setEnabled(!HotspotService.running);
        box.setAlpha(HotspotService.running ? 0.5f : 1f);
        box.setOnClickListener(v -> {
            if (HotspotService.running) return;
            prefs.edit().putString("mode", system ? "system" : "p2p").apply();
            rebuildModes();
        });
        return box;
    }

    private void buildTabs(LinearLayout root) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(14));
        bar.setBackground(g);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] names = {"Cihazlar", "Siteler", "Uygulamalar"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(names[i]);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            t.setPadding(0, dp(10), 0, dp(10));
            t.setOnClickListener(v -> { tab = idx; filterIp = (idx == 0 ? null : filterIp); refresh(); });
            tabBtns[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        spacer(root, 2);
        root.addView(bar);
        spacer(root, 10);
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
            if (critical && res[i] != PackageManager.PERMISSION_GRANTED) { toast("Hotspot için bu izin gerekli"); return; }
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
        setupCollapsed = true;
        h.postDelayed(this::refresh, 500);
    }

    // ---------- Ekranı yenile ----------

    private void refresh() {
        boolean on = HotspotService.running;
        if (on && HotspotService.needSettings) { HotspotService.needSettings = false; openTetherSettings(); }

        // Hero
        heroStatus.setText(on ? HotspotService.status : "Kapalı");
        heroDetail.setText(heroDetailText(on));
        long dr = 0, ur = 0;
        for (Monitor.Client c : Monitor.clients.values()) { dr += c.downRate; ur += c.upRate; }
        heroSpeed.setText(on ? "↓ " + rate(dr) + "    ↑ " + rate(ur) : "");
        heroSpeed.setVisibility(on ? View.VISIBLE : View.GONE);

        // Başlat/Durdur düğmesi
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(on ? RED : GREEN);
        bg.setCornerRadius(dp(14));
        startBtn.setBackground(bg);
        startBtn.setText(on ? "■  HOTSPOT'U DURDUR" : "▶  HOTSPOT'U BAŞLAT");

        // Ayarlar katlama
        chevron.setText(setupCollapsed ? "Göster ▾" : "Gizle ▴");
        setupBox.setVisibility(setupCollapsed ? View.GONE : View.VISIBLE);
        nameEt.setEnabled(!on);
        passEt.setEnabled(!on);

        // Sekmeler
        for (int i = 0; i < 3; i++) {
            boolean sel = tab == i;
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(sel ? PRIMARY : Color.TRANSPARENT);
            tb.setCornerRadius(dp(11));
            tabBtns[i].setBackground(tb);
            tabBtns[i].setTextColor(sel ? Color.WHITE : SUB);
            tabBtns[i].setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
        }

        content.removeAllViews();
        if (filterIp != null && tab != 0) {
            TextView f = new TextView(this);
            f.setText("◂ " + alias(filterIp) + " filtresini kaldır");
            f.setTextColor(PRIMARY);
            f.setPadding(dp(4), dp(2), dp(4), dp(10));
            f.setOnClickListener(v -> { filterIp = null; refresh(); });
            content.addView(f);
        }
        if (tab == 1) showSites(); else if (tab == 2) showApps(); else showDevices();
    }

    private String heroDetailText(boolean on) {
        if (!on) return "Başlatmak için aşağıdaki düğmeye dokunun.";
        StringBuilder sb = new StringBuilder();
        String ip = HotspotService.ownerIp;
        if (HotspotService.systemMode) {
            if (!HotspotService.ssid.isEmpty())
                sb.append("Wi-Fi: ").append(HotspotService.ssid).append("   Şifre: ").append(HotspotService.pass);
            else sb.append("Wi-Fi adı/şifre: hotspot ayarlarındaki gibi");
            if (HotspotService.rootActive) sb.append("\n✅ Root: tüm cihazlar otomatik izleniyor.");
            else if (HotspotService.status.startsWith("Açık"))
                sb.append("\nSite takibi için cihaz Wi-Fi'ında proxy: ").append(ip).append(":").append(HotspotService.PORT);
        } else if (!HotspotService.ssid.isEmpty()) {
            sb.append("Wi-Fi: ").append(HotspotService.ssid).append("   Şifre: ").append(HotspotService.pass)
              .append("\nProxy: ").append(ip).append(":").append(HotspotService.PORT)
              .append("  (PAC: http://").append(ip).append(":").append(HotspotService.PORT).append("/proxy.pac)");
        }
        if (TrafficLog.isEnabled() && TrafficLog.currentName != null)
            sb.append("\n💾 ").append(TrafficLog.currentName);
        if (Monitor.panelPass() != null)
            sb.append("\n🔒 Uzaktan panel: http://").append(ip).append(":").append(HotspotService.PORT).append("/admin");
        return sb.toString();
    }

    // ---------- Cihazlar ----------

    private void showDevices() {
        List<Monitor.Client> list = new ArrayList<>(Monitor.clients.values());
        list.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
        if (list.isEmpty()) { content.addView(empty("Henüz bağlı cihaz yok.\nBir cihaz ağa bağlanınca burada görünür.")); return; }
        long now = System.currentTimeMillis();
        for (Monitor.Client c : list) {
            boolean active = c.active.get() > 0 || now - c.lastSeen < 60_000;
            boolean blocked = Monitor.isDeviceBlocked(c.ip);
            LinearLayout cardV = new LinearLayout(this);
            cardV.setOrientation(LinearLayout.HORIZONTAL);
            card(cardV);

            TextView dot = new TextView(this);
            dot.setText("●");
            dot.setTextColor(blocked ? RED : active ? GREEN : SUB);
            dot.setTextSize(14);
            dot.setPadding(0, dp(2), dp(10), 0);
            cardV.addView(dot);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(this);
            name.setText(alias(c.ip) + (blocked ? "   ⛔ ENGELLİ" : ""));
            name.setTextColor(blocked ? RED : TXT);
            name.setTextSize(16);
            name.setTypeface(null, Typeface.BOLD);
            col.addView(name);
            TextView meta = new TextView(this);
            meta.setTextColor(SUB);
            meta.setTextSize(12);
            StringBuilder m = new StringBuilder();
            if (c.deviceInfo != null) m.append("📱 ").append(c.deviceInfo).append("\n");
            m.append(c.ip);
            if (c.mac != null) m.append("  •  ").append(c.mac);
            m.append("  •  ").append(ago(now - c.lastSeen));
            meta.setText(m);
            col.addView(meta);
            TextView speed = new TextView(this);
            speed.setTextColor(active ? GREEN : SUB);
            speed.setTextSize(13);
            speed.setTypeface(null, Typeface.BOLD);
            speed.setText("↓ " + rate(c.downRate) + "   ↑ " + rate(c.upRate)
                    + "   Σ " + bytes(c.down.get() + c.up.get()));
            col.addView(speed);
            String apps = topApps(c, 3);
            if (!apps.isEmpty()) {
                TextView a = new TextView(this);
                a.setText("🧩 " + apps);
                a.setTextColor(0xFFB9C4D6);
                a.setTextSize(12);
                col.addView(a);
            }
            cardV.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

            TextView block = new TextView(this);
            pill(block, blocked ? "Aç" : "Engelle", blocked ? GREEN : RED);
            block.setOnClickListener(v -> {
                String key = c.mac != null ? c.mac : c.ip;
                Monitor.setDeviceBlocked(key, !blocked);
                refresh();
            });
            cardV.addView(block);

            cardV.setOnClickListener(v -> deviceMenu(c.ip));
            content.addView(cardV);
        }
    }

    // ---------- Siteler ----------

    private void showSites() {
        List<Monitor.Visit> list = Monitor.visits(filterIp, 300);
        if (list.isEmpty()) { content.addView(empty("Henüz site kaydı yok.")); return; }
        for (Monitor.Visit v : list) {
            boolean blocked = Monitor.isSiteBlocked(v.host);
            LinearLayout cardV = new LinearLayout(this);
            cardV.setOrientation(LinearLayout.HORIZONTAL);
            cardV.setGravity(Gravity.CENTER_VERTICAL);
            card(cardV);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView host = new TextView(this);
            host.setText((v.kind.equals("HTTPS") ? "🔒 " : "🌐 ") + v.host + (v.count > 1 ? "  ×" + v.count : ""));
            host.setTextColor(blocked ? RED : TXT);
            host.setTextSize(15);
            if (blocked) host.setPaintFlags(host.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            col.addView(host);
            TextView meta = new TextView(this);
            meta.setText(timeFmt.format(new Date(v.time)) + "  •  " + alias(v.ip) + (v.app != null ? "  •  🧩 " + v.app : ""));
            meta.setTextColor(SUB);
            meta.setTextSize(12);
            col.addView(meta);
            cardV.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

            TextView block = new TextView(this);
            pill(block, blocked ? "Aç" : "Engelle", blocked ? GREEN : RED);
            block.setOnClickListener(v2 -> { Monitor.setSiteBlocked(v.host, !blocked); refresh(); });
            cardV.addView(block);
            content.addView(cardV);
        }
    }

    // ---------- Uygulamalar ----------

    private void showApps() {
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
        if (stats.isEmpty()) { content.addView(empty("Henüz tanınan uygulama yok.")); return; }
        List<Map.Entry<String, long[]>> l = new ArrayList<>(stats.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]));
        long now = System.currentTimeMillis();
        for (Map.Entry<String, long[]> e : l) {
            boolean recent = now - e.getValue()[1] < 120_000;
            LinearLayout cardV = new LinearLayout(this);
            cardV.setOrientation(LinearLayout.VERTICAL);
            card(cardV);
            TextView t = new TextView(this);
            t.setText((recent ? "🟢 " : "⚪ ") + e.getKey());
            t.setTextColor(TXT);
            t.setTextSize(15);
            t.setTypeface(null, Typeface.BOLD);
            cardV.addView(t);
            TextView meta = new TextView(this);
            meta.setText(e.getValue()[0] + " istek  •  son: " + ago(now - e.getValue()[1])
                    + (filterIp == null ? "  •  " + String.join(", ", who.get(e.getKey())) : ""));
            meta.setTextColor(SUB);
            meta.setTextSize(12);
            cardV.addView(meta);
            content.addView(cardV);
        }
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
        Monitor.Client c = Monitor.clients.get(ip);
        boolean blocked = Monitor.isDeviceBlocked(ip);
        String[] items = {"Siteleri gör", "Uygulamaları gör", "İsim ver", blocked ? "İnternetini aç" : "İnternetini kes"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(alias(ip))
                .setItems(items, (d, w) -> {
                    if (w == 2) { rename(ip); return; }
                    if (w == 3) { Monitor.setDeviceBlocked(c != null && c.mac != null ? c.mac : ip, !blocked); refresh(); return; }
                    filterIp = ip; tab = w == 0 ? 1 : 2; refresh();
                }).show();
    }

    // ---------- Menü ----------

    private void menu() {
        String[] items = {"📱 Bu telefondaki uygulamalar", "Geçen HTTP içerikleri", "Yönetim panelini aç (web sunucusu)",
                "Panel şifresi (uzaktan erişim)", "Kayıt dosyasını aç", "Kayıt dosyasını paylaş", "Kayıtları dışa aktar (CSV)",
                "Engellenen siteler", "Site engelle (yaz)", "En çok ziyaret edilenler",
                "Ekrandaki kayıtları temizle", "Güncellemeleri kontrol et"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setItems(items, (d, w) -> {
            switch (w) {
                case 0: startActivity(new Intent(this, AppsActivity.class)); break;
                case 1: captureList(); break;
                case 2: openPanel(); break;
                case 3: setPanelPass(); break;
                case 4: case 5: logFile(w == 4); break;
                case 6: export(); break;
                case 7: blockedSitesDialog(); break;
                case 8: addBlockedSite(); break;
                case 9: topSites(); break;
                case 10: Monitor.clear(); refresh(); break;
                default: Updater.check(this, true);
            }
        }).show();
    }

    private void blockedSitesDialog() {
        List<String> sites = new ArrayList<>(Monitor.blockedSites);
        java.util.Collections.sort(sites);
        if (sites.isEmpty()) { toast("Engellenen site yok"); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Engellenen siteler (kaldırmak için dokun)")
                .setItems(sites.toArray(new String[0]), (d, w) -> {
                    Monitor.setSiteBlocked(sites.get(w), false);
                    toast(sites.get(w) + " açıldı");
                    refresh();
                }).setPositiveButton("Kapat", null).show();
    }

    private void addBlockedSite() {
        EditText et = input("", false);
        et.setHint("örn: youtube.com");
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Engellenecek site").setView(et)
                .setPositiveButton("Engelle", (d, w) -> {
                    String host = et.getText().toString().trim();
                    if (!host.isEmpty()) { Monitor.setSiteBlocked(host, true); refresh(); }
                }).setNegativeButton("İptal", null).show();
    }

    private void openPanel() {
        String url = "http://localhost:" + HotspotService.PORT + "/admin";
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (Exception e) { toast("Tarayıcıda açın: " + url); }
    }

    private void setPanelPass() {
        EditText et = input(prefs.getString("panelPass", ""), true);
        et.setHint("boş = uzaktan erişim kapalı");
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Panel şifresi")
                .setMessage("Şifre koyarsan başka cihazlardan http://" + HotspotService.ownerIp + ":"
                        + HotspotService.PORT + "/admin adresinden şifreyle girebilirsin. Telefonun kendisi her zaman şifresiz girer.\n"
                        + "Not: bağlantı şifresiz HTTP'dir, sadece yerel ağ için uygundur.")
                .setView(et)
                .setPositiveButton("Kaydet", (d, w) -> {
                    prefs.edit().putString("panelPass", et.getText().toString().trim()).apply();
                    toast(et.getText().toString().trim().isEmpty() ? "Uzaktan erişim kapatıldı" : "Panel şifresi kaydedildi");
                    refresh();
                }).setNegativeButton("İptal", null).show();
    }

    private void captureList() {
        List<Monitor.Capture> caps = Monitor.captures(200);
        if (caps.isEmpty()) {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setMessage("Şifresiz (HTTP) içerik yok.\nHTTPS trafiğinin içeriği şifrelidir, görünmez.")
                    .setPositiveButton("Tamam", null).show();
            return;
        }
        String[] labels = new String[caps.size()];
        for (int i = 0; i < caps.size(); i++) {
            Monitor.Capture c = caps.get(i);
            String u = c.url.length() > 60 ? c.url.substring(0, 60) + "…" : c.url;
            labels[i] = (c.status > 0 ? c.status + " " : "") + c.method + " " + u;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Geçen HTTP içerikleri")
                .setItems(labels, (d, w) -> captureDetail(caps.get(w))).show();
    }

    private void captureDetail(Monitor.Capture c) {
        String t = "▶ İSTEK\n" + c.method + " " + c.url + "\n\n" + c.reqHeaders
                + "\n\n" + (c.reqBody.isEmpty() ? "(gövde yok)" : c.reqBody)
                + (c.reqTrunc ? "\n…[kesildi, " + c.reqLen + " byte]" : "")
                + "\n\n◀ CEVAP (" + c.status + ")\n" + c.respHeaders
                + "\n\n" + (c.respBody.isEmpty() ? "(gövde yok)" : c.respBody)
                + (c.respTrunc ? "\n…[kesildi, " + c.respLen + " byte]" : "");
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(TXT);
        tv.setTextSize(12);
        tv.setTextIsSelectable(true);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        ScrollView sc = new ScrollView(this);
        sc.addView(tv);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setView(sc).setPositiveButton("Kapat", null).show();
    }

    private boolean isSystemMode() { return "system".equals(prefs.getString("mode", "system")); }

    private void openTetherSettings() {
        toast("Mobil hotspot'u açın, sonra geri dönün");
        Intent[] tries = {
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings$TetherSettingsActivity"),
                new Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
                new Intent().setClassName("com.android.settings", "com.android.settings.Settings$WifiTetherSettingsActivity"),
                new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
                new Intent(android.provider.Settings.ACTION_SETTINGS)
        };
        for (Intent i : tries) { try { startActivity(i); return; } catch (Exception ignored) {} }
    }

    private void logFile(boolean open) {
        android.net.Uri u = TrafficLog.currentUri;
        if (u == null) { toast("Kayıt dosyası yok. Hotspot açıkken ve kayıt seçiliyken oluşur."); return; }
        Intent i = open ? new Intent(Intent.ACTION_VIEW).setDataAndType(u, "text/csv")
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
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Hotspot site kayıtları")
                .putExtra(Intent.EXTRA_TEXT, sb.toString()), "Paylaş"));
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
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("En çok ziyaret edilenler")
                .setMessage(sb.length() == 0 ? "Kayıt yok" : sb).setPositiveButton("Tamam", null).show();
    }

    private void rename(String ip) {
        Monitor.Client c = Monitor.clients.get(ip);
        EditText et = input(prefs.getString("alias_" + ip, ""), false);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(ip + " için isim").setView(et)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String v = et.getText().toString().trim();
                    SharedPreferences.Editor ed = prefs.edit().putString("alias_" + ip, v);
                    if (c != null && c.mac != null) ed.putString("alias_mac_" + c.mac, v);
                    ed.apply();
                    refresh();
                }).setNegativeButton("İptal", null).show();
    }

    // ---------- Yardımcılar ----------

    private String alias(String ip) {
        String a = prefs.getString("alias_" + ip, "");
        if (a.isEmpty()) {
            Monitor.Client c = Monitor.clients.get(ip);
            if (c != null && c.mac != null) a = prefs.getString("alias_mac_" + c.mac, "");
        }
        return a.isEmpty() ? "Cihaz " + ip.substring(ip.lastIndexOf('.') + 1) : a;
    }

    private void card(LinearLayout v) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(16));
        v.setBackground(g);
        v.setPadding(dp(14), dp(13), dp(12), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(9);
        v.setLayoutParams(lp);
    }

    private void pill(TextView t, String text, int color) {
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(13);
        t.setTypeface(null, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x00000000);
        g.setStroke(dp(1), color);
        g.setCornerRadius(dp(10));
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.leftMargin = dp(8);
        t.setLayoutParams(lp);
    }

    private TextView empty(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(SUB);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(20), dp(40), dp(20), dp(40));
        return t;
    }

    private TextView fieldLabel(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(SUB);
        t.setTextSize(12);
        t.setPadding(dp(2), dp(10), 0, dp(4));
        return t;
    }

    private EditText input(String value, boolean password) {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setText(value);
        e.setTextColor(TXT);
        e.setHintTextColor(SUB);
        e.setTextSize(15);
        e.setPadding(dp(12), dp(12), dp(12), dp(12));
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD2);
        g.setCornerRadius(dp(10));
        e.setBackground(g);
        return e;
    }

    private void styleToggleRow(TextView t, String text, boolean on) {
        t.setText((on ? "☑  " : "☐  ") + text);
        t.setTextColor(on ? TXT : SUB);
        t.setTextSize(14);
        t.setPadding(dp(2), dp(14), 0, dp(4));
    }

    private void spacer(LinearLayout parent, int dpH) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(dpH)));
        parent.addView(v);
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

    private static String rate(long bps) {
        if (bps < 1024) return bps + " B/s";
        if (bps < 1024 * 1024) return String.format(Locale.US, "%.0f KB/s", bps / 1024.0);
        return String.format(Locale.US, "%.1f MB/s", bps / 1048576.0);
    }

    private static String randomPass() {
        String chars = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
