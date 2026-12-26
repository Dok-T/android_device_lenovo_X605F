/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.Manifest;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.SwitchPreference;
import android.widget.Toast;

public class FaceSettingsFragment extends PreferenceFragment {

    private static final int REQUEST_ENROLL = 2;
    private static final int REQUEST_CAMERA = 3;

    private FaceData mData;
    private Preference mNoLock;
    private SwitchPreference mUse;
    private SwitchPreference mUseInApps;
    private Preference mAdd;
    private SwitchPreference mOpenDirectly;
    private SwitchPreference mRefusePhotos;
    private Preference mDelete;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mData = new FaceData(getActivity());
        addPreferencesFromResource(R.xml.face);
        mNoLock = findPreference("no_lock");
        mUse = (SwitchPreference) findPreference("use");
        mUseInApps = (SwitchPreference) findPreference("use_in_apps");
        mAdd = findPreference("add");
        mOpenDirectly = (SwitchPreference) findPreference("open_directly");
        mRefusePhotos = (SwitchPreference) findPreference("refuse_photos");
        mDelete = findPreference("delete");

        mNoLock.setOnPreferenceClickListener(preference -> {
            startActivity(new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD));
            return true;
        });
        mUse.setOnPreferenceChangeListener((preference, value) -> {
            Agent.setEnabled(getActivity(), (Boolean) value);
            return true;
        });
        if (!AppUse.isAvailable(getActivity())) {
            getPreferenceScreen().removePreference(mUseInApps);
        }
        mUseInApps.setOnPreferenceChangeListener((preference, value) -> {
            mUseInApps.setEnabled(false);
            AppUse.setEnabled(getActivity(), (Boolean) value, this::updateIfShown);
            // Android answers later
            return false;
        });
        mAdd.setOnPreferenceClickListener(preference -> {
            addFace();
            return true;
        });
        mOpenDirectly.setOnPreferenceChangeListener((preference, value) -> {
            mData.getPreferences().edit().putBoolean(FaceData.KEY_OPEN_DIRECTLY, (Boolean) value).apply();
            return true;
        });
        mRefusePhotos.setOnPreferenceChangeListener((preference, value) -> {
            mData.getPreferences().edit().putBoolean(FaceData.KEY_REFUSE_PHOTOS, (Boolean) value).apply();
            return true;
        });
        mDelete.setOnPreferenceClickListener(preference -> {
            new AlertDialog.Builder(getActivity())
                    .setTitle(R.string.delete)
                    .setMessage(R.string.delete_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.delete_button, (dialog, which) -> {
                        Agent.setEnabled(getActivity(), false);
                        AppUse.setEnabled(getActivity(), false, this::updateIfShown);
                        mData.delete();
                        update();
                    })
                    .show();
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        update();
    }

    private void updateIfShown() {
        if (isResumed()) {
            update();
        }
    }

    private void update() {
        final boolean secure = getActivity().getSystemService(KeyguardManager.class).isDeviceSecure();
        final boolean enrolled = secure && mData.isEnrolled();
        if (secure) {
            getPreferenceScreen().removePreference(mNoLock);
        } else {
            getPreferenceScreen().addPreference(mNoLock);
        }
        mUse.setEnabled(enrolled);
        mUse.setChecked(enrolled && Agent.isEnabled(getActivity()));
        mUseInApps.setEnabled(enrolled);
        mUseInApps.setChecked(enrolled && AppUse.isEnabled(getActivity()));
        mAdd.setEnabled(secure);
        mAdd.setTitle(enrolled ? R.string.improve : R.string.add_face);
        mAdd.setSummary(enrolled ? R.string.improve_summary : R.string.add_face_summary);
        mOpenDirectly.setEnabled(enrolled);
        mOpenDirectly.setChecked(mData.isOpenDirectly());
        mRefusePhotos.setEnabled(enrolled);
        mRefusePhotos.setChecked(mData.isRefusePhotos());
        mDelete.setEnabled(enrolled);
    }

    private void addFace() {
        if (getActivity().checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            ((FaceSettingsActivity) getActivity()).startWaiting(new Intent(getActivity(), EnrollActivity.class),
                    REQUEST_ENROLL);
        } else {
            ((FaceSettingsActivity) getActivity()).setWaiting(true);
            requestPermissions(new String[] {Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        ((FaceSettingsActivity) getActivity()).setWaiting(false);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            addFace();
        } else {
            Toast.makeText(getActivity(), R.string.camera_needed, Toast.LENGTH_LONG).show();
        }
    }
}
