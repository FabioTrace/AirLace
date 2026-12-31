package br.app.wifilivresp;

/** Deterministic timing tests without network requests or Android runtime. */
public final class RecoveryPolicyTest {
    private static int count;
    private static void eq(String name, long expected, long result) {
        if (result != expected)
            throw new AssertionError(name + " expected " + expected + " got " + result);
        count++;
    }

    public static void main(String[] args) {
        RecoveryPolicy p = new RecoveryPolicy();
        long epoch = 1_800_000_000_000L;
        p.blocked(0);
        eq("immediate first login", 0, p.waitForLogin(0, epoch, 0, 0));
        p.blocked(70_000);
        eq("callback never extends window", 50_000, p.remaining(70_000));
        eq("short final wait", 500, p.nextProbe(119_500, 60_000));
        eq("two minutes is exclusive", 0, p.remaining(120_000));
        p.blocked(125_000);
        eq("no endless fast restart", 0, p.remaining(125_000));
        eq("slow fallback", 120_000, p.nextProbe(125_000, 0));
        p.disconnectedOrOnline();
        eq("success stops fast polling", 0, p.remaining(10_000));
        p.blocked(20_000);
        eq("reconnection starts fresh", 120_000, p.remaining(20_000));
        eq("recent success preserves minimum gap", 8_000,
                p.waitForLogin(20_000, epoch, epoch - 4_000, 0));
        eq("clock correction cannot lock forever", 0,
                p.waitForLogin(20_000, epoch, epoch + 60_000, 0));
        eq("persisted pause after reconnect", 60_000,
                p.waitForLogin(20_000, epoch, epoch - 50_000, epoch + 60_000));
        eq("probes continue during pause", 5000, p.nextProbe(20_000, 60_000));
        eq("server 403", 3_600_000, p.retryDelay(20_000, 0, false, 403, 0));
        eq("server 429", 3_600_000, p.retryDelay(20_000, 0, true, 429, 0));
        eq("longer server delay", 7_200_000, p.retryDelay(20_000, 0, true, 429, 7_200_000));
        eq("seconds", 70_000, RecoveryPolicy.serverDelay("70", epoch));
        eq("HTTP date", 80_000, RecoveryPolicy.serverDelay("Thu, 1 Jan 1970 00:01:20 GMT", 0));
        eq("bad header", 0, RecoveryPolicy.serverDelay("not a date", epoch));
        eq("missing header", 0, RecoveryPolicy.serverDelay(null, epoch));
        eq("changed form gets long pause", 180_000, p.retryDelay(20_000, 0, false, -1, 0));
        // Simulate a complete window. Each operation occupies two seconds and
        // all timers are measured only after that operation returns.
        p.disconnectedOrOnline();
        p.blocked(0);
        long t = 0, last = 0, retry = 0;
        int attempts = 0;
        long[] expected = {0, 22_000, 54_000, 101_000};
        while (t < 120_000L) {
            if (p.waitForLogin(t, epoch + t, last, retry) == 0) {
                eq("sequential login", expected[attempts], t);
                p.attempted();
                last = epoch + t;
                t += 2000;
                retry = epoch + t + p.retryDelay(t, attempts++, true, 503, 0);
            }
            t += p.nextProbe(t, retry - epoch - t);
        }
        eq("deadline", 120_000, t);
        eq("max four attempts", 4, attempts);
        eq("manual event cannot add a fifth", 10_000,
                p.waitForLogin(110_000, epoch + 110_000, 0, 0));
        eq("cooldown after final failure", 103_000, p.nextProbe(t, retry - epoch - t));
        eq("healthy fallback", 600_000, RecoveryPolicy.onlineDelay(epoch, 0, 0, 0));
        eq("custom preventive sooner", 60_000, RecoveryPolicy.onlineDelay(epoch, epoch + 60_000, 0, 0));
        eq("preventive respects pause", 80_000, RecoveryPolicy.onlineDelay(epoch, epoch - 5, 80_000, 0));
        eq("pending Android check", 15_000, RecoveryPolicy.onlineDelay(epoch, 0, 0, 1));
        eq("stop Android polling", 600_000, RecoveryPolicy.onlineDelay(epoch, 0, 0, 3));
        for (int n : new int[]{5, 45, 300, 1440}) eq("valid minutes", 1, RecoveryPolicy.validMinutes(n) ? 1 : 0);
        for (int n : new int[]{-1, 0, 4, 1441}) eq("invalid minutes", 0, RecoveryPolicy.validMinutes(n) ? 1 : 0);
        System.out.println("RecoveryPolicy: " + count + " checks passed");
    }
}
