/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.List;

/** The controls of a profile: keys for games, a gamepad, a guitar, a piano, a mixing console... The user can move them. */
public class SurfaceActivity extends Activity
        implements UsbToolsService.Listener, Player.Output, SurfaceView.OnSelect, SensorEventListener {

    static final String KEY_MAC = "mac";

    private HandlerThread mThread;
    /** The port may wait for the PC, which must not stop the screen. */
    private Handler mHandler;
    private SharedPreferences mPreferences;
    private SensorManager mSensors;
    private Profiles mProfiles;
    private Profile mProfile;
    private LinearLayout mPage;
    private LinearLayout mBar;
    private SurfaceView mSurface;
    private Player mPlayer;
    private Daw mDaw;
    private int mMode;
    private boolean mEdit;
    /** The buttons that need a chosen control. */
    private Button mChange;
    private Button mDelete;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mThread = new HandlerThread("Surface");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        mSensors = getSystemService(SensorManager.class);
        mProfiles = new Profiles(this);
        mPage = new LinearLayout(this);
        mPage.setOrientation(LinearLayout.VERTICAL);
        mPage.setBackgroundColor(0xff000000);
        mPage.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        mBar = new LinearLayout(this);
        mSurface = new SurfaceView(this, this);
        mPage.addView(mBar, new LinearLayout.LayoutParams(-1, dp(44)));
        mPage.addView(mSurface, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(mPage);
    }

    private int dp(float size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private void open(Profile profile) {
        mProfile = profile;
        mDaw = profile.protocol.isEmpty() ? null
                : new Daw(profile.protocol.equals(Profile.HUI), this::onMidiOut, mSurface::invalidate);
        mPlayer = new Player(this, KeyboardActivity.getLayout(this), mPreferences.getBoolean(KEY_MAC, false), mDaw);
        mPlayer.setXbox(UsbToolsService.isXbox());
        mPlayer.setGuitar(mMode == UsbToolsService.MODE_GUITAR);
        mSurface.setProfile(profile, mPlayer, mDaw, KeyboardActivity.getLayout(this),
                mPreferences.getBoolean(KEY_MAC, false));
        updateSensor(true);
        updateBar();
    }

    // The bar at the top

    private void updateBar() {
        mBar.removeAllViews();
        mChange = null;
        mDelete = null;
        if (mEdit) {
            addButton(R.string.edit_add, 1, () -> add());
            mChange = addButton(R.string.edit_change, 1, () -> ControlDialog.show(this, mProfile.protocol,
                    mSurface.getSelected(), mSurface::invalidate));
            mDelete = addButton(R.string.edit_delete, 1, () -> {
                mProfile.controls.remove(mSurface.getSelected());
                mSurface.select(null);
            });
            addButton(R.string.edit_done, 1, () -> stopEdit()).setActivated(true);
            onSelect(mSurface.getSelected());
            return;
        }
        addButton(0, 3, this::chooseProfile).setText(mProfile.name + "  \u25be");
        addButton(R.string.edit, 1, () -> {
            // A copy: the original comes back with one touch
            final Profile copy = mProfile.copy(mProfile.id, mProfile.name);
            open(copy);
            mEdit = true;
            mSurface.setEdit(true);
            updateBar();
        });
        addButton(R.string.profile_new, 1, () -> {
            final Profile from = mProfile;
            askName(from.name + " 2", name -> choose(mProfiles.create(from, name)));
        });
        if (mProfiles.isChanged(mProfile)) {
            final boolean original = mProfiles.isBuiltIn(mProfile);
            final Profile profile = mProfile;
            addButton(original ? R.string.profile_restore : R.string.profile_remove, 1, () ->
                    new AlertDialog.Builder(this)
                            .setMessage(getString(original ? R.string.profile_restore_question
                                    : R.string.profile_remove_question, profile.name))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(original ? R.string.profile_restore : R.string.profile_remove, (d, w) -> {
                                mProfiles.remove(profile);
                                choose(mProfiles.getCurrent(profile.family));
                            }).show());
        }
    }

    private Button addButton(int text, float share, Runnable action) {
        final Button button = KeyboardActivity.createButton(this);
        if (text != 0) {
            button.setText(text);
        }
        button.setOnClickListener(view -> action.run());
        mBar.addView(button, new LinearLayout.LayoutParams(0, -1, share));
        return button;
    }

    private void chooseProfile() {
        final List<Profile> profiles = mProfiles.get(UsbToolsService.getFamily(mMode));
        final String[] names = new String[profiles.size()];
        int current = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = profiles.get(i).name;
            if (profiles.get(i).id.equals(mProfile.id)) {
                current = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.profile)
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    dialog.dismiss();
                    choose(profiles.get(which));
                }).show();
    }

    private void choose(Profile profile) {
        mProfiles.setCurrent(profile);
        open(profile);
    }

    private interface OnName {
        void onName(String name);
    }

    private void askName(String proposal, OnName action) {
        final EditText text = new EditText(this);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        text.setText(proposal);
        text.setHint(R.string.profile_name);
        text.selectAll();
        new AlertDialog.Builder(this)
                .setTitle(R.string.profile_name)
                .setView(text)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.profile_new, (dialog, which) -> {
                    final String name = text.getText().toString().trim();
                    action.onName(name.isEmpty() ? proposal : name);
                }).show();
    }

    // Changes of the user

    private void add() {
        final Control control = new Control();
        control.x = (Control.COLUMNS - control.width) / 2;
        control.y = (Control.ROWS - control.height) / 2;
        switch (mMode) {
            case UsbToolsService.MODE_GAMEPAD:
            case UsbToolsService.MODE_GUITAR:
                control.action = "pad:A";
                break;
            case UsbToolsService.MODE_MUSIC:
                control.action = "note:60";
                break;
            default:
                control.action = "key:Space";
                break;
        }
        ControlDialog.show(this, mProfile.protocol, control, () -> {
            mProfile.controls.add(control);
            mSurface.select(control);
        });
    }

    private void stopEdit() {
        mEdit = false;
        mSurface.setEdit(false);
        mProfiles.save(mProfile);
        updateBar();
    }

    @Override
    public void onSelect(Control control) {
        if (mChange != null) {
            for (Button button : new Button[] {mChange, mDelete}) {
                button.setEnabled(control != null);
                button.setAlpha(control != null ? 1 : 0.4f);
            }
        }
    }

    // The tilt of the tablet, for the star power of the guitar and the wheel of a car

    private void updateSensor(boolean on) {
        final boolean wanted = on && mProfile != null && mProfile.hasType(Control.TILT);
        mSensors.unregisterListener(this);
        final Sensor sensor = mSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (wanted && sensor != null) {
            mSensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        }
        updateOrientation(wanted);
    }

    /** The screen must not turn when the neck of the guitar goes up. */
    private void updateOrientation(boolean tilt) {
        final boolean controller = mMode == UsbToolsService.MODE_GAMEPAD || mMode == UsbToolsService.MODE_GUITAR;
        final boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        setRequestedOrientation(tilt && landscape ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                : tilt || controller ? ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        mSurface.release();
        updateSensor(true);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        final float side;
        // The axis of the sensor that goes to the right of the screen
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90:
                side = -event.values[1];
                break;
            case Surface.ROTATION_180:
                side = -event.values[0];
                break;
            case Surface.ROTATION_270:
                side = event.values[1];
                break;
            default:
                side = event.values[0];
                break;
        }
        mSurface.setTilt(Math.max(-1, Math.min(1, -side / SensorManager.GRAVITY_EARTH)));
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    // The PC

    @Override
    protected void onResume() {
        super.onResume();
        UsbToolsService.setListener(this);
        onUsbChanged();
        if (mProfile != null) {
            updateSensor(true);
        }
    }

    @Override
    protected void onPause() {
        // Nothing stays down when another app comes to the front
        mSurface.release();
        updateSensor(false);
        if (mEdit) {
            stopEdit();
        }
        UsbToolsService.setListener(null);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            KeyboardActivity.hideBars(this);
        }
    }

    @Override
    public void onUsbChanged() {
        final int mode = UsbToolsService.getMode();
        if (UsbToolsService.getFamily(mode) == null) {
            finish();
            return;
        }
        if (mode != mMode) {
            mMode = mode;
            open(mProfiles.getCurrent(UsbToolsService.getFamily(mode)));
        }
        mPlayer.setXbox(UsbToolsService.isXbox());
    }

    private interface Message {
        void sendTo(UsbPort port);
    }

    private void post(Message message) {
        final UsbPort port = UsbToolsService.getSurface();
        if (port != null) {
            mHandler.post(() -> message.sendTo(port));
        }
    }

    @Override
    public void onKeys(byte[] report) {
        if (hasKeys()) {
            post(port -> port.sendKeys(report));
        }
    }

    @Override
    public void onMouse(int buttons, int x, int y, int wheel) {
        if (hasKeys()) {
            post(port -> port.sendMouse(buttons, x, y, wheel, 0));
        }
    }

    @Override
    public void onPad(byte[] state) {
        if (mMode == UsbToolsService.MODE_GAMEPAD || mMode == UsbToolsService.MODE_GUITAR) {
            post(port -> port.sendPad(state));
        }
    }

    /** To the PC, from Player and Daw. The other way is below. */
    @Override
    public void onMidiOut(byte[] data) {
        if (mMode == UsbToolsService.MODE_MUSIC || mMode == UsbToolsService.MODE_EDITING) {
            post(port -> port.sendMidi(data));
        }
    }

    private boolean hasKeys() {
        return mMode == UsbToolsService.MODE_GAMES || mMode == UsbToolsService.MODE_MUSIC
                || mMode == UsbToolsService.MODE_EDITING;
    }

    /** From the music software. */
    @Override
    public void onMidi(byte[] data) {
        if (mDaw != null) {
            mDaw.receive(data);
        }
    }
}
