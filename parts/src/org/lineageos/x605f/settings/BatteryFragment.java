/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Charging settings and state of the battery. */
public class BatteryFragment extends KernelFragment {

    private static final String CHARGER = "/sys/class/power_supply/battery/battery_charging_enabled";
    private static final List<String> LIMITS = Arrays.asList("60", "70", "80", "85", "90", "95", "100");
    private static final long REFRESH_MS = 2000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mRefresh = this::refreshCurrent;
    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            mBattery = intent;
            showBattery();
        }
    };
    private Intent mBattery;
    private Preference mVoltage;
    private Preference mCurrent;
    private Preference mTemperature;

    @Override
    String getTitle() {
        return getString(R.string.battery_category);
    }

    @Override
    List<Tweak> getTweaks() {
        return Collections.singletonList(Tweak.CHARGE_CURRENT);
    }

    @Override
    void build(PreferenceScreen screen) {
        final PreferenceGroup charging = addCategory(screen, getString(R.string.charging));
        if (KernelFile.exists(CHARGER)) {
            addLimit(charging);
        }
        addSection(screen, null, Tweak.CHARGE_CURRENT);

        final PreferenceGroup state = addCategory(screen, getString(R.string.state));
        final int cycles = BatteryInfo.getCycles();
        if (cycles >= 0) {
            addInfo(state, getString(R.string.battery_cycles), String.format("%d", cycles));
        }
        final int capacity = BatteryInfo.getCapacity();
        final int designCapacity = BatteryInfo.getDesignCapacity();
        if (capacity >= 0) {
            addInfo(state, getString(R.string.battery_capacity), designCapacity < 0
                    ? String.format("%d\u00a0mAh", capacity)
                    : String.format("%d\u00a0/ %d\u00a0mAh", capacity, designCapacity));
        }
        mVoltage = addInfo(state, getString(R.string.battery_voltage), null);
        mCurrent = addInfo(state, getString(R.string.battery_current), null);
        mTemperature = addInfo(state, getString(R.string.battery_temperature), null);
        showBattery();
        refreshCurrent();
    }

    private void addLimit(PreferenceGroup parent) {
        final Context context = getAppContext();
        final List<String> names = new ArrayList<>();
        for (String limit : LIMITS) {
            names.add(NumberFormat.getPercentInstance().format(Integer.parseInt(limit) / 100f));
        }
        final int saved = Preferences.get(context).getInt(Preferences.CHARGE_LIMIT, Preferences.NO_CHARGE_LIMIT);
        setListSummary(addList(parent, getString(R.string.charge_limit), LIMITS, names, String.valueOf(saved),
                value -> {
                    Preferences.get(context).edit().putInt(Preferences.CHARGE_LIMIT, Integer.parseInt(value)).apply();
                    AutomationService.update(context);
                }), NumberFormat.getPercentInstance().format(saved / 100f) + ". "
                + getString(R.string.charge_limit_summary));
    }

    /** The charging current is not a part of the profiles. */
    @Override
    void onChange(Tweak tweak, String value) {
        tweak.set(getAppContext(), value);
    }

    @Override
    public void onStart() {
        super.onStart();
        mBattery = getAppContext().registerReceiver(mReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    @Override
    public void onStop() {
        super.onStop();
        getAppContext().unregisterReceiver(mReceiver);
        mHandler.removeCallbacks(mRefresh);
    }

    private void showBattery() {
        if (mBattery == null || mVoltage == null) {
            return;
        }
        mVoltage.setSummary(String.format("%.2f\u00a0V",
                mBattery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f));
        mTemperature.setSummary(String.format("%.1f\u00a0°C",
                mBattery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f));
    }

    private void refreshCurrent() {
        // The sign depends on the kernel, and Android already shows whether the battery charges
        final int microamps = getAppContext().getSystemService(BatteryManager.class)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        mCurrent.setSummary(microamps == Integer.MIN_VALUE
                ? "" : String.format("%d\u00a0mA", Math.abs(microamps / 1000)));
        mHandler.removeCallbacks(mRefresh);
        mHandler.postDelayed(mRefresh, REFRESH_MS);
    }
}
