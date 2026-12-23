/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Colour and effect of a notification. LineageOS stores a colour and two durations for each app, and gives them to the
 * light service (hardware/light) as they are. Effects other than blinking use a special second duration, which holds
 * the effect and the second colour: hardware/light/Leds.cpp reads the same bits.
 */
final class Light {

    enum Effect {
        STEADY(0), BLINK(0), BREATHE(1), ALTERNATE(2), RAINBOW(3);

        private final int mCode;

        Effect(int code) {
            mCode = code;
        }
    }

    static final int RGB = 0xffffff;
    /** LineageOS replaces the colour 0 with its own choice, but keeps an opaque black: the LED stays off. */
    static final int OPAQUE = 0xff000000;
    private static final int SPECIAL = 0x40000000;
    private static final int CODE_SHIFT = 24;
    private static final int CODE_MASK = 0x3f;

    // LineageSettings.System
    static final String CHARGE_ENABLED = "battery_light_enabled";
    static final String CHARGE_LOW = "battery_light_low_color";
    static final String CHARGE_MEDIUM = "battery_light_medium_color";
    static final String CHARGE_FULL = "battery_light_full_color";
    static final String AUTO_COLOR = "notification_light_color_auto";
    private static final String DEFAULT_COLOR = "notification_light_pulse_default_color";
    private static final String DEFAULT_ON = "notification_light_pulse_default_led_on";
    private static final String DEFAULT_OFF = "notification_light_pulse_default_led_off";
    private static final String APPS_ENABLED = "notification_light_pulse_custom_enable";
    private static final String APPS = "notification_light_pulse_custom_values";
    /** Settings.System */
    static final String NOTIFICATIONS_ENABLED = "notification_light_pulse";

    private static final String TAG = "X605FSettings";
    private static final Uri LINEAGE_SETTINGS = Uri.parse("content://lineagesettings");
    private static final String VALUE = "value";

    private static final String PREVIEW = "sys.x605f.led.preview";

    int color = 0x00ff00;
    int color2 = 0x0000ff;
    int periodMs = 2000;
    Effect effect = Effect.BLINK;

    int getOnMs() {
        switch (effect) {
            case STEADY:
                // NotificationManagerService: always on
                return 1;
            case BLINK:
                return periodMs / 2;
            default:
                return periodMs;
        }
    }

    int getOffMs() {
        switch (effect) {
            case STEADY:
                return 0;
            case BLINK:
                return periodMs / 2;
            default:
                return SPECIAL | effect.mCode << CODE_SHIFT | color2 & RGB;
        }
    }

    static Light from(int color, int onMs, int offMs) {
        final Light light = new Light();
        light.color = color & RGB;
        if (offMs == 0 || onMs == 0) {
            light.effect = Effect.STEADY;
        } else if ((offMs & SPECIAL) != 0) {
            final int code = offMs >> CODE_SHIFT & CODE_MASK;
            for (Effect effect : Effect.values()) {
                if (effect.mCode == code) {
                    light.effect = effect;
                }
            }
            light.color2 = offMs & RGB;
            light.periodMs = onMs;
        } else {
            light.periodMs = onMs + offMs;
        }
        return light;
    }

    static Light getDefault(Context context) {
        return from(getInt(context, DEFAULT_COLOR, 0xffffff), getInt(context, DEFAULT_ON, 1000),
                getInt(context, DEFAULT_OFF, 1000));
    }

    void saveDefault(Context context) {
        put(context, DEFAULT_COLOR, String.valueOf(color | OPAQUE));
        put(context, DEFAULT_ON, String.valueOf(getOnMs()));
        put(context, DEFAULT_OFF, String.valueOf(getOffMs()));
    }

    /** Package name to light, as LineageOS writes it: "package=colour;on;off|package=..." */
    static Map<String, Light> getApps(Context context) {
        final Map<String, Light> lights = new TreeMap<>();
        for (String app : get(context, APPS, "").split("\\|")) {
            final String[] parts = app.split("[=;]");
            if (parts.length != 4) {
                continue;
            }
            try {
                lights.put(parts[0], from(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                        Integer.parseInt(parts[3])));
            } catch (NumberFormatException e) {
                Log.w(TAG, "Light of " + parts[0], e);
            }
        }
        return lights;
    }

    /** A null light removes the app. */
    static void saveApp(Context context, String packageName, Light light) {
        final Map<String, Light> lights = getApps(context);
        if (light == null) {
            lights.remove(packageName);
        } else {
            lights.put(packageName, light);
        }
        final StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Light> entry : lights.entrySet()) {
            final Light value = entry.getValue();
            text.append(text.length() == 0 ? "" : "|").append(entry.getKey()).append('=')
                    .append(value.color | OPAQUE)
                    .append(';').append(value.getOnMs()).append(';').append(value.getOffMs());
        }
        put(context, APPS, text.toString());
        put(context, APPS_ENABLED, "1");
    }

    /** Show this light at once, whatever the LED mode. */
    void startPreview() {
        Tweak.setProperty(PREVIEW, String.format(Locale.ROOT, "%06x;%d;%d", color & RGB, getOnMs(), getOffMs()));
    }

    static void stopPreview() {
        Tweak.setProperty(PREVIEW, "");
    }

    static int getInt(Context context, String name, int defaultValue) {
        try {
            return Integer.parseInt(get(context, name, ""));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static String get(Context context, String name, String defaultValue) {
        try {
            final Bundle result = context.getContentResolver().call(LINEAGE_SETTINGS, "GET_system", name, null);
            final String value = result == null ? null : result.getString(VALUE);
            return value == null ? defaultValue : value;
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot read " + name, e);
            return defaultValue;
        }
    }

    static void put(Context context, String name, String value) {
        final Bundle args = new Bundle();
        args.putString(VALUE, value);
        try {
            context.getContentResolver().call(LINEAGE_SETTINGS, "PUT_system", name, args);
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot write " + name, e);
        }
    }

    /** Charging and notification lights of LineageOS: the first version of this app switched them off. */
    static void enableSystemLights(Context context) {
        put(context, CHARGE_ENABLED, "1");
        try {
            Settings.System.putInt(context.getContentResolver(), NOTIFICATIONS_ENABLED, 1);
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot enable the notification light", e);
        }
    }
}
