package com.hotspot.monitor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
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
        Client(String ip) { this.ip = ip; }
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

    public static Client client(String ip) {
        Client c = clients.computeIfAbsent(ip, Client::new);
        c.lastSeen = System.currentTimeMillis();
        return c;
    }

    /** Root ile ARP tablosundan görülen cihaz. */
    public static void seen(String ip, String mac, boolean active) {
        Client c = clients.computeIfAbsent(ip, Client::new);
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

    public static void clear() {
        synchronized (visits) { visits.clear(); }
        clients.clear();
    }
}
