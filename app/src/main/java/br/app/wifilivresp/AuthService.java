package br.app.wifilivresp;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/**
 * Foreground service: login is triggered by Wi-Fi changes or direct connectivity probes,
 * never by opening a WebView or another app. All HTTP traffic is pinned to the Wi-Fi Network.
 */
public final class AuthService extends Service {
    static volatile Network upstream;
    private void shareNetwork(Network network) {
        if (java.util.Objects.equals(network, upstream)) return;
        upstream = network;
        ShareService.changed();
    }
    static final String ACTION_START = "br.app.wifilivresp.START";
    static final String ACTION_CHECK = "br.app.wifilivresp.CHECK";
    static final String ACTION_SETTINGS = "br.app.wifilivresp.SETTINGS";
    static final String ACTION_NETWORKS_CHANGED = "br.app.wifilivresp.NETWORKS_CHANGED";
    static final String ACTION_LOGIN_NOW = "br.app.wifilivresp.LOGIN_NOW";
    static final String ACTION_STOP = "br.app.wifilivresp.STOP";
    /** One explicit action from the persistent notification stops all background work. */
    static final String ACTION_STOP_ALL = "br.app.wifilivresp.STOP_ALL";
    static final String ACTION_DIAGNOSTIC_START = "br.app.wifilivresp.DIAG_START";
    static final String ACTION_DIAGNOSTIC_STOP = "br.app.wifilivresp.DIAG_STOP";
    private static final String CHANNEL = "wifi_livre_monitor";
    private static final int NOTIFICATION_ID = 2511;
    // The main looper owns all state and timers. Only blocking I/O runs on the worker.
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final RecoveryPolicy policy = new RecoveryPolicy();
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback callback;
    private boolean observing, alarmSet;
    private boolean shuttingDown;
    private PortalClient activeClient;
    private Network observedWifi, target;
    private String observedSsid = "", targetSsid = "";
    private final java.util.Map<Network,String> wifiIdentities = new java.util.HashMap<>();
    private boolean captiveAdvertised, validatedAdvertised;
    private boolean manualQueued, eventQueued, waitingForWifi;
    private long pendingUntil, nextElapsed;
    private int androidChecks;
    private PowerManager.WakeLock wake;
    private boolean locationActive;
    private Notification currentNotification;
    private long lastReevaluationElapsed;
    private boolean lastReportWorking;
    private String notificationText = "";
    private boolean foregroundStarted;
    private boolean screenReceiverRegistered;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))
                DiagnosticLog.event(context, "DISPLAY", "screen=OFF");
            else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()))
                DiagnosticLog.event(context, "DISPLAY", "screen=ON");
        }
    };
    private final Runnable diagnosticDeadline = new Runnable() {
        @Override public void run() {
            if (DiagnosticLog.isActive(AuthService.this)) {
                handler.postDelayed(this, Math.min(30_000L,
                        Math.max(1000L, DiagnosticLog.remainingMs(AuthService.this))));
            } else {
                PortalNotificationObserver.suspendIfConnected();
                if (!SettingsStore.enabled(AuthService.this)) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
            }
        }
    };
    private final Runnable poll = () -> check(false);
    private final Runnable onEvent = () -> check(false);

    static void launch(Context c, String action) {
        Intent i = new Intent(c, AuthService.class).setAction(action)
                .putExtra("from_activity", c instanceof android.app.Activity);
        if (ACTION_STOP.equals(action) || ACTION_STOP_ALL.equals(action)) c.startService(i);
        else c.startForegroundService(i);
    }

    @Override public void onCreate() {
        super.onCreate();
        cm = (ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        NotificationManager notifications = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                "AirLace - monitoramento", NotificationManager.IMPORTANCE_LOW));
        notifyState("Monitoramento inicializado");
        registerWifiEvents();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        try { registerReceiver(screenReceiver, filter); screenReceiverRegistered = true; }
        catch (Exception ignored) { DiagnosticLog.event(this, "DISPLAY", "receiver_unavailable"); }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP_ALL.equals(action)) return stopAllOperations();
        boolean collecting = DiagnosticLog.isActive(this);
        DiagnosticLog.event(this, "SERVICE", "action=" + classifyAction(action)
                + " monitor=" + SettingsStore.enabled(this));
        handler.removeCallbacks(diagnosticDeadline);
        if (collecting) {
            handler.postDelayed(diagnosticDeadline,
                    Math.min(30_000L, Math.max(1000L, DiagnosticLog.remainingMs(this))));
        }
        if (!SettingsStore.enabled(this)) {
            LinkCore.data(this).edit().putBoolean("auto_share",false).commit();
            stopService(new Intent(this, ShareService.class));
            leaveNetwork();
            SettingsStore.status(this, "stopped", "Monitoramento pausado.", false);
            if (collecting) {
                notifyState("Diagnostico de rede em andamento");
                return START_NOT_STICKY;
            }
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && intent.getBooleanExtra("from_activity", false))
            enableSsidAccess();
        if (ACTION_DIAGNOSTIC_START.equals(action) || ACTION_DIAGNOSTIC_STOP.equals(action)) {
            if (collecting) snapshotCurrentWiFi();
            else PortalNotificationObserver.suspendIfConnected();
            if (activeClient == null && nextElapsed == 0) check(false);
            return START_STICKY;
        }
        if (ACTION_NETWORKS_CHANGED.equals(action)) {
            leaveNetwork();
            check(false);
        } else if (ACTION_SETTINGS.equals(action)) {
            if (target != null && "online".equals(SettingsStore.phase(this))) {
                long now = System.currentTimeMillis();
                long due = NetworkProfiles.builtin(targetSsid) ? SettingsStore.schedulePreventive(this, now) : 0;
                schedule(RecoveryPolicy.onlineDelay(now, due, loginWait(), androidChecks), true);
            } else if (activeClient == null && nextElapsed == 0) check(false);
        } else if (ACTION_START.equals(action) || ACTION_LOGIN_NOW.equals(action)) {
            check(ACTION_LOGIN_NOW.equals(action));
        } else if (nextElapsed == 0 || nextElapsed <= SystemClock.elapsedRealtime()) {
            check(false);
        }
        return START_STICKY;
    }

    /** This is a deliberate user stop, not a force-stop or data erasure. */
    private int stopAllOperations() {
        shuttingDown = true;
        LinkCore.data(this).edit().putBoolean("auto_share",false).commit();
        stopService(new Intent(this, ShareService.class));
        ReceiveService.disable(this);
        stopService(new Intent(this, ReceiveService.class));
        DiagnosticLog.event(this, "USER_STOP", "source=notification");
        DiagnosticLog.stop(this); // Retain the collected log for manual export later.
        PortalNotificationObserver.suspendIfConnected();
        SettingsStore.enabled(this, false); // Also prevents boot receiver restarting the app.
        SettingsStore.preventive(this, false);
        // Synchronous persistence prevents boot from resuming work after process death.
        SettingsStore.prefs(this).edit().putBoolean("enabled", false)
                .putBoolean("preventive", false).commit();
        leaveNetwork();
        handler.removeCallbacksAndMessages(null);
        PortalNotificationObserver.suspendIfConnected();
        SettingsStore.status(this, "stopped", "AirLace encerrado. Para retomar, abra o aplicativo.", true);
        stopForeground(STOP_FOREGROUND_REMOVE);
        try { ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(NOTIFICATION_ID); }
        catch (RuntimeException ignored) { }
        stopSelf();
        return START_NOT_STICKY;
    }

    private static String classifyAction(String action) {
        if (ACTION_LOGIN_NOW.equals(action)) return "manual_login";
        if (ACTION_START.equals(action)) return "monitor_start";
        if (ACTION_STOP.equals(action)) return "monitor_stop";
        if (ACTION_STOP_ALL.equals(action)) return "stop_everything";
        if (ACTION_CHECK.equals(action)) return "periodic_check";
        if (ACTION_SETTINGS.equals(action)) return "interval_changed";
        if (ACTION_NETWORKS_CHANGED.equals(action)) return "network_profiles_changed";
        if (ACTION_DIAGNOSTIC_START.equals(action)) return "diagnostic_start";
        if (ACTION_DIAGNOSTIC_STOP.equals(action)) return "diagnostic_stop";
        return "system_restart";
    }
    @Override public IBinder onBind(Intent i) { return null; }

    /** INCLUDE_LOCATION_INFO is essential on Android 12+ to obtain a Wi-Fi SSID in callbacks. */
    private final class WifiCallback extends ConnectivityManager.NetworkCallback {
        WifiCallback() { super(); }
        @android.annotation.TargetApi(31)
        WifiCallback(int flags) { super(flags); }
        @Override public void onAvailable(Network n) {
            if (shuttingDown) return;
            if (target != null && !n.equals(target)) return;
            if (!n.equals(observedWifi)) {
                observedWifi = n;
                observedSsid = "";
                captiveAdvertised = validatedAdvertised = false;
            }
            DiagnosticLog.event(AuthService.this, "WIFI_EVENT", "type=AVAILABLE");
            if (target == null) eventAfter(500);
        }
        @Override public void onLost(Network n) {
            if (shuttingDown) return;
            wifiIdentities.remove(n);
            if (n.equals(observedWifi)) {
                observedWifi = null;
                observedSsid = "";
                captiveAdvertised = validatedAdvertised = false;
            }
            DiagnosticLog.event(AuthService.this, "WIFI_EVENT", "type=LOST");
            if (n.equals(target)) leaveNetwork();
            if (target == null) eventAfter(300);
        }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
            if (shuttingDown || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return;
            String ssid = "";
            if (Build.VERSION.SDK_INT >= 29 && caps.getTransportInfo() instanceof WifiInfo)
                ssid = normalizeSsid(((WifiInfo)caps.getTransportInfo()).getSSID());
            if (ssid.isEmpty()) wifiIdentities.remove(n); else wifiIdentities.put(n,ssid);
            if (target != null && !n.equals(target)) return;
            boolean fresh = !n.equals(observedWifi);
            boolean identityChanged = fresh || !ssid.equals(observedSsid);
            observedWifi = n;
            if (identityChanged) observedSsid = ssid;
            if (n.equals(target) && identityChanged && !targetSsid.equals(ssid)
                    && (Build.VERSION.SDK_INT >= 31 || !ssid.isEmpty())) leaveNetwork();
            boolean captive = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
            boolean validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            boolean lost = validatedAdvertised && !validated;
            boolean newPortal = captive && !captiveAdvertised;
            if (n.equals(target) && (lost || newPortal)) shareNetwork(null);
            boolean gained = validated && !validatedAdvertised;
            boolean changed = captive != captiveAdvertised || validated != validatedAdvertised;
            captiveAdvertised = captive;
            validatedAdvertised = validated;
            if (changed || identityChanged) {
                DiagnosticLog.event(AuthService.this, "ANDROID_CAPS",
                        "captive=" + captive + " validated=" + validated
                        + " internet=" + caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        + " target_ssid=" + NetworkProfiles.allowed(AuthService.this, observedSsid)
                        + " ssid_visible=" + !observedSsid.isEmpty());
            }
            if (lost || newPortal || (identityChanged && target == null)
                    || (gained && (policy.started() || androidChecks > 0))) eventAfter(250);
        }
    }

    private void snapshotCurrentWiFi() {
        Network wifi = wifiNetwork();
        if (wifi == null) {
            DiagnosticLog.event(this, "WIFI_SNAPSHOT", "connected=false");
            return;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(wifi);
        String ssid = connectedSsid(wifi);
        DiagnosticLog.event(this, "WIFI_SNAPSHOT", "connected=true"
                + " target_ssid=" + NetworkProfiles.allowed(this, ssid)
                + " ssid_visible=" + !ssid.isEmpty()
                + " captive=" + (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
                + " validated=" + (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)));
    }

    private void registerWifiEvents() {
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
        try {
            callback = Build.VERSION.SDK_INT >= 31
                    ? new WifiCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO)
                    : new WifiCallback();
            cm.registerNetworkCallback(req, callback, handler);
            observing = true;
            DiagnosticLog.event(this, "WIFI_OBSERVER", "registered=true location_flag=" + (Build.VERSION.SDK_INT >= 31));
        } catch (SecurityException denied) {
            // Keep the connectivity callbacks even if the device redacts the SSID.
            try {
                callback = new WifiCallback();
                cm.registerNetworkCallback(req, callback, handler);
                observing = true;
                DiagnosticLog.event(this, "WIFI_OBSERVER", "registered=true location_flag=false");
            } catch (Exception ignored) {
                note("monitoring", "Eventos Wi-Fi indisponiveis; verificacoes periodicas continuam.", true);
            }
        } catch (Exception e) {
            note("monitoring", "Eventos Wi-Fi indisponiveis; verificacoes periodicas continuam.", true);
        }
    }

    private boolean monitoring() {
        return !shuttingDown && SettingsStore.enabled(this);
    }

    private void eventAfter(long delay) {
        if (!monitoring()) return;
        handler.removeCallbacks(onEvent);
        handler.postDelayed(onEvent, delay);
    }

    private PendingIntent alarmIntent() {
        return PendingIntent.getBroadcast(this, 2521,
                new Intent(this, AlarmReceiver.class).setAction(ACTION_CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void cancelTimer() {
        handler.removeCallbacks(poll);
        if (alarmSet) {
            try { getSystemService(AlarmManager.class).cancel(alarmIntent()); }
            catch (RuntimeException ignored) { }
        }
        alarmSet = false;
        nextElapsed = 0;
    }

    /** A single deadline. Fast probes never request a succession of idle alarms. */
    private void schedule(long delay, boolean wakeFromIdle) {
        cancelTimer();
        if (!monitoring()) return;
        delay = Math.max(250L, delay);
        nextElapsed = SystemClock.elapsedRealtime() + delay;
        handler.postDelayed(poll, delay);
        if (wakeFromIdle) {
            try {
                getSystemService(AlarmManager.class).setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, nextElapsed, alarmIntent());
                alarmSet = true;
            } catch (RuntimeException ignored) { }
        }
    }

    private void keepAwake(long duration) {
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "AirLace:recovery");
            wake.setReferenceCounted(false);
        }
        wake.acquire(duration);
    }

    private void releaseWake() {
        if (wake != null && wake.isHeld()) wake.release();
    }

    private void leaveNetwork() {
        shareNetwork(null);
        handler.removeCallbacks(onEvent);
        cancelTimer();
        PortalClient client = activeClient;
        activeClient = null;
        if (client != null) client.cancel();
        target = null;
        targetSsid = "";
        manualQueued = eventQueued = false;
        androidChecks = 0;
        pendingUntil = lastReevaluationElapsed = 0;
        policy.disconnectedOrOnline();
        releaseWake();
    }

    private void waitForWifi(String message, boolean hidden) {
        leaveNetwork();
        waitingForWifi = true;
        note("waiting", message, false);
        // Passive observer on Android handles saved network auto-join. No scans, no
        // cellular HTTP. A non-waking fallback handles a late or redacted SSID.
        schedule(hidden ? 30_000L : observing ? 15 * RecoveryPolicy.MINUTE : 60_000L, !observing);
    }

    private void check(boolean manual) {
        if (!monitoring()) return;
        if (activeClient != null) {
            if (manual) manualQueued = true;
            else eventQueued = true;
            return;
        }
        handler.removeCallbacks(onEvent);
        cancelTimer();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            waitForWifi("Permita localização precisa para identificar a rede.", false);
            return;
        }
        Network wifi = wifiNetwork();
        if (wifi == null) {
            waitForWifi("Wi-Fi desconectado. Aguardando reconexão automática.", false);
            return;
        }
        String ssid = connectedSsid(wifi);
        if (!NetworkProfiles.allowed(this, ssid)) {
            waitForWifi(ssid.isEmpty() ? "Rede não identificada. Verifique a localização."
                    : "Rede não autorizada. Abra Redes e portais.", ssid.isEmpty());
            return;
        }
        if (!wifi.equals(target) || !ssid.equals(targetSsid)) {
            leaveNetwork();
            target = wifi;
            targetSsid = ssid;
        }
        waitingForWifi = false;
        String phone = NetworkProfiles.builtin(ssid) ? SettingsStore.phone(this) : "";
        long began = SystemClock.elapsedRealtime();
        if (wake == null || !wake.isHeld())
            keepAwake(policy.recovering(began) ? policy.remaining(began) : RecoveryPolicy.WINDOW);
        PortalClient client = new PortalClient(wifi, phone, this);
        activeClient = client;
        DiagnosticLog.event(this, "CHECK_TRIGGER", "manual=" + manual + " target=true");
        executor.execute(() -> {
            try {
                PortalClient.Access result = client.checkAccess();
                handler.post(() -> handleProbe(client, result, manual, began));
            } catch (RuntimeException ex) {
                handler.post(() -> handleProbe(client, PortalClient.Access.UNKNOWN, manual, began));
            }
        });
    }

    private boolean stillCurrent(PortalClient client) {
        if (client != activeClient || !monitoring()) return false;
        if (target == null || !usableWifi(cm.getNetworkCapabilities(target))
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                || !targetSsid.equals(connectedSsid(target)) || !NetworkProfiles.allowed(this,targetSsid)) {
            leaveNetwork();
            eventAfter(250);
            return false;
        }
        return true;
    }

    private long loginWait() {
        return policy.waitForLogin(SystemClock.elapsedRealtime(), System.currentTimeMillis(),
                SettingsStore.lastAttempt(this), SettingsStore.retryAfter(this));
    }

    private boolean systemValidated() {
        NetworkCapabilities c = cm.getNetworkCapabilities(target);
        return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                && !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
    }

    private void handleProbe(PortalClient client, PortalClient.Access access, boolean manual, long began) {
        if (!stillCurrent(client)) return;
        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        boolean validated = systemValidated();
        boolean online = access == PortalClient.Access.ONLINE;
        boolean builtin = NetworkProfiles.builtin(targetSsid);
        if (!online) shareNetwork(null);
        DiagnosticLog.event(this, "PROBE_SUMMARY", "access=" + access.name()
                + " android_validated=" + validated + " android_captive=" + captiveAdvertised);
        if (online) {
            if (pendingUntil > elapsed) {
                confirmed();
                return;
            }
            pendingUntil = 0;
            policy.disconnectedOrOnline();
            long due = builtin && SettingsStore.preventive(this) ? SettingsStore.nextPreventive(this) : 0;
            if (builtin && SettingsStore.preventive(this) && (due == 0 || due > now + SettingsStore.interval(this) * RecoveryPolicy.MINUTE))
                due = SettingsStore.schedulePreventive(this, now);
            if (due == 0 || due > now || loginWait() > 0 || !validated) {
                connected(due, validated, false);
                return;
            }
        } else {
            androidChecks = 0;
            if (!policy.started()) {
                policy.blocked(began);
                DiagnosticLog.event(this, "RECOVERY_START", "window_ms=" + RecoveryPolicy.WINDOW);
            }
            // An inconclusive probe on an otherwise validated connection can be
            // a DNS outage. Probe again without submitting the phone number.
            if (!manual && access == PortalClient.Access.UNKNOWN && validated && !captiveAdvertised) {
                note("monitoring", "Acesso inconclusivo. Verificando novamente.", false);
                retryProbe();
                return;
            }
            if (loginWait() > 0) {
                note("monitoring", "Verificando a conexão. Próxima tentativa programada.", false);
                retryProbe();
                return;
            }
        }
        // Unconfigured networks still benefit from monitoring/sharing after manual login.
        // Never submit a learned form without a fresh captive redirect, or during setup.
        final org.json.JSONObject recipe = builtin ? null : NetworkProfiles.recipe(this,targetSsid);
        if (NetworkProfiles.learning(targetSsid) ||
                (!builtin && (recipe == null || online || access != PortalClient.Access.BLOCKED || !client.canLearn())) ||
                (builtin && !SettingsStore.phone(this).matches("[0-9]{11}"))) {
            if (online) { connected(0, validated, false); return; }
            note("waiting", builtin ? "Configure o telefone para autenticar nesta rede."
                    : recipe == null ? (NetworkProfiles.paused(this,targetSsid) ? "Perfil pausado. Configure novamente em Redes e portais." : "Portal: configure o acesso em Redes e portais.")
                    : "Aguardando portal compatível ou autenticação manual.", false);
            policy.disconnectedOrOnline();
            finish(30_000L, true);
            return;
        }
        // An outage alone is not proof that the portal needs another login.
        if (!online && access == PortalClient.Access.UNKNOWN && !captiveAdvertised && !manual) {
            note("monitoring", "Acesso inconclusivo. Verificando novamente.", false);
            retryProbe();
            return;
        }
        if (policy.recovering(began) && !policy.recovering(elapsed)) {
            // A slow probe crossed the deadline. Do not start another rapid login.
            retryProbe();
            return;
        }
        pendingUntil = 0;
        policy.attempted();
        SettingsStore.markAttempt(this);
        if (online && builtin) SettingsStore.schedulePreventive(this, now);
        DiagnosticLog.event(this, "AUTH_ATTEMPT", "trigger=" +
                (online ? "preventive" : manual ? "manual" : "automatic"));
        note("authenticating", online ? "Renovando a sessão…" : "Autenticando no portal…", true);
        executor.execute(() -> {
            try {
                PortalClient.LoginResult result = builtin ? client.authenticate() : client.authenticateGeneric(recipe);
                handler.post(() -> loginFinished(client, online, result.verified));
            } catch (Exception ex) {
                handler.post(() -> loginError(client, online, ex));
            }
        });
    }

    private void loginFinished(PortalClient client, boolean preventive, boolean verified) {
        if (!stillCurrent(client)) return;
        if (verified) {
            confirmed();
            return;
        }
        // Only count a late confirmation for the same accepted, unfinished login.
        long elapsed = SystemClock.elapsedRealtime();
        pendingUntil = elapsed + RecoveryPolicy.WINDOW;
        if (!policy.started()) policy.blocked(elapsed);
        defer(policy.retryDelay(elapsed, 0, true, 0, 0));
        if (!preventive) requestReevaluation(target, false);
        DiagnosticLog.event(this, "AUTH_PENDING", "awaiting_access=true");
        note("monitoring", "Login enviado. Aguardando liberação.", true);
        retryProbe();
    }

    private void defer(long delay) {
        long now = System.currentTimeMillis();
        SettingsStore.deferLogin(this, now + Math.min(delay, Long.MAX_VALUE - now));
    }

    private void loginError(PortalClient client, boolean preventive, Exception error) {
        int code = error instanceof PortalClient.PortalException
                ? ((PortalClient.PortalException)error).httpCode : -1;
        boolean limited = code == 403 || code == 429;
        boolean transientError = error instanceof java.io.IOException || code >= 500 || code == 408;
        long elapsed = SystemClock.elapsedRealtime();
        long delay = policy.retryDelay(elapsed, SettingsStore.failures(this),
                transientError, code, client.retryAfterMs());
        // Server restrictions survive even a disconnect racing the HTTP reply.
        if (limited || client.retryAfterMs() > 0) defer(delay);
        if (!stillCurrent(client)) return;
        if(code==-2 && !NetworkProfiles.builtin(targetSsid)) {
            NetworkProfiles.pause(this,targetSsid);
            DiagnosticLog.event(this,"PORTAL_PROFILE","changed");
            note("waiting","O portal mudou. Remova o perfil e configure novamente.",true);
            policy.disconnectedOrOnline();finish(30_000L,true);return;
        }
        long now = System.currentTimeMillis();
        SettingsStore.markFailure(this, now + Math.min(delay, Long.MAX_VALUE - now));
        DiagnosticLog.event(this, "AUTH_BACKOFF", "code=" + code + " ms=" + delay);
        note("failure", limited ? "Portal limitou tentativas. Aguardando liberação."
                : "Tentativa sem confirmação. Verificando a conexão.", true);
        if (preventive) {
            // Internet was working before this renewal. Check before assuming an outage.
            finish(RecoveryPolicy.PROBE, false);
        } else retryProbe();
    }

    private void confirmed() {
        pendingUntil = 0;
        policy.disconnectedOrOnline();
        SettingsStore.markSuccess(this);
        DiagnosticLog.event(this, "AUTH_VERIFIED", "external_access=true");
        requestReevaluation(target, true);
        connected(NetworkProfiles.builtin(targetSsid) ? SettingsStore.nextPreventive(this) : 0, systemValidated(), true);
    }

    private void connected(long due, boolean validated, boolean record) {
        shareNetwork(target);
        androidChecks = validated ? 0 : Math.min(3, androidChecks + 1);
        if (!validated) requestReevaluation(target, true);
        note("online", validated ? "Internet liberada e validada pelo Android."
                : "Internet confirmada. Android reavaliando o Wi-Fi.", record);
        // An overdue preventive registration must not cause a loop on stale Android state.
        finish(RecoveryPolicy.onlineDelay(System.currentTimeMillis(), validated ? due : 0,
                loginWait(), androidChecks), true);
    }

    private void retryProbe() {
        long elapsed = SystemClock.elapsedRealtime();
        finish(policy.nextProbe(elapsed, loginWait()), !policy.recovering(elapsed));
    }

    private void finish(long delay, boolean wakeFromIdle) {
        activeClient = null;
        long remaining = policy.remaining(SystemClock.elapsedRealtime());
        if (remaining == 0) releaseWake();
        else if (wake == null || !wake.isHeld()) keepAwake(remaining);
        boolean manual = manualQueued;
        boolean checkSoon = eventQueued;
        manualQueued = eventQueued = false;
        if (manual) {
            check(true);
        } else if (checkSoon) {
            eventAfter(300);
        } else {
            schedule(delay, wakeFromIdle);
        }
    }

    private void requestReevaluation(Network wifi, boolean working) {
        if (shuttingDown) return;
        long now = SystemClock.elapsedRealtime();
        if (lastReevaluationElapsed > 0 && now - lastReevaluationElapsed < 20_000L
                && lastReportWorking == working) return;
        try {
            cm.reportNetworkConnectivity(wifi, working);
            DiagnosticLog.event(this, "ANDROID_REVALIDATION", "requested=" + working);
            lastReportWorking = working;
            lastReevaluationElapsed = now;
        } catch (Exception ignored) {
            DiagnosticLog.event(this, "ANDROID_REVALIDATION", "error=" + ignored.getClass().getSimpleName());
        }
    }

    private Network wifiNetwork() {
        Network preferred = target != null ? target : observedWifi, fallback = null;
        if (preferred != null && usableWifi(cm.getNetworkCapabilities(preferred))) {
            if (NetworkProfiles.allowed(this, connectedSsid(preferred))) return preferred;
            fallback = preferred;
        }
        for (Network n : cm.getAllNetworks()) {
            if (!usableWifi(cm.getNetworkCapabilities(n))) continue;
            if (NetworkProfiles.allowed(this, connectedSsid(n))) return n;
            if (fallback == null) fallback = n;
        }
        return fallback;
    }

    private static boolean usableWifi(NetworkCapabilities c) {
        return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private static String normalizeSsid(String value) {
        if (value == null || "<unknown ssid>".equalsIgnoreCase(value)) return "";
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\""))
            return value.substring(1, value.length() - 1);
        return value;
    }
    private String connectedSsid(Network network) {
        String known=wifiIdentities.get(network);
        if(known!=null&&!known.isEmpty())return known;
        if (network.equals(observedWifi) && !observedSsid.isEmpty()) return observedSsid;
        try {
            NetworkCapabilities c = cm.getNetworkCapabilities(network);
            if (Build.VERSION.SDK_INT >= 29 && c != null && c.getTransportInfo() instanceof WifiInfo) {
                String s = normalizeSsid(((WifiInfo)c.getTransportInfo()).getSSID());
                if (!s.isEmpty()) return s;
            }
        } catch (Exception ignored) { }
        // The legacy API describes a global connection, not a specific Network.
        // Never use it to infer the identity of a secondary Wi-Fi on Android 12+.
        if (Build.VERSION.SDK_INT >= 31) return "";
        int usable = 0;
        for (Network n:cm.getAllNetworks()) if (usableWifi(cm.getNetworkCapabilities(n))) usable++;
        if (usable != 1) return "";
        try {
            WifiManager wm = (WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null && wm.getConnectionInfo() != null) {
                String s = normalizeSsid(wm.getConnectionInfo().getSSID());
                if (!s.isEmpty()) return s;
            }
        } catch (Exception ignored) { }
        return "";
    }

    private void note(String phase, String message, boolean important) {
        if (shuttingDown) return;
        boolean changed = SettingsStore.status(this, phase, message, important);
        if (changed) DiagnosticLog.event(this, "APP_STATE", "phase=" + phase);
        if (!message.equals(notificationText)) notifyState(message);
    }
    private void notifyState(String message) {
        if (shuttingDown) return;
        notificationText = message;
        PendingIntent stopAction = PendingIntent.getService(this, 2512,
                new Intent(this, AuthService.class).setAction(ACTION_STOP_ALL),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 11,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_airlace)
                .setContentTitle("AirLace")
                .setContentText(message)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, "Parar", stopAction).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE);
        if (waitingForWifi) {
            PendingIntent settings = PendingIntent.getActivity(this, 12,
                    new Intent(Settings.ACTION_WIFI_SETTINGS),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_preferences, "Wi-Fi", settings).build());
        }
        Notification notification = builder.build();
        currentNotification = notification;
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, 0);
            else startForeground(NOTIFICATION_ID, notification);
            foregroundStarted = true;
        } else {
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
                    .notify(NOTIFICATION_ID, notification);
        }
    }
    /** Request foreground SSID visibility only on a user launch, never from a boot alarm. */
    private void enableSsidAccess() {
        if (locationActive || Build.VERSION.SDK_INT < 29 ||
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return;
        try {
            int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            if (Build.VERSION.SDK_INT >= 34) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            startForeground(NOTIFICATION_ID, currentNotification, types);
            locationActive = true;
        } catch (RuntimeException denied) {
            DiagnosticLog.event(this, "WIFI_OBSERVER", "location_fgs_unavailable");
        }
    }

    @Override public void onDestroy() {
        shuttingDown = true;
        leaveNetwork();
        handler.removeCallbacksAndMessages(null);
        if (screenReceiverRegistered) try { unregisterReceiver(screenReceiver); }
        catch (Exception ignored) { }
        if (callback != null) try { cm.unregisterNetworkCallback(callback); }
        catch (Exception ignored) { }
        executor.shutdownNow();
        super.onDestroy();
    }
}
