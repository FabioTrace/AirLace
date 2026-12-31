package br.app.wifilivresp;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** One instance per monitor. All window times use elapsedRealtime, never wall time. */
final class RecoveryPolicy {
    static final long MINUTE = 60_000L;
    static final long WINDOW = 2 * MINUTE;
    static final long PROBE = 5_000L;
    static final long WATCHDOG = 10 * MINUTE;
    static final long MIN_GAP = 12_000L;
    static final int DEFAULT_MINUTES = 45;
    private static final int MAX_ATTEMPTS = 4;
    private long end = -1L;
    private int attempts;

    void disconnectedOrOnline() {
        end = -1L;
        attempts = 0;
    }

    void blocked(long elapsed) {
        if (end < 0) end = elapsed + WINDOW;
    }

    long remaining(long elapsed) { return Math.max(0, end - elapsed); }
    boolean recovering(long elapsed) { return remaining(elapsed) > 0; }
    boolean started() { return end >= 0; }

    // A new Wi-Fi event may wake probes early. It never overrides a server pause.
    long waitForLogin(long elapsed, long now, long lastAttempt, long retryAfter) {
        long pause = Math.max(0, retryAfter - now);
        long age = now - lastAttempt;
        if (lastAttempt > 0 && age >= 0) pause = Math.max(pause, MIN_GAP - age);
        if (recovering(elapsed) && attempts >= MAX_ATTEMPTS)
            pause = Math.max(pause, remaining(elapsed));
        return pause;
    }

    void attempted() { attempts++; }

    // Count from the end of an operation. A slow response cannot trigger a burst.
    long retryDelay(long elapsed, int failures, boolean transientError,
                    int code, long retryAfterMs) {
        long delay;
        if (code == 403 || code == 429) {
            delay = 60 * MINUTE;
        } else if (transientError && recovering(elapsed) && attempts < MAX_ATTEMPTS) {
            delay = attempts <= 1 ? 20_000L : attempts == 2 ? 30_000L : 45_000L;
        } else if (transientError) {
            // Rapid attempts count as one episode when entering slow recovery.
            delay = Math.min(30 * MINUTE, WINDOW * (1L << Math.min(4, Math.max(0, failures - 3))));
        } else {
            delay = Math.min(30 * MINUTE, 3 * MINUTE * (1L << Math.min(4, Math.max(0, failures))));
        }
        return Math.max(delay, retryAfterMs);
    }

    long nextProbe(long elapsed, long loginWait) {
        if (recovering(elapsed)) return Math.min(PROBE, remaining(elapsed));
        // Once the window ends, check slowly even if the portal limits registrations.
        return loginWait > 0 ? Math.min(WATCHDOG, loginWait) : WINDOW;
    }

    static boolean validMinutes(int minutes) { return minutes >= 5 && minutes <= 1440; }

    static long onlineDelay(long now, long due, long wait, int androidChecks) {
        long delay = WATCHDOG;
        if (androidChecks == 1) delay = 15_000L;
        if (androidChecks == 2) delay = 45_000L;
        if (due > 0) delay = Math.min(delay, Math.max(wait, due - now));
        return Math.max(1_000L, delay);
    }

    static long serverDelay(String value, long now) {
        if (value == null) return 0L;
        String v = value.trim();
        try {
            long seconds = Long.parseLong(v);
            if (seconds <= 0) return 0L;
            return Math.min(seconds, (Long.MAX_VALUE - now) / 1000L) * 1000L;
        } catch (NumberFormatException ignored) {
            try {
                return Math.max(0L, ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli() - now);
            } catch (RuntimeException invalid) { return 0L; }
        }
    }
}
