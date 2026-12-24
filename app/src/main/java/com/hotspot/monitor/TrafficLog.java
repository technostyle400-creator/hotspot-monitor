package com.hotspot.monitor;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Geçen her bağlantıyı günlük bir CSV dosyasına yazar:
 * İndirilenler/HotspotMonitor/hotspot_YYYY-MM-DD.csv  (Excel'de açılır, ayraç ';')
 */
public final class TrafficLog {
    private TrafficLog() {}

    public static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/HotspotMonitor";
    private static final ExecutorService ex = Executors.newSingleThreadExecutor();
    private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    private static final SimpleDateFormat TIME = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private static Context ctx;
    private static SharedPreferences prefs;
    private static volatile boolean enabled;
    private static String day;
    private static ParcelFileDescriptor pfd;
    private static FileOutputStream out;
    public static volatile Uri currentUri;
    public static volatile String currentName;
    public static volatile String lastError;

    public static void start(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("hs", Context.MODE_PRIVATE);
        enabled = true;
        ex.execute(() -> ensureOpen(DAY.format(new Date()))); // dosya hemen oluşsun
    }

    public static void stop() {
        enabled = false;
        ex.execute(TrafficLog::closeFile);
    }

    public static boolean isEnabled() { return enabled; }

    /** Bir bağlantı bittiğinde çağrılır. */
    public static void connection(long startMs, String ip, String host, String kind, String app,
                                  String model, long sent, long received) {
        if (!enabled) return;
        long end = System.currentTimeMillis();
        ex.execute(() -> {
            try {
                if (!ensureOpen(DAY.format(new Date(end)))) return;
                String alias = prefs.getString("alias_" + ip, "");
                String line = TIME.format(new Date(startMs)) + ';'
                        + Math.max(0, (end - startMs) / 1000) + ';'
                        + ip + ';'
                        + clean(alias) + ';'
                        + clean(model) + ';'
                        + clean(host) + ';'
                        + clean(app) + ';'
                        + kind + ';'
                        + sent + ';'
                        + received + ';'
                        + kb(sent + received) + "\r\n";
                out.write(line.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (IOException e) {
                lastError = e.getMessage();
                closeFile();
            }
        });
    }

    private static boolean ensureOpen(String d) {
        if (out != null && d.equals(day)) return true;
        closeFile();
        try {
            ContentResolver cr = ctx.getContentResolver();
            String name = "hotspot_" + d + ".csv";
            Uri uri = find(cr, name);
            if (uri != null) {
                try { pfd = cr.openFileDescriptor(uri, "rw"); } catch (Exception e) { uri = null; }
            }
            if (uri == null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IOException("Dosya oluşturulamadı");
                pfd = cr.openFileDescriptor(uri, "rw");
            }
            if (pfd == null) throw new IOException("Dosya açılamadı");
            out = new FileOutputStream(pfd.getFileDescriptor());
            long size = out.getChannel().size();
            out.getChannel().position(size);
            if (size == 0) {
                out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}); // Excel için UTF-8 BOM
                out.write(("Başlangıç;Süre (sn);Cihaz IP;Cihaz Adı;Cihaz Modeli;Site;Uygulama;Tür;"
                        + "Gönderilen (byte);Alınan (byte);Toplam (KB)\r\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            day = d;
            currentUri = uri;
            currentName = queryName(cr, uri, name);
            lastError = null;
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            closeFile();
            return false;
        }
    }

    private static Uri find(ContentResolver cr, String name) {
        try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{name, FOLDER + "/"}, null)) {
            if (c != null && c.moveToFirst())
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(c.getLong(0)));
        } catch (Exception ignored) {}
        return null;
    }

    private static String queryName(ContentResolver cr, Uri uri, String fallback) {
        try (Cursor c = cr.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        return fallback;
    }

    private static void closeFile() {
        try { if (out != null) out.close(); } catch (IOException ignored) {}
        try { if (pfd != null) pfd.close(); } catch (IOException ignored) {}
        out = null;
        pfd = null;
        day = null;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(';', ',').replace('\n', ' ').replace('\r', ' ');
    }

    private static String kb(long b) {
        return String.format(Locale.US, "%.1f", b / 1024.0).replace('.', ',');
    }
}
