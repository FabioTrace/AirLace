package br.app.wifilivresp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** User-initiated, bounded, private diagnostic capture. Never receives raw request data. */
final class DiagnosticLog {
    static final String FILE_NAME = "linkkeep-diagnostic.txt";
    private static final String PREF = "linkkeep_diagnostic";
    private static final long MAX_DURATION_MS = 180L * 60_000L;
    private static final int MAX_BYTES = 96 * 1024;
    private DiagnosticLog() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
    private static File file(Context c) { return new File(c.getFilesDir(), FILE_NAME); }

    static synchronized void start(Context c, int minutes) throws IOException {
        if (minutes < 1 || minutes > 180) throw new IllegalArgumentException("duration");
        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        prefs(c).edit().putBoolean("active", true).putLong("started_at", now)
                .putLong("started_elapsed", elapsed).putLong("duration_ms", minutes * 60_000L)
                .commit();
        try (FileOutputStream out = new FileOutputStream(file(c), false)) {
            out.write(("AirLace v"+UpdateChecks.version(c)+" diagnostic (local-only)\n"
                    + "Timing: local timestamp and monotonic offset from start\n"
                    + "Privacy: no phone, SSID, IP, MAC, cookie, token, query or notification text\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        write(c, "SESSION_START", "duration_min=" + minutes + " sdk=" + Build.VERSION.SDK_INT);
    }

    static synchronized boolean isActive(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("active", false)) return false;
        long began = p.getLong("started_elapsed", -1);
        long duration = p.getLong("duration_ms", 0);
        long elapsed = SystemClock.elapsedRealtime();
        long startedWall = p.getLong("started_at", 0);
        boolean expired = began < 0 || elapsed < began || duration <= 0
                || duration > MAX_DURATION_MS || elapsed - began >= duration
                || System.currentTimeMillis() - startedWall >= duration;
        if (expired) {
            write(c, "SESSION_END", "reason=duration_or_restart");
            p.edit().putBoolean("active", false).commit();
            return false;
        }
        return true;
    }

    static synchronized long remainingMs(Context c) {
        if (!isActive(c)) return 0;
        SharedPreferences p = prefs(c);
        return Math.max(0, p.getLong("duration_ms", 0)
                - (SystemClock.elapsedRealtime() - p.getLong("started_elapsed", 0)));
    }

    static synchronized void stop(Context c) {
        if (!isActive(c)) return;
        write(c, "SESSION_END", "reason=user");
        prefs(c).edit().putBoolean("active", false).commit();
    }

    static synchronized void event(Context c, String code, String detail) {
        if (!isActive(c)) return;
        // Callers must supply only fixed event names and sanitized enumerations/numbers.
        write(c, code, detail);
    }

    static synchronized void event(Context c, String code) { event(c, code, ""); }

    private static void write(Context c, String code, String detail) {
        try {
            long since = Math.max(0, SystemClock.elapsedRealtime()
                    - prefs(c).getLong("started_elapsed", SystemClock.elapsedRealtime()));
            String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date());
            String line = when + " +" + since + "ms " + code
                    + (detail.isEmpty() ? "" : " " + detail) + "\n";
            byte[] data = line.getBytes(StandardCharsets.UTF_8);
            File target = file(c);
            if (target.length() + data.length > MAX_BYTES) rotate(target);
            try (FileOutputStream out = new FileOutputStream(target, true)) { out.write(data); }
        } catch (IOException ignored) { /* diagnostic failures must not interrupt auth */ }
    }

    private static void rotate(File file) throws IOException {
        if (!file.exists()) return;
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            byte[] all = out.toByteArray();
            int start = Math.max(0, all.length - MAX_BYTES / 2);
            while (start < all.length && all[start] != '\n') start++;
            if (start < all.length) start++;
            try (FileOutputStream dest = new FileOutputStream(file, false)) {
                dest.write("[older events rotated; tail retained]\n".getBytes(StandardCharsets.UTF_8));
                if (start < all.length) dest.write(all, start, all.length - start);
            }
        }
    }

    static boolean hasLog(Context c) { File f = file(c); return f.isFile() && f.length() > 0; }
    static File logFile(Context c) { return file(c); }
}
