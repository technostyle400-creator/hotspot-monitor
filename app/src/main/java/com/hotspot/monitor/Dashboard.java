package com.hotspot.monitor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Telefonda çalışan küçük yönetim web sunucusu. Proxy portundan (8282) erişilir.
 * - Telefonun kendisinden (loopback) açılınca: tam yönetim paneli + kontrol.
 * - Bağlı cihazlardan açılınca: sadece bağlantı yardımı (veri sızmaz).
 */
public final class Dashboard {
    private Dashboard() {}

    public static void respond(OutputStream out, String rawPath, boolean loopback, List<String> reqHeaders) throws IOException {
        String path = rawPath;
        String query = "";
        int q = rawPath.indexOf('?');
        if (q >= 0) { path = rawPath.substring(0, q); query = rawPath.substring(q + 1); }

        if (path.startsWith("/proxy.pac") || path.startsWith("/wpad.dat")) {
            String pac = "function FindProxyForURL(url, host) { return \"PROXY "
                    + HotspotService.ownerIp + ":" + HotspotService.PORT + "\"; }";
            send(out, 200, "application/x-ns-proxy-autoconfig", pac.getBytes(StandardCharsets.UTF_8));
            return;
        }

        String pass = Monitor.panelPass();
        boolean admin = loopback || (pass != null && pass.equals(cookie(reqHeaders, "hsauth")));

        if (!admin) {
            // Yönetim paneli /admin'de; şifre varsa giriş ekranı, yoksa ana ekran yardımı.
            if (path.equals("/admin")) {
                send(out, 200, "text/html; charset=utf-8",
                        (pass != null ? loginPage(false) : guestPage()).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (path.equals("/api") || path.equals("/ctl") || path.equals("/cap")) {
                send(out, 403, "application/json; charset=utf-8", "{\"ok\":false,\"auth\":false}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            send(out, 200, "text/html; charset=utf-8", guestPage().getBytes(StandardCharsets.UTF_8));
            return;
        }

        if (path.equals("/api")) {
            send(out, 200, "application/json; charset=utf-8", api().getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (path.equals("/cap")) {
            int i = -1;
            try { i = Integer.parseInt(parse(query).getOrDefault("i", "-1")); } catch (Exception ignored) {}
            send(out, 200, "application/json; charset=utf-8", capDetail(i).getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (path.equals("/ctl")) {
            Map<String, String> p = parse(query);
            String site = p.get("site");
            String dev = p.get("dev");
            boolean on = "1".equals(p.get("block"));
            if (site != null) Monitor.setSiteBlocked(site, on);
            if (dev != null) Monitor.setDeviceBlocked(dev, on);
            send(out, 200, "application/json; charset=utf-8", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        send(out, 200, "text/html; charset=utf-8", adminPage().getBytes(StandardCharsets.UTF_8));
    }

    private static String api() {
        JSONObject o = new JSONObject();
        try {
            long now = System.currentTimeMillis();
            long td = 0, tu = 0, dr = 0, ur = 0;
            o.put("on", HotspotService.running);
            o.put("status", HotspotService.status);
            o.put("ssid", HotspotService.ssid);
            o.put("pass", HotspotService.pass);
            o.put("ip", HotspotService.ownerIp);
            o.put("port", HotspotService.PORT);
            o.put("root", HotspotService.rootActive);

            List<Monitor.Client> cs = new ArrayList<>(Monitor.clients.values());
            cs.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
            JSONArray devs = new JSONArray();
            for (Monitor.Client c : cs) {
                td += c.down.get(); tu += c.up.get(); dr += c.downRate; ur += c.upRate;
                JSONObject d = new JSONObject();
                String name = Monitor.alias(c.ip);
                d.put("name", name != null ? name : "Cihaz " + c.ip.substring(c.ip.lastIndexOf('.') + 1));
                d.put("ip", c.ip);
                d.put("mac", c.mac == null ? "" : c.mac);
                d.put("info", c.deviceInfo == null ? "" : c.deviceInfo);
                d.put("active", c.active.get() > 0 || now - c.lastSeen < 60_000);
                d.put("blocked", Monitor.isDeviceBlocked(c.ip));
                d.put("key", c.mac != null ? c.mac : c.ip);
                d.put("down", c.down.get());
                d.put("up", c.up.get());
                d.put("dr", c.downRate);
                d.put("ur", c.upRate);
                d.put("sites", c.hosts.size());
                List<Monitor.AppStat> apps = new ArrayList<>(c.apps.values());
                apps.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
                StringBuilder ap = new StringBuilder();
                for (int i = 0; i < Math.min(3, apps.size()); i++) ap.append(i == 0 ? "" : ", ").append(apps.get(i).name);
                d.put("apps", ap.toString());
                devs.put(d);
            }
            o.put("devices", devs);
            o.put("td", td); o.put("tu", tu); o.put("dr", dr); o.put("ur", ur);

            JSONArray sites = new JSONArray();
            for (Monitor.Visit v : Monitor.visits(null, 120)) {
                JSONObject s = new JSONObject();
                s.put("host", v.host);
                s.put("kind", v.kind);
                s.put("count", v.count);
                s.put("time", v.time);
                String nm = Monitor.alias(v.ip);
                s.put("dev", nm != null ? nm : v.ip);
                s.put("app", v.app == null ? "" : v.app);
                s.put("blocked", Monitor.isSiteBlocked(v.host));
                sites.put(s);
            }
            o.put("sites", sites);

            JSONArray caps = new JSONArray();
            List<Monitor.Capture> cl = Monitor.captures(80);
            for (int i = 0; i < cl.size(); i++) {
                Monitor.Capture cp = cl.get(i);
                JSONObject j = new JSONObject();
                j.put("i", i);
                j.put("time", cp.time);
                String nm = Monitor.alias(cp.ip);
                j.put("dev", nm != null ? nm : cp.ip);
                j.put("method", cp.method);
                j.put("url", cp.url);
                j.put("status", cp.status);
                j.put("type", cp.type);
                j.put("rlen", cp.respLen);
                caps.put(j);
            }
            o.put("caps", caps);
            o.put("blockedSites", new JSONArray(Monitor.blockedSites));
        } catch (Exception ignored) {}
        return o.toString();
    }

    private static String capDetail(int i) {
        JSONObject o = new JSONObject();
        try {
            Monitor.Capture c = Monitor.captureAt(i);
            if (c == null) { o.put("ok", false); return o.toString(); }
            o.put("ok", true);
            o.put("method", c.method);
            o.put("url", c.url);
            o.put("status", c.status);
            o.put("type", c.type);
            o.put("reqHeaders", c.reqHeaders);
            o.put("reqBody", c.reqBody + (c.reqTrunc ? "\n…[kesildi, toplam " + c.reqLen + " byte]" : ""));
            o.put("respHeaders", c.respHeaders);
            o.put("respBody", c.respBody + (c.respTrunc ? "\n…[kesildi, toplam " + c.respLen + " byte]" : ""));
        } catch (Exception ignored) {}
        return o.toString();
    }

    private static String cookie(List<String> headers, String name) {
        if (headers == null) return null;
        for (String h : headers) {
            if (!h.regionMatches(true, 0, "cookie:", 0, 7)) continue;
            for (String part : h.substring(7).split(";")) {
                int e = part.indexOf('=');
                if (e <= 0) continue;
                if (part.substring(0, e).trim().equals(name)) {
                    try { return java.net.URLDecoder.decode(part.substring(e + 1).trim(), "UTF-8"); }
                    catch (Exception ex) { return part.substring(e + 1).trim(); }
                }
            }
        }
        return null;
    }

    private static String loginPage(boolean wrong) {
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Panel girişi</title><style>body{font-family:system-ui,sans-serif;background:#0e1420;color:#ecf0f6;"
                + "margin:0;display:flex;min-height:100vh;align-items:center;justify-content:center;padding:20px}"
                + ".c{background:#1a2232;border-radius:18px;padding:26px;max-width:360px;width:100%}"
                + "h2{margin:0 0 4px}p{color:#8a97ad;font-size:13px}input{width:100%;box-sizing:border-box;background:#222d40;"
                + "border:0;color:#ecf0f6;padding:13px;border-radius:10px;font-size:15px;margin:12px 0}"
                + "button{width:100%;background:#6366f1;color:#fff;border:0;padding:14px;border-radius:12px;font-size:16px;font-weight:700}"
                + "</style></head><body><div class=c><h2>🔒 Yönetim paneli</h2>"
                + "<p>Devam etmek için panel şifresini girin.</p>"
                + "<input id=p type=password placeholder='Şifre' onkeydown='if(event.key==\"Enter\")go()'>"
                + "<button onclick=go()>Gir</button></div>"
                + "<script>function go(){var v=document.getElementById('p').value;"
                + "document.cookie='hsauth='+encodeURIComponent(v)+';path=/;max-age=86400';location='/admin';}</script>"
                + "</body></html>";
    }

    private static Map<String, String> parse(String query) {
        Map<String, String> m = new HashMap<>();
        for (String part : query.split("&")) {
            int e = part.indexOf('=');
            if (e <= 0) continue;
            try {
                m.put(URLDecoder.decode(part.substring(0, e), "UTF-8"),
                        URLDecoder.decode(part.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) {}
        }
        return m;
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        String head = "HTTP/1.1 " + code + " OK\r\nContent-Type: " + type
                + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String guestPage() {
        String ip = HotspotService.ownerIp;
        int port = HotspotService.PORT;
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Hotspot</title><style>body{font-family:system-ui,sans-serif;background:#0e1420;color:#ecf0f6;"
                + "margin:0;padding:24px;line-height:1.6}.c{max-width:520px;margin:40px auto;background:#1a2232;"
                + "border-radius:18px;padding:22px}b{color:#8b9cff}code{background:#222d40;padding:2px 6px;border-radius:6px}</style>"
                + "</head><body><div class='c'><h2>📶 Hotspot Monitor</h2>"
                + "<p>İnternete bağlısınız. Site takibi/kontrolü için cihazınızın Wi-Fi ayarında proxy girin:</p>"
                + "<p>Proxy: <b>Manuel</b><br>Sunucu: <code>" + ip + "</code><br>Port: <code>" + port + "</code></p>"
                + "<p>veya Otomatik (PAC): <code>http://" + ip + ":" + port + "/proxy.pac</code></p></div></body></html>";
    }

    private static String adminPage() {
        // Tek sayfa: /api'yi 2 sn'de bir çeker, kartları çizer, /ctl ile engelle/aç.
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>Hotspot Monitor — Sunucu</title><style>"
                + ":root{--bg:#0e1420;--card:#1a2232;--card2:#222d40;--txt:#ecf0f6;--sub:#8a97ad;--pri:#6366f1;--grn:#22c55e;--red:#ef4444}"
                + "*{box-sizing:border-box}body{font-family:system-ui,-apple-system,sans-serif;background:var(--bg);color:var(--txt);margin:0;padding:14px}"
                + ".hero{background:linear-gradient(135deg,#6366f1,#8b5cf6);border-radius:22px;padding:20px}"
                + ".hero h1{margin:0;font-size:15px;opacity:.85;font-weight:600;letter-spacing:.5px}"
                + ".hero .st{font-size:24px;font-weight:800;margin:4px 0}.hero .d{font-size:13px;opacity:.95}"
                + ".hero .sp{font-size:15px;font-weight:700;margin-top:10px}"
                + ".tabs{display:flex;gap:4px;background:var(--card);border-radius:14px;padding:4px;margin:12px 0}"
                + ".tabs button{flex:1;border:0;background:none;color:var(--sub);padding:10px;border-radius:11px;font-size:14px;font-weight:600}"
                + ".tabs button.on{background:var(--pri);color:#fff}"
                + ".card{background:var(--card);border-radius:16px;padding:13px 14px;margin-bottom:9px;display:flex;align-items:center;gap:10px}"
                + ".card .col{flex:1;min-width:0}.nm{font-size:16px;font-weight:700}.mt{color:var(--sub);font-size:12px;word-break:break-all}"
                + ".sp2{font-weight:700;font-size:13px}.ap{color:#b9c4d6;font-size:12px}"
                + ".dot{font-size:12px}.b{border:1px solid;background:none;border-radius:10px;padding:8px 14px;font-weight:700;font-size:13px}"
                + ".bred{color:var(--red);border-color:var(--red)}.bgrn{color:var(--grn);border-color:var(--grn)}"
                + ".strike{text-decoration:line-through;color:var(--red)}input{background:var(--card2);border:0;color:var(--txt);"
                + "padding:11px;border-radius:10px;font-size:14px;flex:1}.row{display:flex;gap:8px;margin-bottom:10px}"
                + ".hide{display:none}.e{color:var(--sub);text-align:center;padding:40px}</style></head><body>"
                + "<div class='hero'><h1>HOTSPOT MONITOR — SUNUCU</h1><div class='st' id=st>…</div>"
                + "<div class='d' id=det></div><div class='sp' id=sp></div></div>"
                + "<div class='tabs'><button id=t0 class='on' onclick='T(0)'>Cihazlar</button>"
                + "<button id=t1 onclick='T(1)'>Siteler</button><button id=t2 onclick='T(2)'>Uygulama</button>"
                + "<button id=t3 onclick='T(3)'>İçerik</button></div>"
                + "<div class='row hide' id=srow><input id=sin placeholder='engellenecek site, örn: youtube.com'>"
                + "<button class='b bred' onclick='blockSite()'>Engelle</button></div>"
                + "<div id=list></div>"
                + "<div id=ov onclick='if(event.target==this)this.style.display=\"none\"' style='display:none;position:fixed;inset:0;background:rgba(0,0,0,.6);padding:14px;overflow:auto'>"
                + "<div style='max-width:760px;margin:20px auto;background:#1a2232;border-radius:16px;padding:16px'>"
                + "<button class='b bgrn' style='float:right' onclick='document.getElementById(\"ov\").style.display=\"none\"'>Kapat</button>"
                + "<div id=ovc style='white-space:pre-wrap;word-break:break-all;font-family:ui-monospace,monospace;font-size:12px;color:#ecf0f6'></div></div></div>"
                + "<script>"
                + "var tab=0,data={};"
                + "function T(n){tab=n;for(var i=0;i<4;i++)document.getElementById('t'+i).className=i==n?'on':'';"
                + "document.getElementById('srow').className=n==1?'row':'row hide';draw();}"
                + "function rate(b){return b<1024?b+' B/s':b<1048576?(b/1024).toFixed(0)+' KB/s':(b/1048576).toFixed(1)+' MB/s';}"
                + "function sz(b){return b<1024?b+' B':b<1048576?(b/1024).toFixed(1)+' KB':b<1073741824?(b/1048576).toFixed(1)+' MB':(b/1073741824).toFixed(2)+' GB';}"
                + "function ago(t){var s=(Date.now()-t)/1000|0;return s<60?s+' sn':s<3600?(s/60|0)+' dk':(s/3600|0)+' sa';}"
                + "function esc(x){return (x+'').replace(/[&<>\"]/g,function(c){return{'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;'}[c];});}"
                + "function ctl(k,v,on){fetch('/ctl?'+k+'='+encodeURIComponent(v)+'&block='+(on?1:0)).then(load);}"
                + "function blockSite(){var v=document.getElementById('sin').value.trim();if(v){ctl('site',v,1);document.getElementById('sin').value='';}}"
                + "function load(){fetch('/api').then(function(r){return r.json();}).then(function(d){data=d;render();}).catch(function(){});}"
                + "function render(){var o=data;document.getElementById('st').textContent=o.on?o.status:'Kapalı';"
                + "var det=o.ssid?('Wi-Fi: '+esc(o.ssid)+'   Şifre: '+esc(o.pass)):'';"
                + "document.getElementById('det').innerHTML=det;"
                + "document.getElementById('sp').textContent=o.on?('↓ '+rate(o.dr)+'   ↑ '+rate(o.ur)+'   Σ '+sz(o.td+o.tu)):'';draw();}"
                + "function draw(){var o=data,h='';if(tab==0){var ds=o.devices||[];if(!ds.length)h='<div class=e>Bağlı cihaz yok</div>';"
                + "ds.forEach(function(c){h+=\"<div class=card><span class=dot style='color:\"+(c.blocked?'#ef4444':c.active?'#22c55e':'#8a97ad')+\"'>●</span>\"+"
                + "\"<div class=col><div class=nm style='color:\"+(c.blocked?'#ef4444':'#ecf0f6')+\"'>\"+esc(c.name)+(c.blocked?' ⛔':'')+\"</div>\"+"
                + "\"<div class=mt>\"+(c.info?'📱 '+esc(c.info)+'<br>':'')+esc(c.ip)+(c.mac?' • '+esc(c.mac):'')+\"</div>\"+"
                + "\"<div class=sp2 style='color:\"+(c.active?'#22c55e':'#8a97ad')+\"'>↓ \"+rate(c.dr)+' ↑ '+rate(c.ur)+' • Σ '+sz(c.down+c.up)+\"</div>\"+"
                + "(c.apps?\"<div class=ap>🧩 \"+esc(c.apps)+\"</div>\":'')+\"</div>\"+"
                + "\"<button class='b \"+(c.blocked?'bgrn':'bred')+\"' onclick=\\\"ctl('dev','\"+esc(c.key)+\"',\"+(c.blocked?0:1)+\")\\\">\"+(c.blocked?'Aç':'Kes')+\"</button></div>\";});}"
                + "else if(tab==1){var ss=o.sites||[];if(!ss.length)h='<div class=e>Site kaydı yok</div>';"
                + "ss.forEach(function(s){h+=\"<div class=card><div class=col><div class=nm style='font-size:15px' class=\"+(s.blocked?'strike':'')+\">\"+"
                + "(s.kind=='HTTPS'?'🔒 ':'🌐 ')+\"<span class='\"+(s.blocked?'strike':'')+\"'>\"+esc(s.host)+\"</span>\"+(s.count>1?' ×'+s.count:'')+\"</div>\"+"
                + "\"<div class=mt>\"+ago(s.time)+' önce • '+esc(s.dev)+(s.app?' • 🧩 '+esc(s.app):'')+\"</div></div>\"+"
                + "\"<button class='b \"+(s.blocked?'bgrn':'bred')+\"' onclick=\\\"ctl('site','\"+esc(s.host)+\"',\"+(s.blocked?0:1)+\")\\\">\"+(s.blocked?'Aç':'Engelle')+\"</button></div>\";});}"
                + "else if(tab==2){var ap={};(o.sites||[]).forEach(function(s){if(s.app){ap[s.app]=(ap[s.app]||0)+s.count;}});"
                + "var ks=Object.keys(ap).sort(function(a,b){return ap[b]-ap[a];});if(!ks.length)h='<div class=e>Uygulama yok</div>';"
                + "ks.forEach(function(k){h+=\"<div class=card><div class=col><div class=nm style='font-size:15px'>🧩 \"+esc(k)+\"</div><div class=mt>\"+ap[k]+\" istek</div></div></div>\";});}"
                + "else{var cs=o.caps||[];if(!cs.length)h='<div class=e>Şifresiz (HTTP) içerik yok.<br>HTTPS içeriği şifrelidir, görünmez.</div>';"
                + "cs.forEach(function(c){h+=\"<div class=card onclick=\\\"showCap(\"+c.i+\")\\\"><div class=col>\"+"
                + "\"<div class=nm style='font-size:14px'>\"+esc(c.method)+' '+(c.status?('<span style=color:#22c55e>'+c.status+'</span> '):'')+\"</div>\"+"
                + "\"<div class=mt>\"+esc(c.url)+\"</div>\"+"
                + "\"<div class=mt>\"+esc(c.dev)+' • '+ago(c.time)+' önce'+(c.type?' • '+esc(c.type.split(';')[0]):'')+' • '+sz(c.rlen)+\"</div></div></div>\";});}"
                + "document.getElementById('list').innerHTML=h;}"
                + "function showCap(i){fetch('/cap?i='+i).then(function(r){return r.json();}).then(function(d){if(!d.ok)return;"
                + "var t='▶ İSTEK\\n'+d.method+' '+d.url+'\\n\\n'+d.reqHeaders+'\\n\\n'+(d.reqBody||'(gövde yok)')+"
                + "'\\n\\n◀ CEVAP ('+d.status+')\\n'+d.respHeaders+'\\n\\n'+(d.respBody||'(gövde yok)');"
                + "document.getElementById('ovc').textContent=t;document.getElementById('ov').style.display='block';});}"
                + "load();setInterval(load,2000);"
                + "</script></body></html>";
    }
}
