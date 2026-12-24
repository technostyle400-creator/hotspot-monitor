package com.hotspot.monitor;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** Root (su) komutları. Root yoksa her şey null/false döner. */
public final class Root {
    private Root() {}

    private static volatile Boolean available;

    /** İlk çağrıda su izni istenir (Magisk penceresi). Ana thread'den çağırmayın. */
    public static boolean available() {
        if (available == null) {
            String out = run("id");
            available = out != null && out.contains("uid=0");
        }
        return available;
    }

    public static boolean known() { return available != null; }

    /** Komutu root olarak çalıştırır; başarılıysa çıktıyı, değilse null döner. */
    public static String run(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] b = new byte[4096];
                    for (int n; (n = in.read(b)) != -1; ) bo.write(b, 0, n);
                } catch (Exception ignored) {}
            });
            reader.start();
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroy(); return null; }
            reader.join(1000);
            return p.exitValue() == 0 ? bo.toString("UTF-8") : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
