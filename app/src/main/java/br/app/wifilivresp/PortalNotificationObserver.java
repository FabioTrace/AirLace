package br.app.wifilivresp;

import android.app.Notification;
import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Optional listener: discards all ordinary notifications and never saves their content. */
public final class PortalNotificationObserver extends NotificationListenerService {
    private static volatile PortalNotificationObserver connected;
    private final Set<String> matchingKeys = new HashSet<>();

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        connected = this;
        if (!DiagnosticLog.isActive(this)) { suspendIfConnected(); return; }
        DiagnosticLog.event(this, "NOTIFICATION_LISTENER", "connected=true");
        scanExisting();
    }

    @Override public void onListenerDisconnected() {
        connected = null;
        DiagnosticLog.event(this, "NOTIFICATION_LISTENER", "connected=false");
        super.onListenerDisconnected();
    }

    /** Stop an already-granted listener without revoking the user's Android permission. */
    static void suspendIfConnected() {
        PortalNotificationObserver listener = connected;
        if (listener != null) {
            try { listener.requestUnbind(); }
            catch (RuntimeException ignored) { }
            connected = null;
        }
    }

    static void resumeWhenDiagnosing(Context context) {
        try { requestRebind(new android.content.ComponentName(context, PortalNotificationObserver.class)); }
        catch (RuntimeException ignored) { }
    }

    static void scanNow(Context context) {
        PortalNotificationObserver instance = connected;
        if (instance != null) instance.scanExisting();
        else DiagnosticLog.event(context, "NOTIFICATION_LISTENER", "not_connected");
    }

    private void scanExisting() {
        if (!DiagnosticLog.isActive(this)) return;
        try {
            StatusBarNotification[] items = getActiveNotifications();
            if (items == null) return;
            for (StatusBarNotification sbn : items) handle(sbn, "EXISTING");
        } catch (RuntimeException ignored) {
            DiagnosticLog.event(this, "NOTIFICATION_SCAN", "unavailable");
        }
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        handle(sbn, "POSTED");
    }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (!DiagnosticLog.isActive(this) || sbn == null) return;
        if (matchingKeys.remove(sbn.getKey()))
            DiagnosticLog.event(this, "CAPTIVE_NOTIFICATION", "event=REMOVED source=android_system");
    }

    private void handle(StatusBarNotification sbn, String event) {
        if (sbn == null || !DiagnosticLog.isActive(this)) return;
        String pkg = sbn.getPackageName();
        if (!isSystemSource(pkg)) return;
        Notification notification = sbn.getNotification();
        if (notification == null || notification.extras == null) return;
        CharSequence title = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence sub = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
        // Text is used transiently for classification only; it is never written to a log.
        String combined = ((title == null ? "" : title) + " "
                + (text == null ? "" : text) + " " + (sub == null ? "" : sub))
                .toLowerCase(Locale.ROOT);
        boolean target = combined.contains("wifilivresp") || combined.contains("wifi livre sp");
        boolean login = combined.contains("fazer login") || combined.contains("sign in to network")
                || combined.contains("sign in to wi-fi") || combined.contains("sign in to wifi")
                || combined.contains("iniciar sessao na rede") || combined.contains("iniciar sessão na rede")
                || combined.contains("login na rede") || combined.contains("autenticacao necessaria")
                || combined.contains("autenticação necessária");
        if (!target && !login) return;
        if (matchingKeys.size() > 48) matchingKeys.clear();
        if (!matchingKeys.add(sbn.getKey()) && "EXISTING".equals(event)) return;
        // No package details, notification ID/key, title or body leaves this method.
        DiagnosticLog.event(this, "CAPTIVE_NOTIFICATION", "event=" + event + " source=android_system");
    }

    private static boolean isSystemSource(String pkg) {
        return "android".equals(pkg)
                || "com.android.systemui".equals(pkg)
                || "com.android.networkstack".equals(pkg)
                || "com.google.android.networkstack".equals(pkg)
                || "com.android.captiveportallogin".equals(pkg)
                || "com.google.android.captiveportallogin".equals(pkg)
                || "com.android.settings".equals(pkg);
    }
}
