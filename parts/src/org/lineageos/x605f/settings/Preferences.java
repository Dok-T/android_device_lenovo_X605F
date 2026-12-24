/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.SharedPreferences;

/** What the app keeps for itself. It is readable before the tablet is unlocked. */
final class Preferences {

    private static final String FILE = "tablet_settings";

    /** Name of the active profile, or an empty text after a manual change. */
    static final String PROFILE = "profile";
    static final String AUTO_CHARGING = "auto_charging";
    static final String AUTO_LOW = "auto_low";
    /** Automatic profile that replaces the choice of the user, and this choice. */
    static final String AUTO_ACTIVE = "auto_active";
    static final String AUTO_RESTORE = "auto_restore";
    static final String AUTO_RESTORE_PROFILE = "auto_restore_profile";
    /** Percent, 100 for a full charge. */
    static final String CHARGE_LIMIT = "charge_limit";
    static final int NO_CHARGE_LIMIT = 100;
    /** Microamps that the user chose. The property holds what the running kernel allows of it. */
    static final String CHARGE_CURRENT = "charge_current";

    private Preferences() {
    }

    static SharedPreferences get(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
