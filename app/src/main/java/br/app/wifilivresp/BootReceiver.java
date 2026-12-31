package br.app.wifilivresp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) &&
                !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        if(LinkCore.data(context).getBoolean("auto_receive",false)){
            ReceiveService.restore(context);return;
        }
        if (SettingsStore.enabled(context)) {
            try {
                AuthService.launch(context, AuthService.ACTION_START);
                if(LinkCore.data(context).getBoolean("auto_share",false))
                    context.startForegroundService(new Intent(context,ShareService.class));
            }
            catch (Exception e) { SettingsStore.status(context, "Abertura automatica bloqueada; abra o aplicativo."); }
        }
    }
}
