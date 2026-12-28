/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/** The media keys of a keyboard, by their number in the consumer page of the HID usage tables. */
final class MediaKeys {

    static final int NEXT = 0xb5;
    static final int PREVIOUS = 0xb6;
    static final int PLAY_PAUSE = 0xcd;
    static final int MUTE = 0xe2;
    static final int LOUDER = 0xe9;
    static final int QUIETER = 0xea;

    private MediaKeys() {
    }

    /** For a button outside of the app. */
    static PendingIntent getIntent(Context context, int key) {
        // The number makes them different: Android does not look at the extras
        return PendingIntent.getForegroundService(context, key, new Intent(context, UsbToolsService.class)
                .setAction(UsbToolsService.ACTION_MEDIA).putExtra(UsbToolsService.EXTRA_KEY, key),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
