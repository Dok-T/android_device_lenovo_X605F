/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.preference.PreferenceScreen;

import java.util.Collections;
import java.util.List;

/** Double tap to wake (hardware/touch) and strength of the vibrator. */
public class TouchFragment extends KernelFragment {

    private static final String GESTURE = "/sys/bus/i2c/devices/3-0038/fts_gesture_mode";
    private static final String GESTURE_PROPERTY = Tweak.PROPERTY + "gesture";

    /** Time for init to write the new strength before the vibration that shows it. */
    private static final long VIBRATION_DELAY_MS = 300;
    private static final long VIBRATION_MS = 250;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mVibrate = () -> getAppContext().getSystemService(Vibrator.class).vibrate(
            VibrationEffect.createOneShot(VIBRATION_MS, VibrationEffect.DEFAULT_AMPLITUDE));

    static boolean isAvailable() {
        return KernelFile.exists(GESTURE) || Tweak.VIBRATION.isAvailable();
    }

    @Override
    String getTitle() {
        return getString(R.string.touch_category);
    }

    @Override
    List<Tweak> getTweaks() {
        return Collections.singletonList(Tweak.VIBRATION);
    }

    @Override
    void build(PreferenceScreen screen) {
        if (KernelFile.exists(GESTURE)) {
            addSwitch(screen, getString(R.string.double_tap), null,
                    "1".equals(SystemProperties.get(GESTURE_PROPERTY, "0")),
                    checked -> Tweak.setProperty(GESTURE_PROPERTY, checked ? "1" : "0"));
        }
        addSection(screen, null, Tweak.VIBRATION);
        if (Tweak.VIBRATION.isAvailable()) {
            addButton(screen, getString(R.string.vibration_test), null, this::vibrate);
        }
    }

    private void vibrate() {
        mHandler.removeCallbacks(mVibrate);
        mHandler.postDelayed(mVibrate, VIBRATION_DELAY_MS);
    }

    @Override
    void onChange(Tweak tweak, String value) {
        super.onChange(tweak, value);
        vibrate();
    }
}
