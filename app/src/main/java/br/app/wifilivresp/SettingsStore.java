package br.app.wifilivresp;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.DateFormat;
import java.util.Date;

/** Minimal state. No HTTP payload, HAR, token, cookie or password is persisted. */
final class SettingsStore {
    private static final String FILE = "settings";
    private SettingsStore() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
    // Deliberately no phone number shipped in the APK. Existing installations retain their own local setting.
    static String phone(Context c) {
        try { return SecureStore.read(prefs(c), "settings", "phone", ""); }
        catch (RuntimeException unavailable) { return ""; }
    }
    static boolean savePhone(Context c, String phone) {
        return SecureStore.put(prefs(c), "settings", "phone", phone);
    }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static boolean preventive(Context c) { return prefs(c).getBoolean("preventive", false); }
    static int interval(Context c) {
        int minutes = prefs(c).getInt("interval_minutes", RecoveryPolicy.DEFAULT_MINUTES);
        return RecoveryPolicy.validMinutes(minutes) ? minutes : RecoveryPolicy.DEFAULT_MINUTES;
    }
    static void preventive(Context c, boolean value) {
        prefs(c).edit().putBoolean("preventive", value).remove("next_preventive").apply();
    }
    static void interval(Context c, int minutes) {
        if (!RecoveryPolicy.validMinutes(minutes)) throw new IllegalArgumentException();
        prefs(c).edit().putInt("interval_minutes", minutes).remove("next_preventive").apply();
    }
    static long schedulePreventive(Context c, long now) {
        long due = preventive(c) ? now + interval(c) * RecoveryPolicy.MINUTE : 0;
        prefs(c).edit().putLong("next_preventive", due).apply();
        return due;
    }
    static long lastSuccess(Context c) { return prefs(c).getLong("last_success", 0L); }
    static long lastAttempt(Context c) { return prefs(c).getLong("last_attempt", 0L); }
    static long retryAfter(Context c) { return prefs(c).getLong("retry_after", 0L); }
    static long nextPreventive(Context c) { return prefs(c).getLong("next_preventive", 0L); }
    static int failures(Context c) { return prefs(c).getInt("failures", 0); }
    static String phase(Context c) { return prefs(c).getString("phase", "stopped"); }
    static String status(Context c) { return prefs(c).getString("status", "Pronto para iniciar."); }
    static String history(Context c) { return prefs(c).getString("history", ""); }
    static int sessionSuccess(Context c) { return prefs(c).getInt("session_success", 0); }
    static int sessionAttempts(Context c) { return prefs(c).getInt("session_attempts", 0); }
    static int sessionFailures(Context c) { return prefs(c).getInt("session_failures", 0); }
    static int totalSuccess(Context c) { return prefs(c).getInt("total_success", 0); }
    static long sessionStarted(Context c) { return prefs(c).getLong("session_started", 0); }

    static void enabled(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("enabled", false) == on) return;
        SharedPreferences.Editor e = p.edit().putBoolean("enabled", on);
        if (on) {
            e.remove("next_preventive").putLong("session_started", System.currentTimeMillis())
                .putInt("session_success", 0).putInt("session_attempts", 0)
                .putInt("session_failures", 0).putString("history", "")
                .putString("phase", "monitoring");
        } else {
            e.putString("phase", "stopped");
        }
        e.apply();
    }

    static void markAttempt(Context c) {
        SharedPreferences p = prefs(c);
        p.edit().putLong("last_attempt", System.currentTimeMillis())
            .putInt("session_attempts", p.getInt("session_attempts", 0) + 1).apply();
    }
    static void deferLogin(Context c, long until) {
        prefs(c).edit().putLong("retry_after", Math.max(until, retryAfter(c))).apply();
    }
    static void markSuccess(Context c) {
        long now = System.currentTimeMillis();
        long nextPreventiveAt = preventive(c) ? now + interval(c) * RecoveryPolicy.MINUTE : 0;
        SharedPreferences p = prefs(c);
        p.edit().putLong("last_success", now)
            .putLong("next_preventive", nextPreventiveAt)
            .putInt("failures", 0).putLong("retry_after", 0)
            .putInt("session_success", p.getInt("session_success", 0) + 1)
            .putInt("total_success", p.getInt("total_success", 0) + 1).apply();
    }
    static void markFailure(Context c, long retryAfterTime) {
        SharedPreferences p = prefs(c);
        p.edit().putInt("failures", Math.min(10, p.getInt("failures", 0) + 1))
            .putInt("session_failures", p.getInt("session_failures", 0) + 1)
            .putLong("retry_after", Math.max(retryAfterTime, retryAfter(c))).apply();
    }

    /** Bounded deduplicated event history: at most 8 lines and 1200 characters. */
    static synchronized boolean status(Context c, String phase, String message, boolean recordEvent) {
        SharedPreferences p = prefs(c);
        String previous = p.getString("status_raw", "");
        String previousPhase = p.getString("phase", "");
        if (previous.equals(message) && previousPhase.equals(phase)) return false;
        SharedPreferences.Editor e = p.edit().putString("phase", phase)
            .putString("status_raw", message).putString("status", message);
        if (recordEvent && !previous.equals(message)) {
            String timestamp = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date());
            String[] existing = p.getString("history", "").split("\n");
            StringBuilder bounded = new StringBuilder(timestamp).append("  ").append(message);
            for (int i = 0; i < existing.length && i < 7 && bounded.length() < 1000; i++) {
                if (!existing[i].isEmpty()) bounded.append('\n').append(existing[i]);
            }
            if (bounded.length() > 1200) bounded.setLength(1200);
            e.putString("history", bounded.toString());
        }
        e.apply();
        return true;
    }

    static void status(Context c, String message) {
        status(c, phase(c), message, true);
    }
}
