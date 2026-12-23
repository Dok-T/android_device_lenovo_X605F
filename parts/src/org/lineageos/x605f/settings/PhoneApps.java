/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.pm.PackageManager;

/** Apps for the SIM card of the 4G TB-X605L. The ROM is the same on the Wi-Fi TB-X605F, where they have no use. */
final class PhoneApps {

    private static final String[] PACKAGES = {
        "com.android.messaging",
        "com.android.stk",
        "com.android.cellbroadcastreceiver",
    };

    private PhoneApps() {
    }

    /** Only touches apps that still have their default state: an app that the user enabled again stays. */
    static void disableWithoutTelephony(Context context) {
        final PackageManager packageManager = context.getPackageManager();
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            return;
        }
        for (String name : PACKAGES) {
            try {
                if (packageManager.getApplicationEnabledSetting(name)
                        == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                    packageManager.setApplicationEnabledSetting(
                            name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
                }
            } catch (IllegalArgumentException e) {
                // Not in this ROM
            }
        }
    }
}
