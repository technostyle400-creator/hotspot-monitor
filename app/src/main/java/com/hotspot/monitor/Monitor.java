package com.hotspot.monitor;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Bağlı cihazları ve ziyaret edilen siteleri bellekte tutar. */
public final class Monitor {
    private Monitor() {}

    public static final class Client {
        public final String ip;
        public final long firstSeen = System.currentTimeMillis();
        public volatile long lastSeen = firstSeen;
        public final AtomicLong up = new AtomicLong();
        public final AtomicLong down = new AtomicLong();
        public final AtomicInteger active = new AtomicInteger();
        public final AtomicInteger total = new AtomicInteger();
        public final ConcurrentHashMap<String, AtomicInteger> hosts = new ConcurrentHashMap<>();
        public final ConcurrentHashMap<String, AppStat> apps = new ConcurrentHashMap<>();
        public volatile String deviceInfo;
        public volatile String mac;
        public volatile long downRate, upRate; // anlık byte/sn
        private long lastDown, lastUp, lastSample;
        Client(String ip) { this.ip = ip; }

        void sample(long now) {
            long dt = now - lastSample;
            if (lastSample != 0 && dt > 0) {
                downRate = Math.max(0, (down.get() - lastDown) * 1000 / dt);
                upRate = Math.max(0, (up.get() - lastUp) * 1000 / dt);
            }
            lastDown = down.get();
            lastUp = up.get();
            lastSample = now;
        }
    }

    public static final class AppStat {
        public final String name;
        public final AtomicInteger count = new AtomicInteger();
        public volatile long lastSeen;
        AppStat(String name) { this.name = name; }
    }

    public static final class Visit {
        public final String ip, host, kind, app;
        public volatile long time;
        public volatile int count = 1;
        Visit(String ip, String host, String kind, String app) {
            this.ip = ip; this.host = host; this.kind = kind; this.app = app; this.time = System.currentTimeMillis();
        }
    }

    private static final int MAX_VISITS = 1000;
    private static final long MERGE_MS = 30_000;
    public static final ConcurrentHashMap<String, Client> clients = new ConcurrentHashMap<>();
    private static final ArrayDeque<Visit> visits = new ArrayDeque<>();

    // ---------- Engelleme ----------
    // Engellenen cihazlar (IP veya MAC) ve engellenen siteler (alan adı son eki).
    public static final Set<String> blockedDevices = new CopyOnWriteArraySet<>();
    public static final Set<String> blockedSites = new CopyOnWriteArraySet<>();
    private static SharedPreferences prefs;
    public static final ConcurrentLinkedQueue<String> newDeviceQueue = new ConcurrentLinkedQueue<>();

    public static void init(Context c) {
        prefs = c.getApplicationContext().getSharedPreferences("hs", Context.MODE_PRIVATE);
        blockedDevices.clear();
        blockedDevices.addAll(prefs.getStringSet("blockedDevices", Collections.emptySet()));
        blockedSites.clear();
        blockedSites.addAll(prefs.getStringSet("blockedSites", Collections.emptySet()));
    }

    private static void persist(String key, Set<String> set) {
        if (prefs != null) prefs.edit().putStringSet(key, new java.util.HashSet<>(set)).apply();
    }

    public static void setDeviceBlocked(String key, boolean blocked) {
        if (blocked) blockedDevices.add(key); else blockedDevices.remove(key);
        persist("blockedDevices", blockedDevices);
    }

    public static void setSiteBlocked(String host, boolean blocked) {
        host = host.toLowerCase().trim();
        if (host.startsWith("www.")) host = host.substring(4);
        if (blocked) blockedSites.add(host); else blockedSites.remove(host);
        persist("blockedSites", blockedSites);
    }

    public static boolean isDeviceBlocked(String ip) {
        if (blockedDevices.contains(ip)) return true;
        Client c = clients.get(ip);
        return c != null && c.mac != null && blockedDevices.contains(c.mac);
    }

    public static boolean isSiteBlocked(String host) {
        if (blockedSites.isEmpty() || host == null) return false;
        host = host.toLowerCase();
        for (String b : blockedSites)
            if (host.equals(b) || host.endsWith("." + b)) return true;
        return false;
    }

    public static Client client(String ip) {
        Client existing = clients.get(ip);
        if (existing != null) { existing.lastSeen = System.currentTimeMillis(); return existing; }
        Client c = new Client(ip);
        Client prev = clients.putIfAbsent(ip, c);
        if (prev != null) { prev.lastSeen = System.currentTimeMillis(); return prev; }
        newDeviceQueue.add(ip);
        return c;
    }

    /** Panel şifresi (uzaktan erişim için); ayarlı değilse null. */
    public static String panelPass() {
        if (prefs == null) return null;
        String p = prefs.getString("panelPass", "");
        return p.isEmpty() ? null : p;
    }

    /** Kayıtlı cihaz ismi (IP ya da MAC'e göre); yoksa null. */
    public static String alias(String ip) {
        if (prefs == null) return null;
        String a = prefs.getString("alias_" + ip, "");
        if (a.isEmpty()) {
            Client c = clients.get(ip);
            if (c != null && c.mac != null) a = prefs.getString("alias_mac_" + c.mac, "");
        }
        return a.isEmpty() ? null : a;
    }

