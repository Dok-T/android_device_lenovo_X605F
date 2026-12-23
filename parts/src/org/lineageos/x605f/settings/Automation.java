/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.SharedPreferences;

/** Decides what the battery state changes: the charge limit and the automatic profiles. */
final class Automation {

    /** init.x605f.settings.rc writes it to the charger. The charger starts again at each boot. */
    static final String CHARGING = "sys.x605f.charging";

    private static final int LOW_BATTERY = 20;
    /** Without a gap, the charger would start and stop at each percent. */
    private static final int CHARGE_GAP = 5;

    private Automation() {
    }

    static boolean isNeeded(Context context) {
        final SharedPreferences preferences = Preferences.get(context);
        return preferences.getInt(Preferences.CHARGE_LIMIT, Preferences.NO_CHARGE_LIMIT) < Preferences.NO_CHARGE_LIMIT
                || !preferences.getString(Preferences.AUTO_CHARGING, "").isEmpty()
                || !preferences.getString(Preferences.AUTO_LOW, "").isEmpty();
    }

    static void update(Context context, int level, boolean plugged) {
        updateCharging(context, level, plugged);
        updateProfile(context, level, plugged);
    }

    /** When the user switches everything off. */
    static void stop(Context context) {
        Tweak.setProperty(CHARGING, "1");
        updateProfile(context, 100, false);
    }

    private static void updateCharging(Context context, int level, boolean plugged) {
        final int limit = Preferences.get(context).getInt(Preferences.CHARGE_LIMIT, Preferences.NO_CHARGE_LIMIT);
        final boolean stopped = "0".equals(android.os.SystemProperties.get(CHARGING, "1"));
        final boolean stop = plugged && limit < Preferences.NO_CHARGE_LIMIT
                && level >= (stopped ? limit - CHARGE_GAP + 1 : limit);
        if (stop != stopped) {
            Tweak.setProperty(CHARGING, stop ? "0" : "1");
        }
    }

    private static void updateProfile(Context context, int level, boolean plugged) {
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
