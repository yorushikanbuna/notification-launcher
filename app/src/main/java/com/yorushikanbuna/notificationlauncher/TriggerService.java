package com.yorushikanbuna.notificationlauncher;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.util.LruCache;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class TriggerService extends NotificationListenerService {
    private static final String TAG = "NotificationLauncher";
    private static final long RETURN_DELAY_MILLIS = TimeUnit.MINUTES.toMillis(2);
    private static final String MONITOR_CHANNEL = "notification_monitor";
    private static final int MONITOR_NOTIFICATION = 1;

    private record Body(String text, long timestamp) {}
    private record Fingerprint(RuleStore.Rule rule, int textHash, long timestamp) {}
    private record PendingReturn(RuleStore.Rule rule, long observationStart) {}
    private record NotificationStatus(RuleStore.Rule rule, int message) {}

    private static NotificationStatus lastStatus;
    private static boolean listenerConnected;
    // Notification listener callbacks and Activity lifecycle callbacks run on the main thread.
    private static final Set<Runnable> connectionObservers = new HashSet<>();

    private final LruCache<String, Fingerprint> launched = new LruCache<>(128);
    private final Handler returnTimer = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener monitorObserver =
            (preferences, key) -> updateForegroundMonitor();
    private RuleStore store;
    private PendingReturn pendingReturn;
    private boolean monitoringInForeground;

    static boolean needsOverlayPermission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }

    static boolean canLaunchFromBackground(Context context) {
        return !needsOverlayPermission() || Settings.canDrawOverlays(context);
    }

    static int latestStatus(RuleStore.Rule rule) {
        return lastStatus != null && lastStatus.rule().equals(rule)
                ? lastStatus.message() : R.string.notification_waiting;
    }

    static boolean isListenerConnected() {
        return listenerConnected;
    }

    static void addConnectionObserver(Runnable observer) {
        connectionObservers.add(observer);
    }

    static void removeConnectionObserver(Runnable observer) {
        connectionObservers.remove(observer);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new RuleStore(this);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            store.registerListener(monitorObserver);
        }
    }

    @Override
    public void onListenerConnected() {
        updateConnectionState(true);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        RuleStore.Rule rule = store.load();
        if (!rule.enabled() || !rule.isConfigured() || !rule.source().equals(posted.getPackageName())) {
            return;
        }

        Notification notification = posted.getNotification();
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            if (latestStatus(rule) == R.string.notification_waiting) {
                lastStatus = new NotificationStatus(rule, R.string.notification_summary);
            }
            return;
        }

        Body body = readBody(notification);
        if (body == null || !body.text().contains(rule.keyword())) {
            launched.remove(posted.getKey());
            int message = body == null || body.text().isEmpty()
                    ? R.string.notification_no_body : R.string.notification_no_match;
            lastStatus = new NotificationStatus(rule, message);
            return;
        }

        Fingerprint fingerprint = new Fingerprint(rule, body.text().hashCode(), body.timestamp());
        if (fingerprint.equals(launched.get(posted.getKey()))) {
            return;
        }
        if (!canLaunchFromBackground(this)) {
            lastStatus = new NotificationStatus(rule, R.string.notification_permission_needed);
            return;
        }

        Intent launch = getPackageManager().getLaunchIntentForPackage(rule.target());
        if (launch == null) {
            lastStatus = new NotificationStatus(rule, R.string.notification_no_target);
            return;
        }

        try {
            long launchTime = System.currentTimeMillis();
            startActivity(launch);
            lastStatus = new NotificationStatus(rule, R.string.notification_launch_requested);
            launched.put(posted.getKey(), fingerprint);
            scheduleReturn(rule, launchTime);
        } catch (ActivityNotFoundException | SecurityException exception) {
            // The target can disappear between resolving the intent and starting it.
            lastStatus = new NotificationStatus(rule, R.string.notification_launch_failed);
            Log.w(TAG, "Target activity could not be started", exception);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification removed) {
        launched.remove(removed.getKey());
    }

    @Override
    public void onListenerDisconnected() {
        updateConnectionState(false);
        cancelReturn();
    }

    @Override
    public void onDestroy() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            store.unregisterListener(monitorObserver);
        }
        updateConnectionState(false);
        cancelReturn();
        super.onDestroy();
    }

    private void updateConnectionState(boolean connected) {
        if (listenerConnected == connected) {
            return;
        }
        listenerConnected = connected;
        updateForegroundMonitor();
        for (Runnable observer : connectionObservers) {
            observer.run();
        }
    }

    @SuppressLint("ForegroundServiceType") // This path only runs before Android defined service types in API 29.
    private void updateForegroundMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return;
        }

        RuleStore.Rule rule = store.load();
        boolean shouldMonitor = listenerConnected && rule.enabled() && rule.isConfigured();
        if (shouldMonitor == monitoringInForeground) {
            return;
        }
        if (shouldMonitor) {
            startForeground(MONITOR_NOTIFICATION, monitorNotification());
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE);
        }
        monitoringInForeground = shouldMonitor;
    }

    private Notification monitorNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(MONITOR_CHANNEL,
                getString(R.string.monitor_channel), NotificationManager.IMPORTANCE_LOW));
        Intent openSettings = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent settings = PendingIntent.getActivity(this, 0, openSettings, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, MONITOR_CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.monitor_running))
                .setContentIntent(settings)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    private void scheduleReturn(RuleStore.Rule rule, long launchTime) {
        // A new trigger can reuse an already visible activity without a new resume event.
        long observationStart = pendingReturn != null && pendingReturn.rule().equals(rule)
                ? pendingReturn.observationStart() : launchTime;
        cancelReturn();
        if (store.shouldReturnHome() && ForegroundApps.hasUsageAccess(this)) {
            pendingReturn = new PendingReturn(rule, observationStart);
            returnTimer.postDelayed(this::returnHome, RETURN_DELAY_MILLIS);
        }
    }

    private void cancelReturn() {
        returnTimer.removeCallbacksAndMessages(null);
        pendingReturn = null;
    }

    private void returnHome() {
        PendingReturn finished = pendingReturn;
        pendingReturn = null;
        if (!store.shouldReturnHome() || !finished.rule().equals(store.load())
                || !canLaunchFromBackground(this)
                || !ForegroundApps.isForeground(this, finished.rule().target(), finished.observationStart())) {
            return;
        }

        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(home);
        } catch (ActivityNotFoundException | SecurityException exception) {
            Log.w(TAG, "Home activity could not be started", exception);
        }
    }

    @SuppressWarnings("deprecation") // The untyped Parcelable array API also works before Android 13.
    private static Body readBody(Notification notification) {
        Bundle extras = notification.extras;
        if (extras == null) {
            return null;
        }

        // MessagingStyle carries the conversation history. Only evaluate the newest message.
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            List<Notification.MessagingStyle.Message> parsed = Notification.MessagingStyle.Message
                    .getMessagesFromBundleArray(messages);
            if (!parsed.isEmpty()) {
                Notification.MessagingStyle.Message latest = parsed.get(parsed.size() - 1);
                CharSequence text = latest.getText();
                return text == null ? null : new Body(text.toString(), latest.getTimestamp());
            }
        } else if (messages != null) {
            // Before Android 11 the decoder was hidden, but the message bundles used the same keys.
            for (int index = messages.length - 1; index >= 0; index--) {
                if (messages[index] instanceof Bundle latest && latest.containsKey("text")
                        && latest.containsKey("time")) {
                    CharSequence text = latest.getCharSequence("text");
                    return text == null ? null : new Body(text.toString(), latest.getLong("time"));
                }
            }
        }

        CharSequence text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (text == null || text.length() == 0) {
            text = extras.getCharSequence(Notification.EXTRA_TEXT);
        }
        return text == null ? null : new Body(text.toString(), notification.when);
    }
}
