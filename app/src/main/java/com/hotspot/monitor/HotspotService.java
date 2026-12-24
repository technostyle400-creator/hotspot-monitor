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
    public static final String EXTRA_NAME = "name", EXTRA_PASS = "pass";
    public static final int PORT = 8282;
    private static final String CHANNEL = "hotspot";

    public static volatile boolean running;
    public static volatile String status = "Kapalı";
    public static volatile String ssid = "", pass = "";
    public static volatile String ownerIp = "192.168.49.1";
    public static volatile List<String> p2pDevices = new ArrayList<>();

    private WifiP2pManager mgr;
    private WifiP2pManager.Channel ch;
    private ProxyServer proxy;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String wantName, wantPass;
    private int groupRetries;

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
        status = s;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(1, buildNotification(s.equals("Açık") ? ssid + "  •  proxy " + ownerIp + ":" + PORT : s));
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

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        if (proxy != null) proxy.stop();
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
