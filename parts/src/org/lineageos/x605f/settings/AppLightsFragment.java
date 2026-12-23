/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Colour of the LED for the notifications of each app. */
public class AppLightsFragment extends PageFragment {

    @Override
    String getTitle() {
        return getString(R.string.app_lights);
    }

    @Override
    void build(PreferenceScreen screen) {
        final Context context = getAppContext();
        final PreferenceGroup apps = addCategory(screen, getString(R.string.apps_category));
        final PackageManager packages = context.getPackageManager();
        for (Map.Entry<String, Light> entry : Light.getApps(context).entrySet()) {
            final ApplicationInfo app = findApp(packages, entry.getKey());
            final Preference preference = addText(apps, app == null ? entry.getKey() : app.loadLabel(packages),
                    LightFragment.describe(context, entry.getValue()));
            if (app != null) {
                preference.setIcon(app.loadIcon(packages));
            }
            openLight(preference, entry.getKey());
        }
        addButton(apps, getString(R.string.app_lights_add), null, this::chooseApp).setIcon(R.drawable.ic_add);

        final PreferenceGroup others = addCategory(screen, getString(R.string.app_lights_others));
        final boolean automatic = Light.getInt(context, Light.AUTO_COLOR, 1) != 0;
        addSwitch(others, getString(R.string.app_lights_auto), null, automatic, checked -> {
            Light.put(context, Light.AUTO_COLOR, checked ? "1" : "0");
            getView().post(this::rebuild);
        });
        if (!automatic) {
            openLight(addText(others, getString(R.string.app_lights_others),
                    LightFragment.describe(context, Light.getDefault(context))), "");
        }
    }

    private void openLight(Preference preference, String packageName) {
        preference.setFragment(LightFragment.class.getName());
        preference.getExtras().putString(LightFragment.PACKAGE, packageName);
    }

    static ApplicationInfo findApp(PackageManager packages, String packageName) {
        try {
            return packages.getApplicationInfo(packageName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private void chooseApp() {
        final PackageManager packages = getAppContext().getPackageManager();
        final Map<String, Light> known = Light.getApps(getAppContext());
        // In alphabetical order. Two apps can have the same name.
        final Map<String, ApplicationInfo> apps = new TreeMap<>(java.text.Collator.getInstance());
        for (ResolveInfo app : packages.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            final ApplicationInfo info = app.activityInfo.applicationInfo;
            if (known.containsKey(info.packageName)) {
                continue;
            }
            String name = info.loadLabel(packages).toString();
            if (apps.containsKey(name) && !apps.get(name).packageName.equals(info.packageName)) {
                name += " (" + info.packageName + ")";
            }
            apps.put(name, info);
        }
        final List<String> names = new ArrayList<>(apps.keySet());
        final int iconSize = Math.round(32 * getResources().getDisplayMetrics().density);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(getActivity(),
                android.R.layout.simple_list_item_1, names) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                final TextView view = (TextView) super.getView(position, convertView, parent);
                final android.graphics.drawable.Drawable icon = apps.get(names.get(position)).loadIcon(packages);
                icon.setBounds(0, 0, iconSize, iconSize);
                view.setCompoundDrawablesRelative(icon, null, null, null);
                view.setCompoundDrawablePadding(iconSize / 2);
                return view;
            }
        };
        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.app_lights_add)
                .setAdapter(adapter, (dialog, which) -> {
                    Light.saveApp(getAppContext(), apps.get(names.get(which)).packageName, new Light());
                    rebuild();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
