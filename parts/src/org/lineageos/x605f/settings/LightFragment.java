/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceScreen;

import java.util.Arrays;
import java.util.List;

/** Colour and effect of the notifications of one app, or of all the others. */
public class LightFragment extends PageFragment {

    /** Argument: empty for all the other apps. */
    static final String PACKAGE = "package";

    private static final long PREVIEW_MS = 6000;
    private static final int[] EFFECT_NAMES = {R.string.led_effect_steady, R.string.led_mode_blink,
            R.string.led_mode_breathe, R.string.led_mode_alternate, R.string.led_mode_rainbow};

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mStop = Light::stopPreview;

    private String getPackage() {
        return getArguments().getString(PACKAGE, "");
    }

    @Override
    String getTitle() {
        final PackageManager packages = getAppContext().getPackageManager();
        final ApplicationInfo app = AppLightsFragment.findApp(packages, getPackage());
        return app != null ? app.loadLabel(packages).toString()
                : getPackage().isEmpty() ? getString(R.string.app_lights_others) : getPackage();
    }

    static String describe(Context context, Light light) {
        final String effect = context.getString(EFFECT_NAMES[light.effect.ordinal()]);
        return light.effect == Light.Effect.RAINBOW ? effect
                : effect + ". " + ColorPreference.getName(context, light.color)
                + (light.effect == Light.Effect.ALTERNATE
                        ? " / " + ColorPreference.getName(context, light.color2) : "");
    }

    @Override
    void build(PreferenceScreen screen) {
        final Context context = getAppContext();
        final Light saved = Light.getApps(context).get(getPackage());
        final Light light = saved != null ? saved : getPackage().isEmpty() ? Light.getDefault(context) : new Light();

        final List<String> effects = Arrays.asList("STEADY", "BLINK", "BREATHE", "ALTERNATE", "RAINBOW");
        final String[] names = new String[EFFECT_NAMES.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(EFFECT_NAMES[i]);
        }
        addList(screen, getString(R.string.led_effect), effects, Arrays.asList(names), light.effect.name(), value -> {
            light.effect = Light.Effect.valueOf(value);
            save(light);
        });
        if (light.effect != Light.Effect.RAINBOW) {
            addColor(screen, getString(R.string.led_color), light.color, value -> {
                light.color = value;
                save(light);
            });
        }
        if (light.effect == Light.Effect.ALTERNATE) {
            addColor(screen, getString(R.string.led_color2), light.color2, value -> {
                light.color2 = value;
                save(light);
            });
        }
        if (light.effect != Light.Effect.STEADY) {
            LedFragment.addPeriods(this, screen, String.valueOf(light.periodMs), value -> {
                light.periodMs = Integer.parseInt(value);
                save(light);
            });
        }
        addButton(screen, getString(R.string.led_test), null, () -> preview(light));
        if (!getPackage().isEmpty()) {
            addButton(screen, getString(R.string.delete), null, () -> {
                Light.saveApp(context, getPackage(), null);
                getActivity().onBackPressed();
            });
        }
    }

    private void save(Light light) {
        if (getPackage().isEmpty()) {
            light.saveDefault(getAppContext());
        } else {
            Light.saveApp(getAppContext(), getPackage(), light);
        }
        preview(light);
    }

    private void preview(Light light) {
        light.startPreview();
        mHandler.removeCallbacks(mStop);
        mHandler.postDelayed(mStop, PREVIEW_MS);
    }

    @Override
    public void onStop() {
        super.onStop();
        mHandler.removeCallbacks(mStop);
        Light.stopPreview();
    }
}
