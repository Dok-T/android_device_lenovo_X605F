/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.IBinder;

/** Follows the battery while the charge limit or an automatic profile is on. */
public class AutomationService extends Service {

    private static final String CHANNEL = "automation";
    private static final int NOTIFICATION = 1;

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            onBattery(intent);
        }
    };

    /** Start, update or stop the service after a change of its settings. */
    static void update(Context context) {
        final Intent intent = new Intent(context, AutomationService.class);
        if (Automation.isNeeded(context)) {
            context.startForegroundService(intent);
        } else {
            context.stopService(intent);
            Automation.stop(context);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        final NotificationChannel channel = new NotificationChannel(
                CHANNEL, getString(R.string.auto_category), NotificationManager.IMPORTANCE_MIN);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        startForeground(NOTIFICATION, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tablet_settings)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.auto_notification))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, TabletSettingsActivity.class), 0))
                .build());
        onBattery(registerReceiver(mReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        onBattery(registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(mReceiver);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void onBattery(Intent battery) {
        final int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        final int scale = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level >= 0 && scale > 0) {
            Automation.update(this, level * 100 / scale,
                    battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        }
    }
}
