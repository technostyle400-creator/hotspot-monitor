package com.hotspot.monitor;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP/HTTPS proxy. Bağlı cihazların trafiği bu proxy üzerinden telefonun internetine çıkar.
 * HTTPS içeriği şifreli kalır; sadece hangi siteye (alan adı) gidildiği görülür.
 */
public final class ProxyServer {
    private final int port;
    private volatile ServerSocket server;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public ProxyServer(int port) { this.port = port; }

    public void start() throws IOException {
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port), 128);
        server = ss;
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    Socket s = ss.accept();
                    pool.execute(() -> handle(s));
                } catch (IOException e) {
                    if (ss.isClosed()) break;
                }
            }
        }, "proxy-accept");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        pool.shutdownNow();
    }

    private void handle(Socket client) {
        String ip = client.getInetAddress().getHostAddress();
        Monitor.Client c = Monitor.client(ip);
        c.active.incrementAndGet();
        c.total.incrementAndGet();
        Socket upstream = null;
        long startMs = System.currentTimeMillis();
        String logHost = null, logKind = null, logUa = null;
        java.util.concurrent.atomic.AtomicLong sent = new java.util.concurrent.atomic.AtomicLong();
        java.util.concurrent.atomic.AtomicLong received = new java.util.concurrent.atomic.AtomicLong();
        try {
            client.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(client.getInputStream());
            OutputStream out = client.getOutputStream();
            String first = readLine(in);
            if (first == null || first.isEmpty()) return;
            String[] parts = first.split(" ");
            if (parts.length < 3) return;
            String method = parts[0], target = parts[1], version = parts[2];
            List<String> headers = new ArrayList<>();
            int total = 0;
            for (String h; (h = readLine(in)) != null && !h.isEmpty(); ) {
                total += h.length();
                if (total > 64 * 1024) return;
                headers.add(h);
            }
            String ua = null;
            for (String h : headers)
                if (h.regionMatches(true, 0, "User-Agent:", 0, 11)) { ua = h.substring(11).trim(); break; }

            if (method.equalsIgnoreCase("CONNECT")) {
                String host = target; int p = 443;
                int idx = target.lastIndexOf(':');
                if (idx > 0 && !target.endsWith("]")) {
                    host = target.substring(0, idx);
                    p = Integer.parseInt(target.substring(idx + 1));
                }
                if (host.startsWith("[")) host = host.substring(1, host.length() - 1);
                Monitor.visit(ip, host, "HTTPS", ua);
                logHost = host; logKind = "HTTPS"; logUa = ua;
                upstream = new Socket();
                upstream.connect(new InetSocketAddress(host, p), 15_000);
                out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                pipe(client, in, upstream, c, sent, received);
                return;
            }

            if (target.startsWith("/")) { // proxy'nin kendisine gelen istek
                serveLocal(out, target);
                return;
            }

            URI u = new URI(target);
            String host = u.getHost();
            if (host == null) return;
            int p = u.getPort() == -1 ? 80 : u.getPort();
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            if (u.getRawQuery() != null) path += "?" + u.getRawQuery();
            Monitor.visit(ip, host, "HTTP", ua);
            logHost = host; logKind = "HTTP"; logUa = ua;
            upstream = new Socket();
            upstream.connect(new InetSocketAddress(host, p), 15_000);
            StringBuilder req = new StringBuilder();
            req.append(method).append(' ').append(path).append(' ').append(version).append("\r\n");
            for (String h : headers) {
                String lower = h.toLowerCase();
                if (lower.startsWith("proxy-") || lower.startsWith("connection:") || lower.startsWith("keep-alive:")) continue;
                req.append(h).append("\r\n");
            }
            req.append("Connection: close\r\n\r\n");
            byte[] head = req.toString().getBytes(StandardCharsets.ISO_8859_1);
            upstream.getOutputStream().write(head);
            c.up.addAndGet(head.length);
            sent.addAndGet(head.length);
            pipe(client, in, upstream, c, sent, received);
        } catch (Exception ignored) {
        } finally {
            c.active.decrementAndGet();
            c.lastSeen = System.currentTimeMillis();
            closeQuietly(client);
            closeQuietly(upstream);
            if (logHost != null) {
                String app = AppDetector.fromHost(logHost);
                if (app == null) app = AppDetector.fromUserAgent(logUa);
                TrafficLog.connection(startMs, ip, logHost, logKind, app, c.deviceInfo, sent.get(), received.get());
            }
        }
    }

    private void pipe(Socket client, InputStream clientIn, Socket upstream, Monitor.Client c,
                      java.util.concurrent.atomic.AtomicLong sent,
                      java.util.concurrent.atomic.AtomicLong received) throws IOException {
        client.setSoTimeout(300_000);
        upstream.setSoTimeout(300_000);
        InputStream upIn = upstream.getInputStream();
        OutputStream upOut = upstream.getOutputStream();
        OutputStream clientOut = client.getOutputStream();
        pool.execute(() -> {
            try { copy(clientIn, upOut, c, true, sent); } catch (IOException ignored) {}
            try { upstream.shutdownOutput(); } catch (IOException ignored) {}
        });
        try { copy(upIn, clientOut, c, false, received); } catch (IOException ignored) {}
    }

    private static void copy(InputStream in, OutputStream out, Monitor.Client c, boolean upload,
                             java.util.concurrent.atomic.AtomicLong counter) throws IOException {
        byte[] buf = new byte[16 * 1024];
        for (int n; (n = in.read(buf)) != -1; ) {
            out.write(buf, 0, n);
            out.flush();
            if (upload) c.up.addAndGet(n); else c.down.addAndGet(n);
            counter.addAndGet(n);
            c.lastSeen = System.currentTimeMillis();
        }
    }

    private void serveLocal(OutputStream out, String path) throws IOException {
        String ipHost = HotspotService.ownerIp;
        String body, type;
        if (path.startsWith("/proxy.pac") || path.startsWith("/wpad.dat")) {
            type = "application/x-ns-proxy-autoconfig";
            body = "function FindProxyForURL(url, host) { return \"PROXY " + ipHost + ":" + port + "\"; }";
        } else {
            type = "text/html; charset=utf-8";
            body = "<html><body style='font-family:sans-serif'><h2>Hotspot Monitor</h2>"
                    + "<p>Wi-Fi ayarlarında proxy olarak <b>" + ipHost + "</b> port <b>" + port + "</b> girin,<br>"
                    + "ya da otomatik proxy (PAC) adresi: <b>http://" + ipHost + ":" + port + "/proxy.pac</b></p></body></html>";
        }
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') bo.write(b);
            if (bo.size() > 16 * 1024) throw new IOException("line too long");
        }
        if (b == -1 && bo.size() == 0) return null;
        return bo.toString("ISO-8859-1");
    }

    private static void closeQuietly(Socket s) {
        try { if (s != null) s.close(); } catch (IOException ignored) {}
    }
}
