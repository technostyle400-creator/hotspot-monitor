package com.hotspot.monitor;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Ağ arayüzü yardımcıları. */
public final class NetUtil {
    private NetUtil() {}

    public static final class Hotspot {
        public final String ip, iface;
        Hotspot(String ip, String iface) { this.ip = ip; this.iface = iface; }
    }

    /** Telefonun internete çıktığı arayüzler (mobil veri, bağlı Wi-Fi, VPN). Proxy bunlardan gelen bağlantıyı reddeder. */
    private static volatile Set<String> upstreamIfaces = new HashSet<>();

    @SuppressWarnings("deprecation")
    public static void refreshUpstream(Context c) {
        Set<String> s = new HashSet<>();
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                LinkProperties lp = cm.getLinkProperties(n);
                if (lp != null && lp.getInterfaceName() != null) s.add(lp.getInterfaceName());
            }
        } catch (Exception ignored) {}
        upstreamIfaces = s;
    }

    /** Bağlantı hotspot / Wi-Fi Direct tarafından mı geldi? (Bağlı olunan Wi-Fi'deki yabancılar proxy'yi kullanamasın.) */
    public static boolean isHotspotSide(Socket s) {
        try {
            InetAddress local = s.getLocalAddress();
            if (local.isLoopbackAddress()) return true;
            NetworkInterface ni = NetworkInterface.getByInetAddress(local);
            if (ni == null) return true;
            return !upstreamIfaces.contains(ni.getName());
        } catch (Exception e) {
            return true;
        }
    }

    /** Telefonun kendi hotspot'u (veya USB/Bluetooth paylaşımı) açıksa IP ve arayüz adını bulur. */
    public static Hotspot findHotspot(Context c) {
        refreshUpstream(c);
        Set<String> up = upstreamIfaces;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName();
                if (up.contains(n) || n.startsWith("p2p")) continue;
                boolean tetherLike = n.startsWith("wlan") || n.startsWith("swlan") || n.startsWith("ap")
                        || n.startsWith("softap") || n.startsWith("rndis") || n.startsWith("usb")
                        || n.startsWith("ncm") || n.startsWith("bt-pan");
                if (!tetherLike) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return new Hotspot(a.getHostAddress(), n);
            }
        } catch (Exception ignored) {}
        return null;
    }
}
