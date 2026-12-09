package com.yorushikanbuna.notificationlauncher;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.Process;

import java.util.Objects;

final class ForegroundApps {
    @SuppressWarnings("deprecation") // Available on all supported Android versions.
    static boolean hasUsageAccess(Context context) {
        return context.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    static boolean isForeground(Context context, String target, long since) {
        if (!hasUsageAccess(context) || !context.getSystemService(PowerManager.class).isInteractive()
                || context.getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            return false;
        }

        UsageEvents history = context.getSystemService(UsageStatsManager.class)
                .queryEvents(since, System.currentTimeMillis());
        if (history == null) {
            return false;
        }

        String foregroundPackage = null;
        String foregroundActivity = null;
        UsageEvents.Event event = new UsageEvents.Event();
        while (history.getNextEvent(event)) {
            int type = event.getEventType();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                foregroundPackage = event.getPackageName();
                foregroundActivity = event.getClassName();
            } else if (type == UsageEvents.Event.KEYGUARD_SHOWN || type == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                return false;
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                    && Objects.equals(foregroundPackage, event.getPackageName())
                    && Objects.equals(foregroundActivity, event.getClassName())) {
                foregroundPackage = null;
                foregroundActivity = null;
            }
        }
        return target.equals(foregroundPackage);
    }

    private ForegroundApps() {}
}
