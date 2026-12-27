/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.os.SystemProperties;

/**
 * Lets init apply the settings after the boot. If the tablet restarts three times within a minute, a setting may be the
 * cause: the fourth boot keeps the values of the kernel, until the user opens the app.
 */
public class BootReceiver extends BroadcastReceiver {

    /** init applies the settings when both this property and the Qualcomm boot script are ready. */
    private static final String BOOT = "sys.x605f.boot";
    private static final String APPLY = "sys.x605f.apply";
    private static final String TRIES = Tweak.PROPERTY + "boot_tries";
    private static final String ACTION_STABLE = "org.lineageos.x605f.settings.STABLE";
    private static final int MAX_TRIES = 3;
    private static final long STABLE_MS = 60_000;

    private static final String CHANNEL = "paused";
    private static final int NOTIFICATION = 2;

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = String.valueOf(intent.getAction());
        switch (action) {
            case Intent.ACTION_LOCKED_BOOT_COMPLETED:
                PhoneApps.disableWithoutTelephony(context);
                // When only Android restarts, the kernel already has the current of the app
                if (SystemProperties.get(BOOT, "").isEmpty()) {
                    Tweak.checkChargeCurrent(context);
                }
                if (isPaused()) {
                    notifyPaused(context);
                } else {
                    Tweak.setProperty(TRIES, String.valueOf(getTries() + 1));
                    Tweak.setProperty(BOOT, "1");
                    waitForStable(context);
                    if (Automation.isNeeded(context)) {
                        AutomationService.update(context);
                    }
                }
                break;
            case Intent.ACTION_BOOT_COMPLETED:
                ExternalApp.updateTiles(context);
                break;
            case ACTION_STABLE:
                Tweak.setProperty(TRIES, "0");
                // In case the Qualcomm script did not say that it ended
                if (SystemProperties.get(APPLY, "").isEmpty()) {
                    Tweak.setProperty(APPLY, "1");
                }
                break;
            default:
                break;
        }
    }

    private static int getTries() {
        return SystemProperties.getInt(TRIES, 0);
    }

    static boolean isPaused() {
        return getTries() >= MAX_TRIES;
    }

    static void resume(Context context) {
        Tweak.setProperty(TRIES, "0");
        Tweak.setProperty(BOOT, "1");
        context.getSystemService(NotificationManager.class).cancel(NOTIFICATION);
        if (Automation.isNeeded(context)) {
            AutomationService.update(context);
        }
    }

    private static void waitForStable(Context context) {
        final Intent stable = new Intent(ACTION_STABLE, null, context, BootReceiver.class);
        context.getSystemService(AlarmManager.class).set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + STABLE_MS,
                PendingIntent.getBroadcast(context, 0, stable, PendingIntent.FLAG_IMMUTABLE));
    }

    private static void notifyPaused(Context context) {
        final NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, context.getString(R.string.app_name), NotificationManager.IMPORTANCE_DEFAULT));
        manager.notify(NOTIFICATION, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_tablet_settings)
                .setContentTitle(context.getString(R.string.paused))
                .setContentText(context.getString(R.string.paused_summary))
                .setContentIntent(PendingIntent.getActivity(context, 0,
                        new Intent(context, TabletSettingsActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }
}
