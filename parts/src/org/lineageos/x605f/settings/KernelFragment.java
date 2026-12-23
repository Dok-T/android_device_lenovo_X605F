/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Screen of kernel settings. Those that the running kernel does not have are hidden. */
public abstract class KernelFragment extends PageFragment {

    /** Time for init to change the governor, which brings its own settings. */
    private static final long REBUILD_DELAY_MS = 700;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mRebuild = this::rebuild;

    /** What the reset button of this screen covers. */
    abstract List<Tweak> getTweaks();

    @Override
    public void onStop() {
        super.onStop();
        mHandler.removeCallbacks(mRebuild);
    }

    /** Adds nothing if the kernel has none of these settings. */
    final void addSection(PreferenceScreen screen, CharSequence title, Tweak... tweaks) {
        PreferenceGroup category = null;
        for (Tweak tweak : tweaks) {
            if (!tweak.isAvailable()) {
                continue;
            }
            if (category == null) {
                category = title == null ? screen : addCategory(screen, title);
            }
            addTweak(category, tweak);
        }
    }

    private void addTweak(PreferenceGroup parent, Tweak tweak) {
        final Context context = getActivity();
        final String title = tweak.getTitle(context);
        final String value = tweak.getValue();
        switch (tweak.getKind()) {
            case SWITCH:
                addSwitch(parent, title, null, !"0".equals(value), checked -> onChange(tweak, checked ? "1" : "0"));
                break;
            case CHOICE:
                final List<String> entries = new ArrayList<>();
                for (String option : tweak.getOptions()) {
                    entries.add(tweak.format(context, option));
                }
                final ListPreference list = addList(parent, title, tweak.getOptions(), entries, value,
                        option -> onChange(tweak, option));
                setListSummary(list, getSummary(tweak));
                break;
            default:
                addSlider(parent, tweak, title, value);
                break;
        }
    }

    private void addSlider(PreferenceGroup parent, Tweak tweak, String title, String value) {
        final Context context = getActivity();
        final int min = tweak.getMin();
        final int max = tweak.getMax(context);
        final int defaultValue = toNumber(tweak.getDefault(context), min, max);
        final SliderPreference slider = new SliderPreference(context, min, max, tweak.getStep(), defaultValue,
                number -> tweak.format(getAppContext(), String.valueOf(number)));
        slider.setTitle(title);
        slider.setDialogTitle(title);
        slider.setValue(toNumber(value, min, max));
        slider.setSummary(getSummary(tweak));
        slider.setOnPreferenceChangeListener((changed, number) -> {
            onChange(tweak, String.valueOf(number));
            slider.setSummary(getSummary(tweak));
            return true;
        });
        parent.addPreference(slider);
    }