    /** Her saniye çağrılır: anlık hızları günceller. */
    public static void sampleAll() {
        long now = System.currentTimeMillis();
        for (Client c : clients.values()) c.sample(now);
    }

    /** Root ile ARP tablosundan görülen cihaz. */
    public static void seen(String ip, String mac, boolean active) {
        Client c = client(ip);
        c.mac = mac;
        if (active) c.lastSeen = System.currentTimeMillis();
    }

    public static void visit(String ip, String host, String kind, String userAgent) {
        host = host.toLowerCase();
        Client c = client(ip);
        c.hosts.computeIfAbsent(host, h -> new AtomicInteger()).incrementAndGet();
        long now = System.currentTimeMillis();
        String dev = AppDetector.deviceFromUserAgent(userAgent);
        if (dev != null && (c.deviceInfo == null || dev.length() >= c.deviceInfo.length())) c.deviceInfo = dev;
        String hostApp = AppDetector.fromHost(host);
        String uaApp = AppDetector.fromUserAgent(userAgent);
        if (hostApp != null) countApp(c, hostApp, now);
        if (uaApp != null && !uaApp.equals(hostApp)) countApp(c, uaApp, now);
        String app = hostApp != null ? hostApp : uaApp;
        synchronized (visits) {
            // Aynı cihaz + aynı site kısa süre içinde tekrar gelirse tek satırda say.
            int checked = 0;
            for (Iterator<Visit> it = visits.descendingIterator(); it.hasNext() && checked < 40; checked++) {
                Visit v = it.next();
                if (now - v.time > MERGE_MS) break;
                if (v.ip.equals(ip) && v.host.equals(host)) { v.count++; v.time = now; return; }
            }
            visits.addLast(new Visit(ip, host, kind, app));
            while (visits.size() > MAX_VISITS) visits.removeFirst();
        }
    }

    private static void countApp(Client c, String app, long now) {
        AppStat a = c.apps.computeIfAbsent(app, AppStat::new);
        a.count.incrementAndGet();
        a.lastSeen = now;
    }

    /** En yeniden eskiye; filterIp null ise hepsi. */
    public static List<Visit> visits(String filterIp, int limit) {
        List<Visit> out = new ArrayList<>();
        synchronized (visits) {
            for (Iterator<Visit> it = visits.descendingIterator(); it.hasNext() && out.size() < limit; ) {
                Visit v = it.next();
                if (filterIp == null || v.ip.equals(filterIp)) out.add(v);
            }
        }
        return out;
    }

    // ---------- HTTP içerik yakalama (yalnız şifresiz HTTP) ----------
    public static final class Capture {
        public final long time = System.currentTimeMillis();
        public final String ip, method, url;
        public volatile int status;
        public volatile String reqHeaders = "", reqBody = "", respHeaders = "", respBody = "", type = "";
        public volatile long reqLen, respLen;
        public volatile boolean reqTrunc, respTrunc;
        Capture(String ip, String method, String url) { this.ip = ip; this.method = method; this.url = url; }
    }

    private static final int MAX_CAPTURES = 200;
    public static final int CAP_BYTES = 16 * 1024;
    private static final ArrayDeque<Capture> captures = new ArrayDeque<>();

    public static Capture newCapture(String ip, String method, String url) {
        Capture c = new Capture(ip, method, url);
        synchronized (captures) {
            captures.addLast(c);
            while (captures.size() > MAX_CAPTURES) captures.removeFirst();
        }
        return c;
    }

    public static List<Capture> captures(int limit) {
        List<Capture> out = new ArrayList<>();
        synchronized (captures) {
            for (Iterator<Capture> it = captures.descendingIterator(); it.hasNext() && out.size() < limit; )
                out.add(it.next());
        }
        return out;
    }

    public static Capture captureAt(int indexFromNewest) {
        List<Capture> l = captures(MAX_CAPTURES);
        return indexFromNewest >= 0 && indexFromNewest < l.size() ? l.get(indexFromNewest) : null;
    }

    /** Baytları metne çevir; metinsel değilse açıklama döndür. */
    public static String asText(byte[] b, int len, String contentType) {
        if (len <= 0) return "";
        String ct = contentType == null ? "" : contentType.toLowerCase();
        boolean textual = ct.contains("text") || ct.contains("json") || ct.contains("xml")
                || ct.contains("urlencoded") || ct.contains("javascript") || ct.contains("html") || ct.isEmpty();
        if (!textual) {
            // yine de baytların büyük kısmı yazdırılabilirse metin say
            int printable = 0, n = Math.min(len, 512);
            for (int i = 0; i < n; i++) { int v = b[i] & 0xff; if (v == 9 || v == 10 || v == 13 || (v >= 32 && v < 127) || v >= 160) printable++; }
            if (printable < n * 0.85) return "[ikili veri, " + len + " byte]";
        }
        return new String(b, 0, len, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static void clear() {
        synchronized (visits) { visits.clear(); }
        synchronized (captures) { captures.clear(); }
        clients.clear();
    }
}
