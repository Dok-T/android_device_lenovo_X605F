/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.TwoStatePreference;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Stores each choice in a persist.x605f property. The light and touch services read those of the LED and of the double
 * tap, init.x605f.settings.rc writes the others to the kernel, now and at each boot. Settings that the running kernel
 * does not have are hidden.
 */
public class TabletSettingsFragment extends PreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "X605FSettings";

    private static final String PROP = "persist.x605f.";
    private static final String PROP_LED_MODE = PROP + "led.mode";
    private static final String PROP_LED_COLOR = PROP + "led.color";
    private static final String PROP_LED_COLOR2 = PROP + "led.color2";
    private static final String PROP_LED_PERIOD = PROP + "led.period";
    private static final String PROP_GESTURE = PROP + "gesture";
    private static final String PROP_VIBRATION = PROP + "vibration";
    private static final String PROP_GPU = PROP + "gpu_max";
    private static final String PROP_IO_SCHEDULER = PROP + "io_scheduler";
    private static final String PROP_TCP = PROP + "tcp";
    private static final String PROP_TOUCH_BOOST = PROP + "touch_boost";

    private static final String MODE_SYSTEM = "system";

    private static final String TOUCH_BOOST_KHZ = "1036800";
    private static final long GPU_IDLE_HZ = 100_000_000L;

    private static final String LEDS = "/sys/class/leds";
    private static final String KCAL = "/sys/devices/platform/kcal_ctrl.0/kcal";
    private static final String GESTURE = "/sys/bus/i2c/devices/3-0038/fts_gesture_mode";
    private static final String VIBRATION = LEDS + "/vibrator/vmax_mv";
    private static final String GPU = "/sys/class/kgsl/kgsl-3d0/";
    private static final String CPU_BOOST = "/sys/devices/system/cpu/cpu_boost/input_boost_freq";
    private static final String IO_SCHEDULER = "/sys/block/mmcblk0/queue/scheduler";
    private static final String TCP = "/proc/sys/net/ipv4/tcp_congestion_control";
    private static final String TCP_AVAILABLE = "/proc/sys/net/ipv4/tcp_available_congestion_control";

    private static final Uri LINEAGE_SYSTEM = Uri.parse("content://lineagesettings/system");
    private static final String BATTERY_LIGHT_ENABLED = "battery_light_enabled";
    private static final String NOTIFICATION_LIGHT_PULSE = "notification_light_pulse";

    /** Time for init to write the new strength before the vibration that shows it. */
    private static final long VIBRATION_DELAY_MS = 300;
    private static final long VIBRATION_MS = 250;
    private static final long BATTERY_REFRESH_MS = 2000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mVibrate = this::vibrate;
    private final Runnable mRefreshCurrent = this::refreshCurrent;
    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            showBattery(intent);
        }
    };
    private Context mContext;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.tablet_settings);
        mContext = getActivity().getApplicationContext();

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
            remove("gesture");
        }
        if (new File(VIBRATION).exists()) {
            setUpList("vibration", PROP_VIBRATION, "2800");
        } else {
            remove("vibration");
        }
        removeIfEmpty("touch");

        setUpList("cpu", PROP + "cpu_max", "2016000");
        setUpGpu();
        if (new File(CPU_BOOST).exists()) {
            setUpSwitch("touch_boost", !"0".equals(SystemProperties.get(PROP_TOUCH_BOOST, "")));
        } else {
            remove("touch_boost");
        }
        setUpIoScheduler();
        setUpKernelList("tcp", PROP_TCP, KernelFile.readWords(TCP_AVAILABLE), null, KernelFile.read(TCP));

        setUpBattery();

        ExternalApp.updateTiles(mContext);
        setUpApp("viper", ExternalApp.VIPER);
        setUpApp("kernelsu", ExternalApp.KERNELSU);
        removeIfEmpty("apps");
    }

    @Override
    public void onStart() {
        super.onStart();
        final Intent battery = mContext.registerReceiver(
                mBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            showBattery(battery);
        }
        refreshCurrent();
    }

    @Override
    public void onStop() {
        super.onStop();
        mContext.unregisterReceiver(mBatteryReceiver);
        mHandler.removeCallbacks(mRefreshCurrent);
    }

    private void setUpLed() {
        final String[] present = new File(LEDS).list();
        final List<String> leds = present == null ? new ArrayList<>() : Arrays.asList(present);
        final boolean red = leds.contains("red");
        final boolean green = leds.contains("green");
        final boolean blue = leds.contains("blue");
        if (!red && !green && !blue) {
            remove("led");
            return;
        }
        setUpList("led_mode", PROP_LED_MODE, MODE_SYSTEM);
        setUpColor("led_color", PROP_LED_COLOR, red, green, blue, green ? 0x00ff00 : red ? 0xff0000 : 0x0000ff);
        setUpColor("led_color2", PROP_LED_COLOR2, red, green, blue, blue ? 0x0000ff : red ? 0xff0000 : 0x00ff00);
        setUpList("led_period", PROP_LED_PERIOD, "2000");
        updateLedDependencies(SystemProperties.get(PROP_LED_MODE, MODE_SYSTEM));
    }

    private void setUpColor(String key, String property, boolean red, boolean green, boolean blue,
            int defaultColor) {
        int color = defaultColor;
        final String value = SystemProperties.get(property, "");
        if (value.matches("[0-9a-f]{6}")) {
            color = Integer.parseInt(value, 16);
        }
        final ColorPreference preference = (ColorPreference) findPreference(key);
        preference.setLeds(red, green, blue);
        preference.setColor(color);
        preference.setOnPreferenceChangeListener(this);
    }

    private void updateLedDependencies(String mode) {
        final boolean alternate = "alternate".equals(mode);
        final boolean moving = alternate || Arrays.asList("blink", "breathe", "rainbow").contains(mode);
        findPreference("led_color").setEnabled("on".equals(mode) || moving && !"rainbow".equals(mode));
        findPreference("led_color2").setEnabled(alternate);
        findPreference("led_period").setEnabled(moving);
    }

    private void setUpGpu() {
        final List<String> speeds = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (String speed : KernelFile.readWords(GPU + "gpu_available_frequencies")) {
            final long hz = Long.parseLong(speed);
            // The lowest value is the idle clock
            if (hz >= GPU_IDLE_HZ && !speeds.contains(speed)) {
                speeds.add(speed);
                names.add(hz / 1_000_000 + "\u00a0MHz");
            }
        }
        setUpKernelList("gpu", PROP_GPU, speeds.toArray(new String[0]), names.toArray(new String[0]),
                KernelFile.read(GPU + "max_gpuclk"));
    }

    /** The kernel writes for example "noop [deadline] bfq". */
    private void setUpIoScheduler() {
        final String[] schedulers = KernelFile.readWords(IO_SCHEDULER);
        String current = "";
        for (int i = 0; i < schedulers.length; i++) {
            if (schedulers[i].startsWith("[")) {
                schedulers[i] = schedulers[i].substring(1, schedulers[i].length() - 1);
                current = schedulers[i];
            }
        }
        setUpKernelList("io_scheduler", PROP_IO_SCHEDULER, schedulers, null, current);
    }

    /** List of the values that the running kernel offers. The saved value may come from another kernel. */
    private void setUpKernelList(String key, String property, String[] values, String[] entries, String current) {
        if (values.length < 2) {
            remove(key);
            return;
        }
        final ListPreference list = (ListPreference) findPreference(key);
        list.setEntryValues(values);
        list.setEntries(entries == null ? values : entries);
        setUpList(key, property, current);
        if (list.getEntry() == null) {
            list.setValue(current);
            updateSummary(list);
        }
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

    private void setUpApp(String key, ExternalApp app) {
        final Intent intent = app.getIntent(mContext);
        if (intent == null) {
            remove(key);
        } else {
            findPreference(key).setIntent(intent);
        }
    }

    private static void updateSummary(ListPreference list) {
        final CharSequence entry = list.getEntry();
        // ListPreference formats its summary: a percent sign must be doubled
        list.setSummary(entry == null ? "" : entry.toString().replace("%", "%%"));
    }

    private void remove(String key) {
        final Preference preference = findPreference(key);
        preference.getParent().removePreference(preference);
    }

    private void removeIfEmpty(String key) {
        if (((PreferenceGroup) findPreference(key)).getPreferenceCount() == 0) {
            remove(key);
        }
    }

    private void setUpBattery() {
        final int cycles = BatteryInfo.getCycles();
        if (cycles < 0) {
            remove("battery_cycles");
        } else {
            findPreference("battery_cycles").setSummary(String.format("%d", cycles));
        }
        final int capacity = BatteryInfo.getCapacity();
        final int designCapacity = BatteryInfo.getDesignCapacity();
        if (capacity < 0) {
            remove("battery_capacity");
        } else {
            findPreference("battery_capacity").setSummary(designCapacity < 0
                    ? String.format("%d\u00a0mAh", capacity)
                    : String.format("%d\u00a0/ %d\u00a0mAh", capacity, designCapacity));
        }
    }

    private void showBattery(Intent battery) {
        findPreference("battery_voltage").setSummary(String.format("%.2f\u00a0V",
                battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f));
        findPreference("battery_temperature").setSummary(String.format("%.1f\u00a0°C",
                battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f));
    }

    private void refreshCurrent() {
        // The sign depends on the kernel, and Android already shows whether the battery charges
        final int microamps = mContext.getSystemService(BatteryManager.class)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        findPreference("battery_current").setSummary(microamps == Integer.MIN_VALUE
                ? "" : String.format("%d\u00a0mA", Math.abs(microamps / 1000)));
        mHandler.postDelayed(mRefreshCurrent, BATTERY_REFRESH_MS);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        final String key = preference.getKey();
        switch (key) {
            case "gesture":
                return set(PROP_GESTURE, (Boolean) newValue ? "1" : "0");
            case "touch_boost":
                return set(PROP_TOUCH_BOOST, (Boolean) newValue ? TOUCH_BOOST_KHZ : "0");
            case "led_color":
                return set(PROP_LED_COLOR, toText((Integer) newValue));
            case "led_color2":
                return set(PROP_LED_COLOR2, toText((Integer) newValue));
            case "led_mode":
                // What the screen shows, also when it was never changed
                set(PROP_LED_COLOR, toText(((ColorPreference) findPreference("led_color")).getColor()));
                set(PROP_LED_COLOR2, toText(((ColorPreference) findPreference("led_color2")).getColor()));
                break;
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

        if ("led_mode".equals(key)) {
            updateLedDependencies(value);
            if (MODE_SYSTEM.equals(value)) {
                enableSystemLights();
            }
        } else if ("vibration".equals(key)) {
            mHandler.removeCallbacks(mVibrate);
            mHandler.postDelayed(mVibrate, VIBRATION_DELAY_MS);
        }
        return true;
    }

    private static String toText(int color) {
        return String.format(Locale.ROOT, "%06x", color);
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

    private void vibrate() {
        mContext.getSystemService(Vibrator.class).vibrate(
                VibrationEffect.createOneShot(VIBRATION_MS, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** Charging and notification lights of LineageOS: the first version of this app switched them off. */
    private void enableSystemLights() {
        final ContentResolver resolver = mContext.getContentResolver();
        final ContentValues values = new ContentValues();
        values.put("name", BATTERY_LIGHT_ENABLED);
        values.put("value", "1");
        try {
            resolver.insert(LINEAGE_SYSTEM, values);
            Settings.System.putInt(resolver, NOTIFICATION_LIGHT_PULSE, 1);
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot enable the system lights", e);
        }
    }
}
