/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.Manifest;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.RemoteViews;

/** On the home screen: starts the tablet as the speakers of the PC, then pauses what they play. */
public class MediaWidget extends AppWidgetProvider {

    private static final int[] BUTTONS = {R.id.previous, R.id.play, R.id.next, R.id.quieter, R.id.mute, R.id.louder};
    private static final int[] KEYS = {MediaKeys.PREVIOUS, MediaKeys.PLAY_PAUSE, MediaKeys.NEXT, MediaKeys.QUIETER,
            MediaKeys.MUTE, MediaKeys.LOUDER};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgets) {
        manager.updateAppWidget(widgets, getViews(context));
    }

    /** The mode changed. */
    static void update(Context context) {
        final AppWidgetManager manager = context.getSystemService(AppWidgetManager.class);
        final int[] widgets = manager == null ? new int[0]
                : manager.getAppWidgetIds(new ComponentName(context, MediaWidget.class));
        if (widgets.length > 0) {
            manager.updateAppWidget(widgets, getViews(context));
        }
    }

    private static RemoteViews getViews(Context context) {
        final boolean active = UsbToolsService.getMode() == UsbToolsService.MODE_SOUND;
        final RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.media_widget);
        views.setTextViewText(R.id.state, context.getString(!active ? R.string.media_start
                : UsbToolsService.isPcConnected() ? R.string.connected : R.string.waiting));
        for (int i = 0; i < BUTTONS.length; i++) {
            views.setBoolean(BUTTONS[i], "setEnabled", active);
            views.setInt(BUTTONS[i], "setImageAlpha", active ? 255 : 80);
            views.setOnClickPendingIntent(BUTTONS[i], MediaKeys.getIntent(context, KEYS[i]));
        }
        views.setContentDescription(R.id.power, context.getString(active ? R.string.stop : R.string.media_start));
        views.setOnClickPendingIntent(R.id.power, active ? UsbToolsService.getStopIntent(context) : getStart(context));
        return views;
    }

    /** Only the app can ask for the microphone. */
    private static PendingIntent getStart(Context context) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            return UsbToolsService.getStartIntent(context, UsbToolsService.MODE_SOUND);
        }
        return PendingIntent.getActivity(context, 0, new Intent(context, UsbToolsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
