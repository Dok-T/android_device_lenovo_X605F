/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/** Groups of settings in one tap, and when to change them automatically. */
public class ProfilesFragment extends PageFragment {

    @Override
    String getTitle() {
        return getString(R.string.profiles);
    }

    @Override
    void build(PreferenceScreen screen) {
        final Context context = getAppContext();
        final Profile active = Profile.getActive(context);
        final List<Profile> profiles = Profile.getAll(context);
        for (Profile profile : profiles) {
            final boolean isActive = active != null && active.getId().equals(profile.getId());
            final Preference preference = addButton(screen, profile.getTitle(context),
                    isActive ? getString(R.string.active) : profile.getSummary(context), () -> choose(profile));
            preference.setIcon(isActive ? R.drawable.ic_checked : R.drawable.ic_unchecked);
        }
        if (active == null) {
            final Preference custom = addInfo(screen, getString(R.string.profile_custom), getString(R.string.active));
            custom.setIcon(R.drawable.ic_checked);
        }
        addButton(screen, getString(R.string.profile_save), null, this::askName).setIcon(R.drawable.ic_add);

        final PreferenceGroup automatic = addCategory(screen, getString(R.string.auto_category));
        addAutomatic(automatic, getString(R.string.auto_charging), Preferences.AUTO_CHARGING, profiles);
        addAutomatic(automatic, getString(R.string.auto_low), Preferences.AUTO_LOW, profiles);
    }

    private void addAutomatic(PreferenceGroup parent, String title, String key, List<Profile> profiles) {
        final Context context = getAppContext();
        final List<String> values = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        values.add("");
        names.add(getString(R.string.none));
        for (Profile profile : profiles) {
            values.add(profile.getId());
            names.add(profile.getTitle(context));
        }
        final String saved = Preferences.get(context).getString(key, "");
        addList(parent, title, values, names, values.contains(saved) ? saved : "", value -> {
            Preferences.get(context).edit().putString(key, value).apply();
            AutomationService.update(context);
        });
    }

    private void choose(Profile profile) {
        final Context context = getAppContext();
        if (!profile.isSaved()) {
            profile.apply(context);
            rebuild();
            return;
        }
        new AlertDialog.Builder(getActivity())
                .setTitle(profile.getTitle(context))
                .setPositiveButton(R.string.apply, (dialog, which) -> {
                    profile.apply(context);
                    rebuild();
                })
                .setNeutralButton(R.string.delete, (dialog, which) -> {
                    profile.delete(context);
                    rebuild();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void askName() {
        final EditText name = new EditText(getActivity());
        name.setHint(R.string.name);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine();
        final FrameLayout frame = new FrameLayout(getActivity());
        final int margin = Math.round(20 * getResources().getDisplayMetrics().density);
        frame.setPadding(margin, margin / 2, margin, 0);
        frame.addView(name);
        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.profile_save)
                .setView(frame)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    final String text = name.getText().toString().trim();
                    if (!text.isEmpty()) {
                        Profile.save(getAppContext(), text);
                        rebuild();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
