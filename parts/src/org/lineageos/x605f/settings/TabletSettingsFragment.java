/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.Intent;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;

/** First screen: the profile, then one entry for each page that the running kernel supports. */
public class TabletSettingsFragment extends PageFragment {

    @Override
    String getTitle() {
        return getString(R.string.app_name);
    }

    @Override
    void build(PreferenceScreen screen) {
        final Context context = getAppContext();
        if (BootReceiver.isPaused()) {
            addButton(screen, getString(R.string.paused), getString(R.string.paused_summary), () -> {
                BootReceiver.resume(context);
                rebuild();
            });
        }
        addPage(screen, getString(R.string.profiles), Profile.getActiveTitle(context), R.drawable.ic_tablet_settings,
                ProfilesFragment.class);
        addPage(screen, getString(R.string.monitor), getString(R.string.monitor_summary), R.drawable.ic_monitor,
                MonitorFragment.class);

        final PreferenceGroup look = addCategory(screen, getString(R.string.look_category));
        if (LedFragment.isAvailable()) {
            addPage(look, getString(R.string.led_category), getString(R.string.led_summary), R.drawable.ic_led,
                    LedFragment.class);
        }
        if (KernelFragment.Display.isAvailable()) {
            addPage(look, getString(R.string.display_category), getString(R.string.display_summary),
                    R.drawable.ic_display, KernelFragment.Display.class);
        }
        if (TouchFragment.isAvailable()) {
            addPage(look, getString(R.string.touch_category), getString(R.string.touch_summary),
                    R.drawable.ic_vibration, TouchFragment.class);
        }

        final PreferenceGroup performance = addCategory(screen, getString(R.string.performance_category));
        addPage(performance, getString(R.string.cpu_page), getSpeeds(Tweak.CPU_MIN, Tweak.CPU_MAX),
                R.drawable.ic_cpu, KernelFragment.Processor.class);
        addPage(performance, getString(R.string.gpu_page), getSpeeds(Tweak.GPU_MIN, Tweak.GPU_MAX),
                R.drawable.ic_gpu, KernelFragment.Graphics.class);
        addPage(performance, getString(R.string.memory_page), Tweak.IO_SCHEDULER.getValue() + ", "
                + Tweak.TCP_CONTROL.getValue(), R.drawable.ic_memory, KernelFragment.Memory.class);
        addPage(performance, getString(R.string.battery_category), getString(R.string.battery_summary),
                R.drawable.ic_battery, BatteryFragment.class);

        ExternalApp.updateTiles(context);
        final Intent viper = ExternalApp.VIPER.getIntent(context);
        final Intent kernelSu = ExternalApp.KERNELSU.getIntent(context);
        if (viper != null || kernelSu != null) {
            final PreferenceGroup apps = addCategory(screen, getString(R.string.apps_category));
            if (viper != null) {
                addText(apps, getString(R.string.viper), null).setIntent(viper);
            }
            if (kernelSu != null) {
                addText(apps, getString(R.string.kernelsu), null).setIntent(kernelSu);
            }
        }
    }

    /** For example "652 MHz – 1804 MHz". */
    private String getSpeeds(Tweak min, Tweak max) {
        final Context context = getAppContext();
        final String top = max.format(context, max.getValue());
        return min.isAvailable() ? min.format(context, min.getValue()) + " – " + top : top;
    }
}
