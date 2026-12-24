package com.hotspot.monitor;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

/** Wi-Fi Direct grubu (hotspot) açar ve proxy'yi çalıştırır. */
public class HotspotService extends Service {
    public static final String ACTION_STOP = "com.hotspot.monitor.STOP";
    public static final String EXTRA_NAME = "name", EXTRA_PASS = "pass", EXTRA_MODE = "mode";
    public static final int PORT = 8282;
    public static final int TRANSPARENT_PORT = 8283;
    private static final String CHANNEL = "hotspot";

    public static volatile boolean running;
    public static volatile String status = "Kapalı";
    public static volatile String ssid = "", pass = "";
    public static volatile String ownerIp = "192.168.49.1";
    public static volatile List<String> p2pDevices = new ArrayList<>();
    /** "system" = telefonun kendi hotspot'u, "p2p" = Wi-Fi Direct */
    public static volatile boolean systemMode;
    /** Root ile tüm trafik otomatik proxy'ye yönlendiriliyor mu */
    public static volatile boolean rootActive;
    /** Root yok: arayüz hotspot ayar ekranını bir kez açsın */
    public static volatile boolean needSettings;

    private volatile boolean startedSoftAp;
    private volatile String redirIface;

    private WifiP2pManager mgr;
    private WifiP2pManager.Channel ch;
    private ProxyServer proxy;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String wantName, wantPass;
    private int groupRetries;

    private final Runnable speedTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            Monitor.sampleAll();
            for (String ip; (ip = Monitor.newDeviceQueue.poll()) != null; ) notifyNewDevice(ip);
            h.postDelayed(this, 1000);
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, buildNotification("Başlatılıyor…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (running) return START_NOT_STICKY;
        running = true;
        wantName = intent != null ? intent.getStringExtra(EXTRA_NAME) : null;
        wantPass = intent != null ? intent.getStringExtra(EXTRA_PASS) : null;
        systemMode = intent != null && "system".equals(intent.getStringExtra(EXTRA_MODE));
        NetUtil.refreshUpstream(this);
        Monitor.init(this);
        Monitor.newDeviceQueue.clear();
        h.postDelayed(speedTick, 1000);

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hotspot:proxy");
        wakeLock.acquire();
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "hotspot:wifi");
        wifiLock.acquire();

        if (getSharedPreferences("hs", MODE_PRIVATE).getBoolean("log", true)) TrafficLog.start(this);
        try {
            proxy = new ProxyServer(PORT);
            proxy.start();
        } catch (Exception e) {
            setStatus("Proxy başlatılamadı: " + e.getMessage());
        }

        if (systemMode) {
            try { proxy.startTransparent(TRANSPARENT_PORT); } catch (Exception ignored) {}
            setStatus("Telefonun hotspot'u açılıyor…");
            new Thread(this::startSystemHotspot).start();
            return START_NOT_STICKY;
        }

