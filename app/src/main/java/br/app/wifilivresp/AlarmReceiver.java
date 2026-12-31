package br.app.wifilivresp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!AuthService.ACTION_CHECK.equals(action)) return;
        if (SettingsStore.enabled(context)) {
            try { AuthService.launch(context, action); }
            catch (Exception e) { SettingsStore.status(context, "Monitor bloqueado pelo Android: abra o aplicativo."); }
        }
    }
}