    private static int toNumber(String text, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(text)));
        } catch (NumberFormatException e) {
            return min;
        }
    }

    /** The value, and the one of the kernel when it differs. */
    private String getSummary(Tweak tweak) {
        final Context context = getAppContext();
        final String value = tweak.format(context, tweak.getValue());
        return tweak.isChanged(context)
                ? value + " (" + context.getString(R.string.default_value,
                        tweak.format(context, tweak.getDefault(context))) + ")"
                : value;
    }

    void onChange(Tweak tweak, String value) {
        tweak.set(getAppContext(), value);
        Preferences.get(getAppContext()).edit().putString(Preferences.PROFILE, "").apply();
        if (tweak == Tweak.CPU_GOVERNOR) {
            rebuildLater();
        }
    }

    final void rebuildLater() {
        mHandler.removeCallbacks(mRebuild);
        mHandler.postDelayed(mRebuild, REBUILD_DELAY_MS);
    }

    final void addReset(PreferenceScreen screen) {
        final Preference reset = addButton(screen, getString(R.string.reset), getString(R.string.reset_summary),
                () -> confirm(getString(R.string.reset), android.R.string.ok, () -> {
                    resetAll();
                    rebuildLater();
                }));
        reset.setIcon(R.drawable.ic_reset);
    }

    void resetAll() {
        for (Tweak tweak : getTweaks()) {
            tweak.reset(getAppContext());
        }
    }

    /** Processor. */
    public static class Processor extends KernelFragment {

        @Override
        String getTitle() {
            return getString(R.string.cpu_page);
        }

        @Override
        List<Tweak> getTweaks() {
            return Arrays.asList(Tweak.CPU_MAX, Tweak.CPU_MIN, Tweak.CPU_GOVERNOR, Tweak.CPU_CORES, Tweak.TOUCH_BOOST,
                    Tweak.TOUCH_BOOST_MS, Tweak.APP_BOOST, Tweak.PREFER_IDLE, Tweak.RATE_UP, Tweak.RATE_DOWN,
                    Tweak.HISPEED_LOAD, Tweak.HISPEED_FREQ);
        }

        @Override
        void build(PreferenceScreen screen) {
            addSection(screen, getString(R.string.speed), Tweak.CPU_MAX, Tweak.CPU_MIN, Tweak.CPU_GOVERNOR,
                    Tweak.CPU_CORES);
            addSection(screen, getString(R.string.reactivity), Tweak.TOUCH_BOOST, Tweak.TOUCH_BOOST_MS,
                    Tweak.APP_BOOST, Tweak.PREFER_IDLE);
            addSection(screen, "schedutil", Tweak.RATE_UP, Tweak.RATE_DOWN, Tweak.HISPEED_LOAD, Tweak.HISPEED_FREQ);
            addReset(screen);
        }
    }

    /** Graphics. */
    public static class Graphics extends KernelFragment {

        @Override
        String getTitle() {
            return getString(R.string.gpu_page);
        }

        @Override
        List<Tweak> getTweaks() {
            return Arrays.asList(Tweak.GPU_MAX, Tweak.GPU_MIN, Tweak.GPU_GOVERNOR, Tweak.GPU_IDLE, Tweak.GPU_AWAKE);
        }

        @Override
        void build(PreferenceScreen screen) {
            addSection(screen, null, Tweak.GPU_MAX, Tweak.GPU_MIN, Tweak.GPU_GOVERNOR, Tweak.GPU_IDLE,
                    Tweak.GPU_AWAKE);
            addReset(screen);
        }
    }

    /** Memory, storage and network. */
    public static class Memory extends KernelFragment {

        @Override
        String getTitle() {
            return getString(R.string.memory_page);
        }

        @Override
        List<Tweak> getTweaks() {
            return Arrays.asList(Tweak.SWAPPINESS, Tweak.CACHE_PRESSURE, Tweak.PAGE_CLUSTER, Tweak.WATERMARK,
                    Tweak.DIRTY, Tweak.DIRTY_BACKGROUND, Tweak.IO_SCHEDULER, Tweak.READ_AHEAD, Tweak.REQUESTS,
                    Tweak.TCP_CONTROL);
        }

        @Override
        void build(PreferenceScreen screen) {
            addSection(screen, getString(R.string.memory), Tweak.SWAPPINESS, Tweak.CACHE_PRESSURE,
                    Tweak.PAGE_CLUSTER, Tweak.WATERMARK, Tweak.DIRTY, Tweak.DIRTY_BACKGROUND);
            addSection(screen, getString(R.string.storage), Tweak.IO_SCHEDULER, Tweak.READ_AHEAD, Tweak.REQUESTS);
            addSection(screen, getString(R.string.network), Tweak.TCP_CONTROL);
            addReset(screen);
        }
    }

    /** Colours of the display. */
    public static class Display extends KernelFragment {

        /** Red, green, blue, saturation. */
        private static final List<String> TONES = Arrays.asList(
                "256 256 256 255", "256 240 212 255", "224 240 256 255", "256 256 256 285", "256 256 256 128");
        private static final int[] TONE_NAMES = {R.string.standard, R.string.tone_warm, R.string.tone_cool,
                R.string.saturation_vivid, R.string.saturation_grey};

        static boolean isAvailable() {
            return Tweak.SATURATION.isAvailable();
        }

        @Override
        String getTitle() {
            return getString(R.string.display_category);
        }

        @Override
        List<Tweak> getTweaks() {
            return Arrays.asList(Tweak.RED, Tweak.GREEN, Tweak.BLUE, Tweak.SATURATION, Tweak.CONTRAST,
                    Tweak.BRIGHTNESS, Tweak.HUE);
        }

        @Override
        void build(PreferenceScreen screen) {
            final String tone = Tweak.RED.getValue() + " " + Tweak.GREEN.getValue() + " " + Tweak.BLUE.getValue()
                    + " " + Tweak.SATURATION.getValue();
            final List<String> names = new ArrayList<>();
            for (int name : TONE_NAMES) {
                names.add(getString(name));
            }
            final ListPreference list = addList(screen, getString(R.string.tone), TONES, names, tone, this::setTone);
            if (!TONES.contains(tone)) {
                setListSummary(list, getString(R.string.profile_custom));
            }
            addSection(screen, getString(R.string.led_color), Tweak.RED, Tweak.GREEN, Tweak.BLUE);
            addSection(screen, getString(R.string.picture), Tweak.SATURATION, Tweak.CONTRAST, Tweak.BRIGHTNESS,
                    Tweak.HUE);
            addReset(screen);
        }

        private void setTone(String tone) {
            final Tweak[] tweaks = {Tweak.RED, Tweak.GREEN, Tweak.BLUE, Tweak.SATURATION};
            final String[] values = tone.split(" ");
            for (int i = 0; i < tweaks.length; i++) {
                onChange(tweaks[i], values[i]);
            }
        }
    }
}
