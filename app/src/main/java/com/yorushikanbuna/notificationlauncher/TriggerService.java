package com.yorushikanbuna.notificationlauncher;

import android.app.Notification;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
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

import java.util.List;
import java.util.concurrent.TimeUnit;

public final class TriggerService extends NotificationListenerService {
    private static final String TAG = "NotificationLauncher";
    private static final long RETURN_DELAY_MILLIS = TimeUnit.MINUTES.toMillis(2);

    private record Body(String text, long timestamp) {}
    private record Fingerprint(RuleStore.Rule rule, int textHash, long timestamp) {}
    private record PendingReturn(RuleStore.Rule rule, long observationStart) {}
    private record NotificationStatus(RuleStore.Rule rule, int message) {}

    private static NotificationStatus lastStatus;

    private final LruCache<String, Fingerprint> launched = new LruCache<>(128);
    private final Handler returnTimer = new Handler(Looper.getMainLooper());
    private RuleStore store;
    private PendingReturn pendingReturn;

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

    @Override
    public void onCreate() {
        super.onCreate();
        store = new RuleStore(this);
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
        cancelReturn();
    }

    @Override
    public void onDestroy() {
        cancelReturn();
        super.onDestroy();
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
