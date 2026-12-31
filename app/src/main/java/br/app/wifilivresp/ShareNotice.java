package br.app.wifilivresp;

import android.app.*;
import android.content.Intent;

final class ShareNotice {
    static Notification make(Service service,String channel,String title,String content,Class<?> owner) {
        NotificationManager nm=service.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(channel,title,NotificationManager.IMPORTANCE_LOW));
        int mode=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open=new Intent(service,owner==ShareService.class?MainActivity.class:LinkActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent view=PendingIntent.getActivity(service,4110,open,mode);
        PendingIntent stop=PendingIntent.getService(service,4111,new Intent(service,owner).setAction("stop"),mode);
        return new Notification.Builder(service,channel).setSmallIcon(R.drawable.ic_stat_airlace)
                .setContentTitle("AirLace · "+title).setContentText(content)
                .setContentIntent(view).setOnlyAlertOnce(true).setOngoing(true)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Parar",stop).build())
                .build();
    }
}
