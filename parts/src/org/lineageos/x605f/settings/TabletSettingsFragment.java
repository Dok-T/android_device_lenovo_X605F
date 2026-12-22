/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.TwoStatePreference;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Stores each choice in a persist.x605f property. init.x605f.settings.rc writes it to the kernel, now and at each
 * boot. Settings that the running kernel does not have are hidden.
 */
public class TabletSettingsFragment extends PreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "X605FSettings";

    private static final String PROP = "persist.x605f.";
    private static final String PROP_LED_MODE = PROP + "led.mode";
    private static final String PROP_LED_COLOR = PROP + "led.color";
    private static final String PROP_LED_LEVEL = PROP + "led.level";
    private static final String PROP_LED_OFF = "sys.x605f.led.off";
    private static final String PROP_GESTURE = PROP + "gesture";
    private static final String PROP_TOUCH_BOOST = PROP + "touch_boost";

    private static final String MODE_SYSTEM = "system";
    private static final String MODE_OFF = "off";
    private static final String MODE_ON = "on";
    private static final String COLOR_ALL = "all";
    private static final String[] COLORS = {"red", "green", "blue"};
    private static final int[] COLOR_NAMES = {R.string.red, R.string.green, R.string.blue};

    private static final String TOUCH_BOOST_KHZ = "1036800";

    private static final String KCAL = "/sys/devices/platform/kcal_ctrl.0/kcal";
    private static final String GESTURE = "/sys/bus/i2c/devices/3-0038/fts_gesture_mode";
    private static final String CPU_BOOST = "/sys/devices/system/cpu/cpu_boost/input_boost_freq";

    private static final Uri LINEAGE_SYSTEM = Uri.parse("content://lineagesettings/system");
    private static final String BATTERY_LIGHT_ENABLED = "battery_light_enabled";
    private static final String NOTIFICATION_LIGHT_PULSE = "notification_light_pulse";

    /** Time for the light service to switch its own light off before the manual value is written. */
    private static final long LIGHT_SERVICE_DELAY_MS = 500;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mApplyLed = this::applyLed;
    private final List<String> mLeds = new ArrayList<>();
    private ContentResolver mResolver;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.tablet_settings);
        mResolver = getActivity().getApplicationContext().getContentResolver();

        setUpLed();

        if (new File(KCAL).exists()) {
            setUpList("tone", PROP + "kcal", "256 256 256");
            setUpList("saturation", PROP + "kcal_sat", "255");
            setUpList("contrast", PROP + "kcal_cont", "255");
        } else {
            remove("display");
        }

        if (new File(GESTURE).exists()) {
            setUpSwitch("gesture", "1".equals(SystemProperties.get(PROP_GESTURE, "0")));
        } else {
            remove("touch");
        }

        setUpList("cpu", PROP + "cpu_max", "2016000");
        if (new File(CPU_BOOST).exists()) {
            setUpSwitch("touch_boost", !"0".equals(SystemProperties.get(PROP_TOUCH_BOOST, "")));
        } else {
            remove("touch_boost");
        }
    }

    private void setUpLed() {
        final String[] present = new File("/sys/class/leds").list();
        final List<String> names = present == null ? new ArrayList<>() : Arrays.asList(present);
        final List<CharSequence> entries = new ArrayList<>();
        for (int i = 0; i < COLORS.length; i++) {
            if (names.contains(COLORS[i])) {
                mLeds.add(COLORS[i]);
                entries.add(getText(COLOR_NAMES[i]));
            }
        }
        if (mLeds.isEmpty()) {
            remove("led");
            return;
        }

        final List<CharSequence> values = new ArrayList<>(mLeds);
        if (mLeds.size() > 1) {
            entries.add(getText(R.string.led_color_all));
            values.add(COLOR_ALL);
        }
        final ListPreference color = (ListPreference) findPreference("led_color");
        color.setEntries(entries.toArray(new CharSequence[0]));
        color.setEntryValues(values.toArray(new CharSequence[0]));

        setUpList("led_mode", PROP_LED_MODE, MODE_SYSTEM);
        setUpList("led_color", PROP_LED_COLOR, mLeds.get(0));
        setUpList("led_brightness", PROP_LED_LEVEL, "255");
        updateLedDependencies(SystemProperties.get(PROP_LED_MODE, MODE_SYSTEM));
    }

    private void remove(String key) {
        final Preference preference = findPreference(key);
        preference.getParent().removePreference(preference);
    }

    private void setUpList(String key, String property, String defaultValue) {
        final ListPreference list = (ListPreference) findPreference(key);
        list.getExtras().putString("property", property);
        list.setValue(SystemProperties.get(property, defaultValue));
        updateSummary(list);
        list.setOnPreferenceChangeListener(this);
    }

    private void setUpSwitch(String key, boolean checked) {
        final TwoStatePreference preference = (TwoStatePreference) findPreference(key);
        preference.setChecked(checked);
        preference.setOnPreferenceChangeListener(this);
    }

    private static void updateSummary(ListPreference list) {
        final CharSequence entry = list.getEntry();
        // ListPreference formats its summary: a percent sign must be doubled
        list.setSummary(entry == null ? "" : entry.toString().replace("%", "%%"));
    }

    private void updateLedDependencies(String mode) {
        final boolean on = MODE_ON.equals(mode);
        findPreference("led_color").setEnabled(on);
        findPreference("led_brightness").setEnabled(on);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        switch (preference.getKey()) {
            case "gesture":
                return set(PROP_GESTURE, (Boolean) newValue ? "1" : "0");
            case "touch_boost":
                return set(PROP_TOUCH_BOOST, (Boolean) newValue ? TOUCH_BOOST_KHZ : "0");
            default:
                break;
        }

        final ListPreference list = (ListPreference) preference;
        final String value = (String) newValue;
        if (!set(list.getExtras().getString("property"), value)) {
            return false;
        }
        list.setValue(value);
        updateSummary(list);

        if (preference.getKey().startsWith("led_")) {
            if ("led_mode".equals(preference.getKey())) {
                updateLedDependencies(value);
                changeLedMode(value);
            } else {
                applyLed();
            }
        }
        return true;
    }

    private static boolean set(String property, String value) {
        try {
            SystemProperties.set(property, value);
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot set " + property, e);
            return false;
        }
    }

    private void changeLedMode(String mode) {
        mHandler.removeCallbacks(mApplyLed);
        if (MODE_SYSTEM.equals(mode)) {
            // Manual light off first: the light service only writes when its own state changes
            applyLed();
            mHandler.postDelayed(() -> setSystemLights(true), LIGHT_SERVICE_DELAY_MS);
        } else {
            setSystemLights(false);
            mHandler.postDelayed(mApplyLed, LIGHT_SERVICE_DELAY_MS);
        }
    }

    /** Charging and notification lights of LineageOS. */
    private void setSystemLights(boolean enabled) {
        final ContentValues values = new ContentValues();
        values.put("name", BATTERY_LIGHT_ENABLED);
        values.put("value", enabled ? "1" : "0");
        try {
            mResolver.insert(LINEAGE_SYSTEM, values);
            Settings.System.putInt(mResolver, NOTIFICATION_LIGHT_PULSE, enabled ? 1 : 0);
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot change the system lights", e);
        }
    }

    private void applyLed() {
        final String mode = SystemProperties.get(PROP_LED_MODE, MODE_SYSTEM);
        final String color = SystemProperties.get(PROP_LED_COLOR, mLeds.get(0));
        final String level = SystemProperties.get(PROP_LED_LEVEL, "255");
        if (!MODE_ON.equals(mode)) {
            for (String led : mLeds) {
                set(PROP + "led." + led, "");
            }
            set(PROP_LED_OFF, "1");
            set(PROP_LED_OFF, "0");
            return;
        }
        for (String led : mLeds) {
            set(PROP + "led." + led, COLOR_ALL.equals(color) || led.equals(color) ? level : "0");
        }
    }
}
