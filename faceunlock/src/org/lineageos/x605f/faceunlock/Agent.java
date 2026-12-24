/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserHandle;
import android.provider.Settings;

import com.android.internal.widget.LockPatternUtils;

import java.util.ArrayList;
import java.util.List;

/** Turns the trust agent on and off. Android keeps the list, which its own settings can change too. */
final class Agent {

    // Settings.Secure.TRUST_AGENTS_EXTEND_UNLOCK of Android 10. With 1, its default, an agent keeps the tablet open
    // but cannot open it.
    private static final String EXTEND_ONLY = "trust_agents_extend_unlock";
    private static final String KEY_EXTEND_ONLY_BEFORE = "extend_only_before";

    private Agent() {}

    private static ComponentName getName(Context context) {
        return new ComponentName(context, FaceTrustService.class);
    }

    private static List<ComponentName> getAll(LockPatternUtils utils) {
        final List<ComponentName> agents = utils.getEnabledTrustAgents(UserHandle.myUserId());
        return agents == null ? new ArrayList<>() : new ArrayList<>(agents);
    }

    static boolean isEnabled(Context context) {
        return getAll(new LockPatternUtils(context)).contains(getName(context));
    }

    static void setEnabled(Context context, boolean enabled) {
        final LockPatternUtils utils = new LockPatternUtils(context);
        final List<ComponentName> agents = getAll(utils);
        final ComponentName name = getName(context);
        if (enabled) {
            allowUnlock(context);
            if (!agents.contains(name)) {
                agents.add(name);
                utils.setEnabledTrustAgents(agents, UserHandle.myUserId());
            }
        } else {
            if (agents.remove(name)) {
                utils.setEnabledTrustAgents(agents, UserHandle.myUserId());
            }
            restoreUnlock(context);
        }
    }

    static void allowUnlock(Context context) {
        if (Build.VERSION.SDK_INT < 29) {
            return;
        }
        final String value = Settings.Secure.getString(context.getContentResolver(), EXTEND_ONLY);
        if (!"0".equals(value)) {
            new FaceData(context).getPreferences().edit().putString(KEY_EXTEND_ONLY_BEFORE, value == null ? "" : value)
                    .apply();
            Settings.Secure.putString(context.getContentResolver(), EXTEND_ONLY, "0");
        }
    }

    private static void restoreUnlock(Context context) {
        final SharedPreferences preferences = new FaceData(context).getPreferences();
        final String before = preferences.getString(KEY_EXTEND_ONLY_BEFORE, null);
        if (before != null) {
            Settings.Secure.putString(context.getContentResolver(), EXTEND_ONLY, before.isEmpty() ? null : before);
            preferences.edit().remove(KEY_EXTEND_ONLY_BEFORE).apply();
        }
    }
}
