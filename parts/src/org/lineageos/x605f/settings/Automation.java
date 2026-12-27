/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.SharedPreferences;

/** Decides what the battery state changes: the automatic profiles. LineageOS has its own charge limit. */
final class Automation {

    private static final int LOW_BATTERY = 20;

    private Automation() {
    }

    static boolean isNeeded(Context context) {
        final SharedPreferences preferences = Preferences.get(context);
        return !preferences.getString(Preferences.AUTO_CHARGING, "").isEmpty()
                || !preferences.getString(Preferences.AUTO_LOW, "").isEmpty();
    }

    /** When the user switches everything off. */
    static void stop(Context context) {
        update(context, 100, false);
    }

    static void update(Context context, int level, boolean plugged) {
        final SharedPreferences preferences = Preferences.get(context);
        String wanted = "";
        if (plugged) {
            wanted = preferences.getString(Preferences.AUTO_CHARGING, "");
        } else if (level <= LOW_BATTERY) {
            wanted = preferences.getString(Preferences.AUTO_LOW, "");
        }
        final Profile profile = Profile.find(context, wanted);
        if (profile == null) {
            wanted = "";
        }
        final String active = preferences.getString(Preferences.AUTO_ACTIVE, "");
        if (wanted.equals(active)) {
            return;
        }
        if (active.isEmpty()) {
            preferences.edit()
                    .putString(Preferences.AUTO_RESTORE, Profile.snapshot(context))
                    .putString(Preferences.AUTO_RESTORE_PROFILE,
                            preferences.getString(Preferences.PROFILE, Profile.BALANCED.getId()))
                    .apply();
        }
        preferences.edit().putString(Preferences.AUTO_ACTIVE, wanted).apply();
        if (profile != null) {
            profile.apply(context);
        } else {
            Profile.restore(context, preferences.getString(Preferences.AUTO_RESTORE, ""));
            preferences.edit()
                    .putString(Preferences.PROFILE, preferences.getString(Preferences.AUTO_RESTORE_PROFILE, ""))
                    .apply();
        }
    }
}
