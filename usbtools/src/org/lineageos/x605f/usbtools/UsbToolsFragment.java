/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class UsbToolsFragment extends PreferenceFragment implements UsbToolsService.Listener {

    private static final int REQUEST_FILE = 100;
    /** The keys of usb_tools.xml, in the order of the modes. */
    private static final String[] KEYS = {null, "keyboard", "drive", "webcam", "tablet", "games", "gamepad", "guitar",
            "music", "editing", "sound"};

    private final CharSequence[] mSummaries = new CharSequence[KEYS.length];
    private Preference mStatus;
    private Preference mStop;
    private Preference mCamera;
    /** The screen of this mode opens as soon as it has started. */
    private int mOpen;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.usb_tools);
        mStatus = findPreference("status");
        mStatus.setOnPreferenceClickListener(preference -> {
            open();
            return true;
        });
        mStop = findPreference("stop");
        mStop.setOnPreferenceClickListener(preference -> {
            UsbToolsService.stop();
            return true;
        });
        mCamera = findPreference("switch_camera");
        mCamera.setOnPreferenceClickListener(preference -> {
            UsbToolsService.switchCamera(getActivity());
            update();
            return true;
        });
        for (int i = 1; i < KEYS.length; i++) {
            final int mode = i;
            final Preference preference = findPreference(KEYS[i]);
            mSummaries[i] = preference.getSummary();
            preference.setOnPreferenceClickListener(p -> {
                choose(mode);
                return true;
            });
        }
        final ListPreference layout = (ListPreference) findPreference(KeyboardActivity.KEY_LAYOUT);
        layout.setEntries(Keys.LAYOUT_NAMES);
        layout.setEntryValues(Keys.LAYOUTS);
        layout.setValue(KeyboardActivity.getLayout(getActivity()));
        // What the PC sees changes: it must see the tablet again
        for (String key : new String[] {UsbToolsService.KEY_XBOX, UsbToolsService.KEY_WEBCAM_SOUND,
                UsbToolsService.KEY_TWO_WEBCAMS}) {
            findPreference(key).setOnPreferenceChangeListener((preference, value) -> {
                getView().post(() -> {
                    restart(key);
                    update();
                });
                return true;
            });
        }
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

    private static boolean hasScreen(int mode) {
        return UsbToolsService.isKeyboard(mode) || UsbToolsService.getFamily(mode) != null;
    }

    private void open() {
        final int mode = UsbToolsService.getMode();
        if (hasScreen(mode)) {
            startActivity(new Intent(getActivity(),
                    UsbToolsService.isKeyboard(mode) ? KeyboardActivity.class : SurfaceActivity.class));
        }
    }

    private void choose(int mode) {
        if (mode == UsbToolsService.MODE_DRIVE) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_FILE);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(getActivity(), R.string.error_file, Toast.LENGTH_LONG).show();
            }
        } else if (UsbToolsService.getMode() == mode && hasScreen(mode)) {
            open();
        } else {
            start(mode);
        }
    }

    private String[] getMissing(int mode) {
        final List<String> missing = new ArrayList<>();
        if (mode == UsbToolsService.MODE_WEBCAM) {
            missing.add(Manifest.permission.CAMERA);
        }
        if (mode == UsbToolsService.MODE_SOUND || (mode == UsbToolsService.MODE_WEBCAM && PreferenceManager
                .getDefaultSharedPreferences(getActivity()).getBoolean(UsbToolsService.KEY_WEBCAM_SOUND, true))) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }
        missing.removeIf(name -> getActivity().checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED);
        return missing.toArray(new String[0]);
    }

    private void start(int mode) {
        final String[] missing = getMissing(mode);
        if (missing.length > 0) {
            // The answer comes with the mode
            requestPermissions(missing, mode);
            return;
        }
        mOpen = hasScreen(mode) ? mode : UsbToolsService.MODE_OFF;
        UsbToolsService.start(getActivity(), mode, null);
    }

    private void restart(String key) {
        final int mode = UsbToolsService.getMode();
        if (key.equals(UsbToolsService.KEY_XBOX)
                ? mode == UsbToolsService.MODE_GAMEPAD || mode == UsbToolsService.MODE_GUITAR
                : mode == UsbToolsService.MODE_WEBCAM) {
            start(mode);
            mOpen = UsbToolsService.MODE_OFF;
        }
    }

    @Override
    public void onUsbChanged() {
        final boolean started = mOpen != UsbToolsService.MODE_OFF && mOpen == UsbToolsService.getMode();
        update();
        if (started) {
            mOpen = UsbToolsService.MODE_OFF;
            open();
        }
    }

    private void update() {
        final int mode = UsbToolsService.getMode();
        mStatus.setTitle(UsbToolsService.TITLES[mode]);
        if (mode == UsbToolsService.MODE_OFF) {
            final int error = UsbToolsService.getError();
            mStatus.setSummary(error == 0 ? R.string.off_summary : error);
        } else {
            final String state = getString(UsbToolsService.isPcConnected() ? R.string.connected : R.string.waiting);
            mStatus.setSummary(hasScreen(mode) ? getString(R.string.active_open, state) : state);
        }
        mStop.setEnabled(mode != UsbToolsService.MODE_OFF);
        final int webcams = mode == UsbToolsService.MODE_WEBCAM ? UsbToolsService.getWebcams() : 0;
        mCamera.setEnabled(webcams != 2);
        mCamera.setSummary(webcams == 2 ? R.string.camera_on_pc
                : UsbToolsService.isFrontCamera(getActivity()) ? R.string.front_camera : R.string.back_camera);
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(getActivity());
        final String info = getString(!preferences.getBoolean(UsbToolsService.KEY_TWO_WEBCAMS, true)
                ? R.string.webcam_single : webcams == 1 ? R.string.webcam_one : R.string.webcam_info);
        final boolean silent = webcams > 0 && !UsbToolsService.hasSound()
                && preferences.getBoolean(UsbToolsService.KEY_WEBCAM_SOUND, true);
        mSummaries[UsbToolsService.MODE_WEBCAM] = silent ? info + "\n" + getString(R.string.webcam_silent) : info;
        for (int i = 1; i < KEYS.length; i++) {
            final CharSequence summary = mSummaries[i];
            findPreference(KEYS[i]).setSummary(i == mode ? getString(R.string.active, summary) : summary);
        }
    }

    @Override
    public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_FILE && result == Activity.RESULT_OK && data != null && data.getData() != null) {
            UsbToolsService.start(getActivity(), UsbToolsService.MODE_DRIVE, data.getData());
        }
    }

    /** The request is the mode that needs them. */
    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        final String[] missing = getMissing(request);
        if (missing.length == 0) {
            start(request);
        } else {
            Toast.makeText(getActivity(), missing[0].equals(Manifest.permission.CAMERA) ? R.string.camera_needed
                    : R.string.microphone_needed, Toast.LENGTH_LONG).show();
        }
    }
}
