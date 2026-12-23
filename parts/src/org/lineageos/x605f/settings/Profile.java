/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** A group of kernel settings with a name. The first ones are built in, the user can save others. */
final class Profile {

    private static final String SAVED = "saved_profiles";
    private static final String SAVED_VALUES = "saved_profile_";
    private static final String USER = "user:";

    static final Profile BALANCED = new Profile("balanced", R.string.standard, 0);
    private static final List<Profile> BUILT_IN = Arrays.asList(
            new Profile("max_saver", R.string.cpu_max_saver, 0),
            new Profile("saver", R.string.cpu_saver, 0),
            BALANCED,
            new Profile("performance", R.string.performance_category, R.string.warm_summary),
            new Profile("gaming", R.string.profile_gaming, R.string.warm_summary));

    /** What the built-in profiles control. The display, the LED and the vibrator stay as the user left them. */
    private static final List<Tweak> SPEED = Arrays.asList(Tweak.CPU_GOVERNOR, Tweak.CPU_MAX, Tweak.CPU_MIN,
            Tweak.CPU_CORES, Tweak.TOUCH_BOOST, Tweak.TOUCH_BOOST_MS, Tweak.APP_BOOST, Tweak.PREFER_IDLE,
            Tweak.RATE_UP, Tweak.RATE_DOWN, Tweak.HISPEED_LOAD, Tweak.HISPEED_FREQ, Tweak.GPU_GOVERNOR,
            Tweak.GPU_MAX, Tweak.GPU_MIN, Tweak.GPU_IDLE, Tweak.GPU_AWAKE, Tweak.READ_AHEAD);

    private final String mId;
    private final int mTitle;
    private final int mSummary;

    private Profile(String id, int title, int summary) {
        mId = id;
        mTitle = title;
        mSummary = summary;
    }

    static List<Profile> getAll(Context context) {
        final List<Profile> profiles = new ArrayList<>(BUILT_IN);
        for (String name : new TreeSet<>(getSavedNames(context))) {
            profiles.add(new Profile(USER + name, 0, 0));
        }
        return profiles;
    }

    /** Null if the user deleted it. */
    static Profile find(Context context, String id) {
        for (Profile profile : getAll(context)) {
            if (profile.mId.equals(id)) {
                return profile;
            }
        }
        return null;
    }

    /** Null after a manual change. */
    static Profile getActive(Context context) {
        return find(context, Preferences.get(context).getString(Preferences.PROFILE, BALANCED.mId));
    }

    static String getActiveTitle(Context context) {
        final Profile active = getActive(context);
        return active == null ? context.getString(R.string.profile_custom) : active.getTitle(context);
    }

    String getId() {
        return mId;
    }

    boolean isSaved() {
        return mId.startsWith(USER);
    }

    String getTitle(Context context) {
        return mTitle == 0 ? mId.substring(USER.length()) : context.getString(mTitle);
    }

    String getSummary(Context context) {
        return mSummary == 0 ? null : context.getString(mSummary);
    }

    private static TreeSet<String> getSavedNames(Context context) {
        return new TreeSet<>(Preferences.get(context).getStringSet(SAVED, new TreeSet<>()));
    }

    static void save(Context context, String name) {
        final TreeSet<String> names = getSavedNames(context);
        names.add(name);
        Preferences.get(context).edit()
                .putStringSet(SAVED, names)
                .putString(SAVED_VALUES + name, snapshot(context))
                .putString(Preferences.PROFILE, USER + name)
                .apply();
    }

    void delete(Context context) {
        final TreeSet<String> names = getSavedNames(context);
        final String name = getTitle(context);
        names.remove(name);
        Preferences.get(context).edit()
                .putStringSet(SAVED, names)
                .remove(SAVED_VALUES + name)
                .apply();
    }

    /** The settings that the user changed, one "name=value" in each line. */
    static String snapshot(Context context) {
        final StringBuilder text = new StringBuilder();
        for (Tweak tweak : Tweak.getAll()) {
            if (tweak != Tweak.CHARGE_CURRENT && tweak.isChanged(context)) {
                text.append(tweak.getId()).append('=').append(tweak.getValue()).append('\n');
            }
        }
        return text.toString();
    }

    static void restore(Context context, String snapshot) {
        final Map<String, String> values = new HashMap<>();
        for (String line : snapshot.split("\n")) {
            final int equals = line.indexOf('=');
            if (equals > 0) {
                values.put(line.substring(0, equals), line.substring(equals + 1));
            }
        }
        for (Tweak tweak : Tweak.getAll()) {
            if (tweak != Tweak.CHARGE_CURRENT && !values.containsKey(tweak.getId())) {
                tweak.reset(context);
            }
        }
        for (Tweak tweak : Tweak.getAll()) {
            final String value = values.get(tweak.getId());
            if (value != null && tweak.isAvailable()) {
                tweak.set(context, value);
            }
        }
    }

    void apply(Context context) {
        final SharedPreferences preferences = Preferences.get(context);
        if (isSaved()) {
            restore(context, preferences.getString(SAVED_VALUES + getTitle(context), ""));
        } else {
            for (Tweak tweak : SPEED) {
                tweak.reset(context);
            }
            setSpeeds(context);
        }
        preferences.edit().putString(Preferences.PROFILE, mId).apply();
    }

    private void setSpeeds(Context context) {
        switch (mId) {
            case "max_saver":
                setUpTo(context, Tweak.CPU_MAX, 1036800);
                set(context, Tweak.CPU_CORES, "4");
                setUpTo(context, Tweak.GPU_MAX, 320000000);
                set(context, Tweak.TOUCH_BOOST, "0");
                break;
            case "saver":
                setUpTo(context, Tweak.CPU_MAX, 1401600);
                setUpTo(context, Tweak.GPU_MAX, 400000000);
                set(context, Tweak.TOUCH_BOOST, "0");
                break;
            case "performance":
                setUpTo(context, Tweak.CPU_MIN, 1036800);
                setUpTo(context, Tweak.TOUCH_BOOST, 1689600);
                set(context, Tweak.TOUCH_BOOST_MS, "120");
                set(context, Tweak.APP_BOOST, "10");
                setUpTo(context, Tweak.GPU_MIN, 320);
                set(context, Tweak.READ_AHEAD, "512");
                break;
            case "gaming":
                set(context, Tweak.CPU_GOVERNOR, "performance");
                set(context, Tweak.APP_BOOST, "20");
                set(context, Tweak.GPU_GOVERNOR, "performance");
                set(context, Tweak.GPU_AWAKE, "1");
                set(context, Tweak.READ_AHEAD, "512");
                break;
            default:
                break;
        }
    }

    private static void set(Context context, Tweak tweak, String value) {
        if (tweak.isAvailable()) {
            tweak.set(context, value);
        }
    }

    private static void setUpTo(Context context, Tweak tweak, long limit) {
        if (tweak.isAvailable()) {
            tweak.set(context, tweak.getOptionUpTo(limit));
        }
    }
}
