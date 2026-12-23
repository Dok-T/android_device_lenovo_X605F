/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** App of the ROM that has an entry in the Android settings while it is installed. */
enum ExternalApp {
    VIPER("com.llsl.viper4android", "ViperTile"),
    KERNELSU("com.rifsxd.ksunext", "KernelSuTile");

    private final String mPackage;
    private final String mTile;

    ExternalApp(String packageName, String tile) {
        mPackage = packageName;
        mTile = tile;
    }

    /** Null while the app is not installed. */
    Intent getIntent(Context context) {
        return context.getPackageManager().getLaunchIntentForPackage(mPackage);
    }

    private ComponentName getTile(Context context) {
        return new ComponentName(context, ExternalApp.class.getPackage().getName() + "." + mTile);
    }

    static ExternalApp fromTile(Context context, ComponentName tile) {
        for (ExternalApp app : values()) {
            if (app.getTile(context).equals(tile)) {
                return app;
            }
        }
        return null;
    }

    static void updateTiles(Context context) {
        final PackageManager packageManager = context.getPackageManager();
        for (ExternalApp app : values()) {
            final int state = app.getIntent(context) != null
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            final ComponentName tile = app.getTile(context);
            if (packageManager.getComponentEnabledSetting(tile) != state) {
                packageManager.setComponentEnabledSetting(tile, state, PackageManager.DONT_KILL_APP);
            }
        }
    }
}
