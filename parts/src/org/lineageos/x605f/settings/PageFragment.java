/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import java.util.List;
import java.util.function.Consumer;

/** A screen of settings built in code, because the settings depend on the running kernel. */
public abstract class PageFragment extends PreferenceFragment {

    private Context mContext;

    /** Context for what outlives the screen. */
    final Context getAppContext() {
        return mContext;
    }

    abstract String getTitle();

    abstract void build(PreferenceScreen screen);

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mContext = getActivity().getApplicationContext();
        setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getActivity()));
    }

    @Override
    public void onResume() {
        super.onResume();
        getActivity().setTitle(getTitle());
        rebuild();
    }

    /** One change can affect other settings: show everything again. */
    final void rebuild() {
        final PreferenceScreen screen = getPreferenceScreen();
        if (screen == null || getActivity() == null) {
            return;
        }
        final android.widget.ListView list = getView() == null ? null : getView().findViewById(android.R.id.list);
        final android.os.Parcelable position = list == null ? null : list.onSaveInstanceState();
        screen.removeAll();
        build(screen);
        if (position != null) {
            list.onRestoreInstanceState(position);
        }
    }

    final PreferenceGroup addCategory(PreferenceGroup parent, CharSequence title) {
        final PreferenceCategory category = new PreferenceCategory(getActivity());
        category.setTitle(title);
        parent.addPreference(category);
        return category;
    }

    final Preference addText(PreferenceGroup parent, CharSequence title, CharSequence summary) {
        final Preference preference = new Preference(getActivity());
        preference.setPersistent(false);
        preference.setTitle(title);
        preference.setSummary(summary);
        parent.addPreference(preference);
        return preference;
    }

    /** Text that cannot be tapped. */
    final Preference addInfo(PreferenceGroup parent, CharSequence title, CharSequence summary) {
        final Preference preference = addText(parent, title, summary);
        preference.setSelectable(false);
        return preference;
    }

    final Preference addButton(PreferenceGroup parent, CharSequence title, CharSequence summary, Runnable action) {
        final Preference preference = addText(parent, title, summary);
        preference.setOnPreferenceClickListener(clicked -> {
            action.run();
            return true;
        });
        return preference;
    }

    final Preference addPage(PreferenceGroup parent, CharSequence title, CharSequence summary, int icon,
            Class<? extends android.app.Fragment> page) {
        final Preference preference = addText(parent, title, summary);
        if (icon != 0) {
            preference.setIcon(icon);
        }
        preference.setFragment(page.getName());
        return preference;
    }

    final void addSwitch(PreferenceGroup parent, CharSequence title, CharSequence summary, boolean checked,
            Consumer<Boolean> action) {
        final SwitchPreference preference = new SwitchPreference(getActivity());
        preference.setPersistent(false);
        preference.setTitle(title);
        preference.setSummary(summary);
        preference.setChecked(checked);
        preference.setOnPreferenceChangeListener((changed, value) -> {
            action.accept((Boolean) value);
            return true;
        });
        parent.addPreference(preference);
    }

    final ListPreference addList(PreferenceGroup parent, CharSequence title, List<String> values,
            List<String> entries, String value, Consumer<String> action) {
        final ListPreference list = new ListPreference(getActivity());
        list.setPersistent(false);
        list.setTitle(title);
        list.setDialogTitle(title);
        list.setEntryValues(values.toArray(new String[0]));
        list.setEntries(entries.toArray(new String[0]));
        list.setValue(value);
        final int index = values.indexOf(value);
        setListSummary(list, index < 0 ? value : entries.get(index));
        list.setOnPreferenceChangeListener((changed, newValue) -> {
            action.accept((String) newValue);
            rebuild();
            return false;
        });
        parent.addPreference(list);
        return list;
    }

    static void setListSummary(ListPreference list, String summary) {
        // ListPreference formats its summary: a percent sign must be doubled
        list.setSummary(summary.replace("%", "%%"));
    }

    final void addColor(PreferenceGroup parent, CharSequence title, int color, Consumer<Integer> action) {
        final ColorPreference preference = new ColorPreference(getActivity(), null);
        preference.setPersistent(false);
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setColor(color);
        preference.setOnPreferenceChangeListener((changed, value) -> {
            action.accept((Integer) value);
            return true;
        });
        parent.addPreference(preference);
    }

    /** Asks before an action that cannot be undone. */
    final void confirm(CharSequence title, int button, Runnable action) {
        new AlertDialog.Builder(getActivity())
                .setTitle(title)
                .setPositiveButton(button, (dialog, which) -> action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
