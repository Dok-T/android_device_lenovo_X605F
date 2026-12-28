/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.preference.SwitchPreference;
import android.provider.OpenableColumns;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class UsbToolsFragment extends PreferenceFragment implements UsbToolsService.Listener {

    private static final String TAG = "X605FUsbTools";
    private static final int REQUEST_FILE = 100;
    /** The same for the drive beside another mode. */
    private static final int REQUEST_BESIDE = 101;
    /** The programs that show the screen of the PC: Artemis, made for Apollo, then Moonlight. */
    private static final String[] VIEWERS = {"com.limelight.noir", "com.limelight"};
    /** The keys of usb_tools.xml, in the order of the modes. */
    private static final String[] KEYS = {null, "keyboard", "drive", "webcam", "tablet", "games", "gamepad", "guitar",
            "music", "editing", "sound", "screen"};

    private final CharSequence[] mSummaries = new CharSequence[KEYS.length];
    private Preference mStatus;
    private Preference mStop;
    private Preference mCamera;
    private SwitchPreference mWithDrive;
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
        findPreference("screen_help").setOnPreferenceClickListener(preference -> {
            showScreenHelp();
            return true;
        });
        findPreference("open_viewer").setOnPreferenceClickListener(preference -> {
            openViewer();
            return true;
        });
        mWithDrive = (SwitchPreference) findPreference(UsbToolsService.KEY_WITH_DRIVE);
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
                UsbToolsService.KEY_TWO_WEBCAMS, UsbToolsService.KEY_WITH_WEBCAM, UsbToolsService.KEY_WITH_SOUND,
                UsbToolsService.KEY_WITH_DRIVE, UsbToolsService.KEY_WITH_SCREEN}) {
            findPreference(key).setOnPreferenceChangeListener((preference, value) -> {
                if (preference == mWithDrive && (Boolean) value) {
                    // On once there is a file
                    chooseFile(REQUEST_BESIDE);
                    return false;
                }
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
        } else if (UsbToolsService.hasScreen()) {
            openViewer();
        }
    }

    private void openViewer() {
        for (String name : VIEWERS) {
            final Intent viewer = getActivity().getPackageManager().getLaunchIntentForPackage(name);
            if (viewer != null) {
                startActivity(viewer);
                return;
            }
        }
        showScreenHelp();
    }

    private void showScreenHelp() {
        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.screen)
                .setMessage(R.string.help_screen)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void chooseFile(int request) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), request);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(getActivity(), R.string.error_file, Toast.LENGTH_LONG).show();
        }
    }

    private void choose(int mode) {
        if (mode == UsbToolsService.MODE_DRIVE) {
            chooseFile(REQUEST_FILE);
        } else if (UsbToolsService.getMode() == mode && (hasScreen(mode) || mode == UsbToolsService.MODE_SCREEN)) {
            open();
        } else {
            start(mode);
        }
    }

    private String[] getMissing(int mode) {
        final List<String> missing = new ArrayList<>();
        if (UsbToolsService.wantsWebcams(getActivity(), mode)) {
            missing.add(Manifest.permission.CAMERA);
        }
        if (UsbToolsService.wantsSound(getActivity(), mode)) {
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
        UsbToolsService.start(getActivity(), mode,
                mode == UsbToolsService.MODE_DRIVE ? UsbToolsService.getFile() : null);
    }

    private void restart(String key) {
        final int mode = UsbToolsService.getMode();
        if (mode != UsbToolsService.MODE_OFF && (key.equals(UsbToolsService.KEY_XBOX)
                ? mode == UsbToolsService.MODE_GAMEPAD || mode == UsbToolsService.MODE_GUITAR
                : key.startsWith("with_") || UsbToolsService.wantsWebcams(getActivity(), mode))) {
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
        mStatus.setTitle(UsbToolsService.getTitle(getActivity()));
        if (mode == UsbToolsService.MODE_OFF) {
            final int error = UsbToolsService.getError();
            mStatus.setSummary(error == 0 ? R.string.off_summary : error);
        } else {
            final String state = getString(UsbToolsService.isPcConnected() ? R.string.connected : R.string.waiting);
            final String address = UsbToolsService.getPcAddress(), missing = UsbToolsService.getMissing(getActivity());
            String text = hasScreen(mode) ? getString(R.string.active_open, state) : state;
            if (address != null) {
                text += "\n" + getString(R.string.screen_address, address);
            }
            if (!missing.isEmpty()) {
                text += "\n" + getString(R.string.missing, missing);
            }
            mStatus.setSummary(text);
        }
        findPreference("open_viewer").setEnabled(UsbToolsService.hasScreen());
        mStop.setEnabled(mode != UsbToolsService.MODE_OFF);
        final int webcams = UsbToolsService.getWebcams();
        mCamera.setEnabled(webcams != 2);
        mCamera.setSummary(webcams == 2 ? R.string.camera_on_pc
                : UsbToolsService.isFrontCamera(getActivity()) ? R.string.front_camera : R.string.back_camera);
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(getActivity());
        final String info = getString(!preferences.getBoolean(UsbToolsService.KEY_TWO_WEBCAMS, true)
                ? R.string.webcam_single : webcams == 1 ? R.string.webcam_one : R.string.webcam_info);
        final boolean silent = webcams > 0 && !UsbToolsService.hasSound()
                && preferences.getBoolean(UsbToolsService.KEY_WEBCAM_SOUND, true);
        mSummaries[UsbToolsService.MODE_WEBCAM] = silent ? info + "\n" + getString(R.string.webcam_silent) : info;
        final String drive = preferences.getString(UsbToolsService.KEY_DRIVE_NAME, null);
        mWithDrive.setSummary(mWithDrive.isChecked() && drive != null ? drive : getString(R.string.with_drive_summary));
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
        } else if (request == REQUEST_BESIDE && result == Activity.RESULT_OK && data != null
                && data.getData() != null) {
            remember(data.getData());
            mWithDrive.setChecked(true);
            restart(UsbToolsService.KEY_WITH_DRIVE);
            update();
        }
    }

    /** The drive beside a mode comes back with it, also after a restart of the tablet. */
    private void remember(Uri file) {
        String name = file.getLastPathSegment();
        try (Cursor cursor = getActivity().getContentResolver().query(file,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) {
                name = cursor.getString(0);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "name of the file", e);
        }
        for (int flag : new int[] {Intent.FLAG_GRANT_READ_URI_PERMISSION, Intent.FLAG_GRANT_WRITE_URI_PERMISSION}) {
            try {
                getActivity().getContentResolver().takePersistableUriPermission(file, flag);
            } catch (SecurityException e) {
                // Until the app ends only, or read only
                Log.w(TAG, "right to the file", e);
            }
        }
        PreferenceManager.getDefaultSharedPreferences(getActivity()).edit()
                .putString(UsbToolsService.KEY_DRIVE_FILE, file.toString())
                .putString(UsbToolsService.KEY_DRIVE_NAME, name).apply();
    }

    /** The request is the mode that needs them. */
    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        final String[] missing = getMissing(request);
        if (missing.length == 0) {
            start(request);
            return;
        }
        final boolean camera = missing[0].equals(Manifest.permission.CAMERA);
        Toast.makeText(getActivity(), camera ? R.string.camera_needed : R.string.microphone_needed,
                Toast.LENGTH_LONG).show();
        // Beside another mode, what the user refuses must not keep the mode itself from starting
        if (request != UsbToolsService.MODE_WEBCAM && request != UsbToolsService.MODE_SOUND) {
            for (String key : camera ? new String[] {UsbToolsService.KEY_WITH_WEBCAM}
                    : new String[] {UsbToolsService.KEY_WITH_SOUND, UsbToolsService.KEY_WEBCAM_SOUND}) {
                ((SwitchPreference) findPreference(key)).setChecked(false);
            }
            start(request);
        }
    }
}