        mgr = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
        if (mgr == null) { setStatus("Bu cihaz Wi-Fi Direct desteklemiyor"); return START_NOT_STICKY; }
        ch = mgr.initialize(this, Looper.getMainLooper(), null);
        setStatus("Grup oluşturuluyor…");
        mgr.removeGroup(ch, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { createGroup(true); }
            @Override public void onFailure(int r) { createGroup(true); }
        });
        return START_NOT_STICKY;
    }

    // ---------- Telefonun kendi hotspot'u ----------

    private void startSystemHotspot() {
        boolean root = Root.available();
        if (!running) return;
        if (root && NetUtil.findHotspot(this) == null && wantPass != null && wantPass.length() >= 8) {
            String name = wantName == null || wantName.isEmpty() ? "Hotspot" : wantName;
            // Android 11+: hotspot'u doğrudan aç
            if (Root.run("cmd wifi start-softap " + Root.quote(name) + " wpa2 " + Root.quote(wantPass)) != null) {
                startedSoftAp = true;
                ssid = name;
                pass = wantPass;
            }
        }
        if (!root || !startedSoftAp && NetUtil.findHotspot(this) == null) needSettings = true;
        h.post(this::pollSystem);
    }

    private void pollSystem() {
        if (!running) return;
        new Thread(() -> {
            NetUtil.Hotspot hs = NetUtil.findHotspot(this);
            boolean root = Root.known() && Root.available();
            if (hs != null) {
                ownerIp = hs.ip;
                if (root) {
                    if (!hs.iface.equals(redirIface)) { removeRedirect(); applyRedirect(hs.iface); }
                    readNeighbors(hs.iface);
                }
                status = "Açık (telefonun hotspot'u)";
            } else {
                if (redirIface != null) removeRedirect();
                status = "Telefonun hotspot'unu açın (Ayarlar → Hotspot)";
            }
            h.post(() -> setStatus(status));
            h.postDelayed(this::pollSystem, 3000);
        }).start();
    }

    /** Root: hotspot'tan gelen tüm web trafiğini proxy'ye yönlendir, QUIC'i kapat (TCP'ye düşsün). */
    private void applyRedirect(String iface) {
        String i = Root.quote(iface);
        String cmd = "iptables -w -t nat -I PREROUTING -i " + i + " -p tcp --dport 80 -j REDIRECT --to-ports " + TRANSPARENT_PORT
                + " && iptables -w -t nat -I PREROUTING -i " + i + " -p tcp --dport 443 -j REDIRECT --to-ports " + TRANSPARENT_PORT
                + " && iptables -w -I FORWARD -i " + i + " -p udp --dport 443 -j REJECT";
        if (Root.run(cmd) != null) { redirIface = iface; rootActive = true; }
    }

    private void removeRedirect() {
        String iface = redirIface;
        rootActive = false;
        redirIface = null;
        if (iface == null) return;
        String i = Root.quote(iface);
        Root.run("iptables -w -t nat -D PREROUTING -i " + i + " -p tcp --dport 80 -j REDIRECT --to-ports " + TRANSPARENT_PORT
                + "; iptables -w -t nat -D PREROUTING -i " + i + " -p tcp --dport 443 -j REDIRECT --to-ports " + TRANSPARENT_PORT
                + "; iptables -w -D FORWARD -i " + i + " -p udp --dport 443 -j REJECT; true");
    }

    /** Root: hotspot'a bağlı tüm cihazları (proxy kullanmasa da) listeye ekle. */
    private void readNeighbors(String iface) {
        String out = Root.run("ip neigh show dev " + Root.quote(iface));
        if (out == null) return;
        for (String line : out.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 4 || !f[0].contains(".")) continue;
            String mac = null;
            for (int k = 0; k < f.length - 1; k++) if (f[k].equals("lladdr")) mac = f[k + 1];
            if (mac == null) continue;
            String state = f[f.length - 1];
            Monitor.seen(f[0], mac, state.equals("REACHABLE") || state.equals("DELAY") || state.equals("PROBE"));
        }
    }

    @SuppressLint("MissingPermission")
    private void createGroup(boolean withConfig) {
        WifiP2pManager.ActionListener l = new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { groupRetries = 0; h.postDelayed(HotspotService.this::refreshGroup, 800); }
            @Override public void onFailure(int reason) {
                if (withConfig) createGroup(false); // bazı cihazlar özel ad/şifreyi desteklemez
                else setStatus("Hotspot açılamadı (kod " + reason + "). Wi-Fi açık mı, izinler verildi mi?");
            }
        };
        if (withConfig && wantName != null && wantPass != null && wantPass.length() >= 8) {
            try {
                WifiP2pConfig cfg = new WifiP2pConfig.Builder()
                        .setNetworkName("DIRECT-HS-" + wantName)
                        .setPassphrase(wantPass)
                        .enablePersistentMode(false)
                        .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
                        .build();
                mgr.createGroup(ch, cfg, l);
                return;
            } catch (Exception ignored) {}
        }
        mgr.createGroup(ch, l);
    }

    @SuppressLint("MissingPermission")
    private void refreshGroup() {
        if (!running || mgr == null) return;
        NetUtil.refreshUpstream(this);
        mgr.requestGroupInfo(ch, g -> {
            if (!running) return;
            if (g == null) {
                if (++groupRetries < 15) h.postDelayed(this::refreshGroup, 1000);
                else setStatus("Grup bilgisi alınamadı");
                return;
            }
            updateGroup(g);
            h.postDelayed(this::refreshGroup, 4000);
        });
        mgr.requestConnectionInfo(ch, info -> {
            if (info != null && info.groupOwnerAddress != null)
                ownerIp = info.groupOwnerAddress.getHostAddress();
        });
    }

    private void updateGroup(WifiP2pGroup g) {
        ssid = g.getNetworkName();
        pass = g.getPassphrase();
        List<String> list = new ArrayList<>();
        for (WifiP2pDevice d : g.getClientList())
            list.add((d.deviceName == null || d.deviceName.isEmpty() ? "?" : d.deviceName) + " (" + d.deviceAddress + ")");
        p2pDevices = list;
        setStatus("Açık");
    }

    private void setStatus(String s) {
        if (!running) return;
        status = s;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(1, buildNotification(s.startsWith("Açık") && !systemMode ? ssid + "  •  proxy " + ownerIp + ":" + PORT : s));
    }

    private Notification buildNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Hotspot", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, HotspotService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("Hotspot Monitor")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Durdur", stop).build())
                .build();
    }

    private static final String ALERT_CHANNEL = "hotspot_alerts";

    private void notifyNewDevice(String ip) {
        Monitor.Client c = Monitor.clients.get(ip);
        String alias = getSharedPreferences("hs", MODE_PRIVATE).getString("alias_" + ip, "");
        String name = alias.isEmpty() ? "Cihaz " + ip.substring(ip.lastIndexOf('.') + 1) : alias;
        String extra = c != null && c.deviceInfo != null ? "  •  " + c.deviceInfo : "";
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(ALERT_CHANNEL, "Yeni cihaz", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        nm.notify(ip.hashCode(), new Notification.Builder(this, ALERT_CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Yeni cihaz bağlandı")
                .setContentText(name + "  •  " + ip + extra)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        if (proxy != null) proxy.stop();
        boolean stopAp = startedSoftAp;
        if (systemMode) new Thread(() -> {
            removeRedirect();
            if (stopAp) Root.run("cmd wifi stop-softap");
        }).start();
        needSettings = false;
        TrafficLog.stop();
        if (mgr != null && ch != null) mgr.removeGroup(ch, null);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        status = "Kapalı";
        ssid = ""; pass = "";
        p2pDevices = new ArrayList<>();
        super.onDestroy();
    }
}
