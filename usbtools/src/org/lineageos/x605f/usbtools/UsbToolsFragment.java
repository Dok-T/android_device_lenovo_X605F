/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.widget.Toast;

public class UsbToolsFragment extends PreferenceFragment implements UsbToolsService.Listener {

    private static final int REQUEST_FILE = 1;
    private static final int REQUEST_CAMERA = 2;

    private Preference mStatus;
    private Preference mStop;
    /** The screen of the keyboard opens as soon as it has started. */
    private boolean mOpen;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.usb_tools);
        mStatus = findPreference("status");
        mStop = findPreference("stop");
        mStop.setOnPreferenceClickListener(preference -> {
            UsbToolsService.stop();
            return true;
        });
        setKeyboard("keyboard", UsbToolsService.MODE_KEYBOARD);
        setKeyboard("tablet", UsbToolsService.MODE_TABLET);
        findPreference("drive").setOnPreferenceClickListener(preference -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_FILE);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(getActivity(), R.string.error_file, Toast.LENGTH_LONG).show();
            }
            return true;
        });
        findPreference("webcam").setOnPreferenceClickListener(preference -> {
            if (getActivity().checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                UsbToolsService.start(getActivity(), UsbToolsService.MODE_WEBCAM, null);
            } else {
                requestPermissions(new String[] {Manifest.permission.CAMERA}, REQUEST_CAMERA);
            }
            return true;
        });
        final ListPreference layout = (ListPreference) findPreference(KeyboardActivity.KEY_LAYOUT);
        layout.setEntries(Keys.LAYOUT_NAMES);
        layout.setEntryValues(Keys.LAYOUTS);
        layout.setValue(KeyboardActivity.getLayout(getActivity()));
    }

    @Override
    public void onResume() {
        super.onResume();
        UsbToolsService.setListener(this);
        update();
    }

    @Override
    public void onPause() {
        UsbToolsService.setListener(null);
        super.onPause();
    }

    private void setKeyboard(String key, int mode) {
        findPreference(key).setOnPreferenceClickListener(preference -> {
            if (UsbToolsService.getMode() != mode) {
                mOpen = true;
                UsbToolsService.start(getActivity(), mode, null);
            } else {
                startActivity(new Intent(getActivity(), KeyboardActivity.class));
            }
            return true;
        });
    }

    @Override
    public void onUsbChanged() {
        final boolean started = mOpen && UsbToolsService.isKeyboard(UsbToolsService.getMode());
        update();
        if (started) {
            mOpen = false;
            startActivity(new Intent(getActivity(), KeyboardActivity.class));
        }
    }

    private void update() {
        final int mode = UsbToolsService.getMode();
        final int[] titles = {R.string.off, R.string.keyboard, R.string.drive, R.string.webcam,
                R.string.tablet};
        mStatus.setTitle(titles[mode]);
        if (mode == UsbToolsService.MODE_OFF) {
            final int error = UsbToolsService.getError();
            mStatus.setSummary(error == 0 ? R.string.off_summary : error);
        } else {
            mStatus.setSummary(UsbToolsService.isPcConnected() ? R.string.connected : R.string.waiting);
        }
        mStop.setEnabled(mode != UsbToolsService.MODE_OFF);
    }

    @Override
    public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_FILE && result == Activity.RESULT_OK && data != null && data.getData() != null) {
            UsbToolsService.start(getActivity(), UsbToolsService.MODE_DRIVE, data.getData());
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request != REQUEST_CAMERA) {
            return;
        }
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            UsbToolsService.start(getActivity(), UsbToolsService.MODE_WEBCAM, null);
        } else {
            Toast.makeText(getActivity(), R.string.camera_needed, Toast.LENGTH_LONG).show();
        }
    }
}
