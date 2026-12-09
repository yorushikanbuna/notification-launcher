package com.yorushikanbuna.notificationfixture;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class PostNotification extends BroadcastReceiver {
    private static final String CHANNEL = "messages";

    @SuppressWarnings("deprecation") // Android 8.1 supports only the original MessagingStyle constructor.
    @Override
    public void onReceive(Context context, Intent intent) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Messages",
                NotificationManager.IMPORTANCE_DEFAULT));

        long now = System.currentTimeMillis();
        Notification.MessagingStyle conversation = new Notification.MessagingStyle("Reader")
                .setConversationTitle(intent.getStringExtra("title"))
                .addMessage("Earlier message", now - 1000, "Sender")
                .addMessage(intent.getStringExtra("body"), now, "Sender");
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setStyle(conversation)
                .build();
        manager.notify(intent.getStringExtra("tag"), 1, notification);
        setResultCode(Activity.RESULT_OK);
    }
}
