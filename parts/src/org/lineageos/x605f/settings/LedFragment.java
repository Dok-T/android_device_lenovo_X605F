/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.os.SystemProperties;
import android.preference.ListPreference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;

import java.text.NumberFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Front LED. The light service (hardware/light) reads these properties by itself. */
public class LedFragment extends PageFragment {

    private static final String PROPERTY = Tweak.PROPERTY + "led.";
    private static final String MODE = PROPERTY + "mode";
    private static final String COLOR = PROPERTY + "color";
    private static final String COLOR2 = PROPERTY + "color2";
    private static final String PERIOD = PROPERTY + "period";
    private static final String BRIGHTNESS = PROPERTY + "brightness";
    private static final String PRIORITY = PROPERTY + "priority";
    private static final String AWAKE = PROPERTY + "awake";

    private static final String MODE_SYSTEM = "system";
    private static final List<String> MODES = Arrays.asList(
            MODE_SYSTEM, "off", "on", "blink", "alternate", "breathe", "rainbow");
    private static final List<String> MOVING = Arrays.asList("blink", "alternate", "breathe", "rainbow");

    /** Duration of an effect in milliseconds. */
    static final List<String> PERIODS = Arrays.asList("8000", "4000", "2000", "800", "400");
    private static final List<String> PRIORITIES = Arrays.asList("charging", "notification", "both");
    private static final int MIN_BRIGHTNESS = 25;

    static boolean isAvailable() {
        return KernelFile.exists("/sys/class/leds/red") || KernelFile.exists("/sys/class/leds/green")
                || KernelFile.exists("/sys/class/leds/blue");
    }

    @Override
    String getTitle() {
        return getString(R.string.led_category);
    }

    @Override
    void build(PreferenceScreen screen) {
        final Context context = getAppContext();
        final String mode = SystemProperties.get(MODE, MODE_SYSTEM);
        final int color = getColor(COLOR, 0x00ff00);
        final int color2 = getColor(COLOR2, 0x0000ff);

        addList(screen, getString(R.string.led_mode), MODES, Arrays.asList(getString(R.string.led_mode_system),
                getString(R.string.led_mode_off), getString(R.string.led_mode_on),
                getString(R.string.led_mode_blink), getString(R.string.led_mode_alternate),
                getString(R.string.led_mode_breathe), getString(R.string.led_mode_rainbow)), mode, value -> {
                    // What the screen shows, also when it was never changed
                    setColor(COLOR, color);
                    setColor(COLOR2, color2);
                    Tweak.setProperty(MODE, value);
                    if (MODE_SYSTEM.equals(value)) {
                        Light.enableSystemLights(context);
                    }
                });
        final boolean moving = MOVING.contains(mode);
        if ("on".equals(mode) || moving && !"rainbow".equals(mode)) {
            addColor(screen, getString(R.string.led_color), color, value -> setColor(COLOR, value));
        }
        if ("alternate".equals(mode)) {
            addColor(screen, getString(R.string.led_color2), color2, value -> setColor(COLOR2, value));
        }
        if (moving) {
            addPeriods(this, screen, SystemProperties.get(PERIOD, "2000"),
                    value -> Tweak.setProperty(PERIOD, value));
        }
        addBrightness(screen);

        if (MODE_SYSTEM.equals(mode)) {
            final PreferenceGroup notifications = addCategory(screen, getString(R.string.notifications));
            addPage(notifications, getString(R.string.app_lights), getString(R.string.app_lights_summary), 0,
                    AppLightsFragment.class);
            final List<String> priorities = Arrays.asList(getString(R.string.priority_charging),
                    getString(R.string.priority_notification), getString(R.string.priority_both));
            addList(notifications, getString(R.string.led_priority), PRIORITIES, priorities,
                    SystemProperties.get(PRIORITY, "charging"), value -> Tweak.setProperty(PRIORITY, value));
            addCharging(screen);
        }
        if (MODE_SYSTEM.equals(mode) || moving) {
            addSwitch(screen, getString(R.string.led_awake), getString(R.string.led_awake_summary),
                    "1".equals(SystemProperties.get(AWAKE, "0")),
                    checked -> Tweak.setProperty(AWAKE, checked ? "1" : "0"));
        }
        if (!ColorPreference.isRedDimmable()) {
            addInfo(screen, null, getString(R.string.led_note));
        }
    }

    private void addBrightness(PreferenceScreen screen) {
        final SliderPreference slider = new SliderPreference(getActivity(), MIN_BRIGHTNESS, 100, 25, null,
                LedFragment::toPercent);
        final int brightness = Math.max(MIN_BRIGHTNESS, Math.min(100, SystemProperties.getInt(BRIGHTNESS, 100)));
        slider.setTitle(getString(R.string.brightness));
        slider.setDialogTitle(getString(R.string.brightness));
        slider.setValue(brightness);
        slider.setSummary(toPercent(brightness));
        slider.setOnPreferenceChangeListener((changed, value) -> {
            slider.setSummary(toPercent((Integer) value));
            return Tweak.setProperty(BRIGHTNESS, String.valueOf(value));
        });
        screen.addPreference(slider);
    }

    private static String toPercent(int value) {
        return NumberFormat.getPercentInstance().format(value / 100f);
    }

    private void addCharging(PreferenceScreen screen) {
        final Context context = getAppContext();
        final PreferenceGroup charging = addCategory(screen, getString(R.string.charging));
        final boolean enabled = Light.getInt(context, Light.CHARGE_ENABLED, 1) != 0;
        addSwitch(charging, getString(R.string.charge_light), null, enabled, checked -> {
            Light.put(context, Light.CHARGE_ENABLED, checked ? "1" : "0");
            getView().post(this::rebuild);
        });
        if (!enabled) {
            return;
        }
        // Defaults of Android: config_notificationsBattery*ARGB
        addChargeColor(charging, R.string.charge_low, Light.CHARGE_LOW, 0xff0000);
        addChargeColor(charging, R.string.charging, Light.CHARGE_MEDIUM, 0xffff00);
        addChargeColor(charging, R.string.charge_full, Light.CHARGE_FULL, 0x00ff00);
    }

    private void addChargeColor(PreferenceGroup parent, int title, String name, int defaultColor) {
        addColor(parent, getString(title), Light.getInt(getAppContext(), name, defaultColor),
                value -> Light.put(getAppContext(), name, String.valueOf(value | Light.OPAQUE)));
    }

    static void addPeriods(PageFragment page, PreferenceGroup parent, String period,
            Consumer<String> action) {
        final ListPreference list = page.addList(parent, page.getString(R.string.speed), PERIODS, Arrays.asList(
                page.getString(R.string.speed_very_slow), page.getString(R.string.speed_slow),
                page.getString(R.string.standard), page.getString(R.string.speed_fast),
                page.getString(R.string.speed_very_fast)), period, action);
        if (!PERIODS.contains(period)) {
            // From the LineageOS page or from its defaults
            PageFragment.setListSummary(list, period + "\u00a0ms");
        }
    }

    private static int getColor(String property, int defaultColor) {
        final String value = SystemProperties.get(property, "");
        return value.matches("[0-9a-f]{6}") ? Integer.parseInt(value, 16) : defaultColor;
    }

    private static void setColor(String property, int color) {
        Tweak.setProperty(property, String.format(Locale.ROOT, "%06x", color & Light.RGB));
    }
}
