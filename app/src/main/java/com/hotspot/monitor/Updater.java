package com.hotspot.monitor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * GitHub'daki version.json dosyasını okur. Yeni sürüm varsa (force=true ise kapatılamayan)
 * bir pencere gösterir, APK'yı indirip yükler.
 */
public final class Updater {
    private Updater() {}

    public static final String OWNER = "technostyle400-creator";
    public static final String REPO = "hotspot-monitor";
    private static final String VERSION_URL =
            "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/main/version.json";
    public static final String ACTION_INSTALL = "com.hotspot.monitor.INSTALL_STATUS";

    private static volatile JSONObject pending;   // bekleyen güncelleme
    private static volatile boolean forced;
    private static volatile boolean busy;
    private static volatile long lastCheck;
    private static AlertDialog shown;

    /** Zorunlu güncelleme bekliyorsa true: uygulama kullanılamaz. */
    public static boolean isBlocked() { return pending != null && forced; }

    public static void check(Activity a, boolean manual) {
        if (pending != null) { show(a); return; }
        if (!manual && System.currentTimeMillis() - lastCheck < 10 * 60_000) return;
        lastCheck = System.currentTimeMillis();
        new Thread(() -> {
            try {
                JSONObject j = new JSONObject(new String(get(VERSION_URL + "?t=" + System.currentTimeMillis()),
                        StandardCharsets.UTF_8));
                long local = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode();
                int remote = j.getInt("versionCode");
                if (remote > local) {
                    forced = j.optBoolean("force", false) || local < j.optInt("minVersionCode", 0);
                    pending = j;
                    a.runOnUiThread(() -> show(a));
                } else if (manual) {
                    toast(a, "Uygulama güncel (sürüm " + local + ")");
                }
            } catch (Exception e) {
                lastCheck = 0;
                if (manual) toast(a, "Güncelleme kontrol edilemedi: " + e.getMessage());
            }
        }).start();
    }

    private static void show(Activity a) {
        JSONObject j = pending;
        if (j == null || busy || a.isFinishing()) return;
        if (shown != null && shown.isShowing()) return;
        String msg = "Yeni sürüm: " + j.optString("versionName", String.valueOf(j.optInt("versionCode")));
        String notes = j.optString("notes", "");
        if (!notes.isEmpty()) msg += "\n\n" + notes;
        if (forced) msg += "\n\nBu güncelleme zorunludur. Güncellemeden uygulama kullanılamaz.";
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle(forced ? "Güncelleme gerekli" : "Yeni sürüm var")
                .setMessage(msg)
                .setCancelable(!forced)
                .setPositiveButton("Güncelle", (d, w) -> install(a, j.optString("apkUrl")));
        if (forced) {
            b.setNegativeButton("Çık", (d, w) -> a.finishAffinity());
        } else {
            b.setNegativeButton("Sonra", (d, w) -> pending = null);
        }
        shown = b.show();
    }

    private static void install(Activity a, String url) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            toast(a, "Güncelleme için bu uygulamaya \"bilinmeyen uygulamaları yükle\" izni verin, sonra geri dönün");
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName())));
            return; // geri dönünce onResume pencereyi tekrar gösterir
        }
        if (HotspotService.running)
            a.startService(new Intent(a, HotspotService.class).setAction(HotspotService.ACTION_STOP));

        TextView tv = new TextView(a);
        int p = (int) (20 * a.getResources().getDisplayMetrics().density);
        tv.setPadding(p, p, p, p);
        tv.setText("İndiriliyor…");
        AlertDialog progress = new AlertDialog.Builder(a).setTitle("Güncelleniyor").setView(tv)
                .setCancelable(false).show();
        busy = true;
        new Thread(() -> {
            try {
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int id = pi.createSession(params);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    HttpURLConnection c = open(url);
                    long len = c.getContentLengthLong();
                    try (InputStream in = c.getInputStream();
                         OutputStream os = s.openWrite("update.apk", 0, len > 0 ? len : -1)) {
                        byte[] buf = new byte[64 * 1024];
                        long done = 0, lastUi = 0;
                        for (int n; (n = in.read(buf)) != -1; ) {
                            os.write(buf, 0, n);
                            done += n;
                            if (done - lastUi > 128 * 1024) {
                                lastUi = done;
                                String t = len > 0 ? "İndiriliyor… %" + (done * 100 / len) : "İndiriliyor… " + (done / 1024) + " KB";
                                a.runOnUiThread(() -> tv.setText(t));
                            }
                        }
                        s.fsync(os);
                    }
                    Intent i = new Intent(a, MainActivity.class).setAction(ACTION_INSTALL)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    PendingIntent cb = PendingIntent.getActivity(a, 7, i,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                    s.commit(cb.getIntentSender());
                }
                a.runOnUiThread(() -> tv.setText("Yükleniyor…"));
            } catch (Exception e) {
                busy = false;
                a.runOnUiThread(() -> {
                    progress.dismiss();
                    toast(a, "Güncelleme indirilemedi: " + e.getMessage());
                    show(a);
                });
                return;
            }
            a.runOnUiThread(progress::dismiss);
        }).start();
    }

    /** PackageInstaller sonucunu işler. MainActivity onNewIntent/onCreate'ten çağrılır. */
    @SuppressWarnings("deprecation")
    public static boolean handleIntent(Activity a, Intent i) {
        if (i == null || !ACTION_INSTALL.equals(i.getAction())) return false;
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33
                    ? i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) a.startActivity(confirm);
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            busy = false;
            String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            toast(a, "Yükleme yapılmadı" + (m != null ? ": " + m : ""));
            show(a);
        }
        return true;
    }

    private static HttpURLConnection open(String url) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", "HotspotMonitor-Updater");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Yönlendirme hatası");
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            if (code != 200) throw new IOException("HTTP " + code);
            return c;
        }
        throw new IOException("Çok fazla yönlendirme");
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1; ) bo.write(buf, 0, n);
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static void toast(Activity a, String s) {
        a.runOnUiThread(() -> Toast.makeText(a, s, Toast.LENGTH_LONG).show());
    }
}
