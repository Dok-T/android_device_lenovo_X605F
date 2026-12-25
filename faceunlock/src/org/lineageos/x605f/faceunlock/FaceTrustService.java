/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.Manifest;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.trust.TrustAgentService;
import android.util.Log;

import com.android.internal.widget.LockPatternUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * Opens the lock screen when the owner looks at the tablet. Android starts this service after the first unlock with the
 * code, and asks for the code again by its own rules (72 hours, or 4 hours after a face unlock on Android 10).
 */
public class FaceTrustService extends TrustAgentService {

    private static final String TAG = "X605FFace";
    /** Checks that saw another face or a photo before the code is needed. */
    private static final int MAX_REFUSALS = 5;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    /** Cameras in use, by this app too. */
    private final Set<String> mBusyCameras = new HashSet<>();
    private final CameraManager.AvailabilityCallback mCameraCallback = new CameraManager.AvailabilityCallback() {
        @Override
        public void onCameraAvailable(String id) {
            mBusyCameras.remove(id);
            if (mWaiting) {
                look();
            }
        }

        @Override
        public void onCameraUnavailable(String id) {
            mBusyCameras.add(id);
            if (mCheck == null) {
                // The camera app may be open over the lock screen
                mHint.hide();
            }
        }
    };
    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            switch (intent.getAction()) {
                case Intent.ACTION_SCREEN_ON:
                    look();
                    break;
                case Intent.ACTION_SCREEN_OFF:
                    stopLooking();
                    mHint.hide();
                    endTrust();
                    break;
                case Intent.ACTION_USER_PRESENT:
                    stopLooking();
                    mHint.hide();
                    mRefusals = 0;
                    // The tablet is open: the next lock needs the face or the code again. With "lock when trust is
                    // lost", the end of the trust would lock it now: wait for the screen to turn off.
                    if (Settings.Secure.getInt(getContentResolver(), "lock_screen_when_trust_lost", 0) == 0) {
                        endTrust();
                    }
                    break;
            }
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener mPreferenceListener = (preferences, key) -> {
        if (FaceData.KEY_FACE_CHANGED.equals(key)) {
            readFace();
        }
    };

    private FaceData mData;
    private HandlerThread mThread;
    private Handler mWorker;
    private FaceCheck mCheck;
    private LockHint mHint;
    private boolean mEnrolled;
    private boolean mTrusted;
    /** The last check found a camera in use. */
    private boolean mWaiting;
    private int mRefusals;

    @Override
    public void onCreate() {
        super.onCreate();
        mData = new FaceData(this);
        mHint = new LockHint(this, this::look);
        mThread = new HandlerThread("face");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        final IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(mReceiver, filter);
        getSystemService(CameraManager.class).registerAvailabilityCallback(mCameraCallback, mMain);
        mData.getPreferences().registerOnSharedPreferenceChangeListener(mPreferenceListener);
        readFace();
    }

    @Override
    public void onDestroy() {
        stopLooking();
        mHint.hide();
        mData.getPreferences().unregisterOnSharedPreferenceChangeListener(mPreferenceListener);
        getSystemService(CameraManager.class).unregisterAvailabilityCallback(mCameraCallback);
        unregisterReceiver(mReceiver);
        mThread.quitSafely();
        super.onDestroy();
    }

    private void readFace() {
        mEnrolled = mData.isEnrolled();
        if (mEnrolled) {
            Agent.allowUnlock(this);
        } else {
            stopLooking();
            mHint.hide();
            endTrust();
        }
        setManagingTrust(mEnrolled);
    }

    @Override
    public void onDeviceLocked() {
        look();
    }

    @Override
    public void onDeviceUnlocked() {
        // The hint may still say that the face is recognized
        stopLooking();
    }

    private void look() {
        mWaiting = false;
        final int user = UserHandle.myUserId();
        if (mCheck != null || mTrusted || !mEnrolled
                || !getSystemService(PowerManager.class).isInteractive()
                || !getSystemService(KeyguardManager.class).isDeviceLocked()
                || ActivityManager.getCurrentUser() != user
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (mRefusals >= MAX_REFUSALS || !new LockPatternUtils(this).isTrustAllowedForUser(user)) {
            Log.i(TAG, "the code is needed, refusals: " + mRefusals);
            mHint.show(R.string.enter_code, false);
            return;
        }
        // Never take the camera from a dashcam or a call
        if (!mBusyCameras.isEmpty()) {
            Log.i(TAG, "camera in use: the face check waits");
            mWaiting = true;
            mHint.show(R.string.camera_busy, false);
            return;
        }
        mCheck = new FaceCheck(this, mWorker, mData, (check, result) -> mMain.post(() -> onResult(check, result)));
        mCheck.start();
        mHint.showLooking();
    }

    private void stopLooking() {
        mWaiting = false;
        if (mCheck != null) {
            mCheck.stop();
            mCheck = null;
        }
    }

    private void onResult(FaceCheck check, FaceCheck.Result result) {
        if (check != mCheck) {
            return;
        }
        mCheck = null;
        Log.i(TAG, "face check: " + result);
        switch (result) {
            case OWNER:
                mHint.show(R.string.recognized, false);
                if (getSystemService(PowerManager.class).isInteractive()) {
                    mTrusted = true;
                    grantTrust(getString(R.string.app_name), 0,
                            mData.isOpenDirectly() ? FLAG_GRANT_TRUST_DISMISS_KEYGUARD : 0);
                }
                break;
            case OTHER_FACE:
            case PHOTO:
                if (++mRefusals < MAX_REFUSALS) {
                    mHint.show(R.string.not_recognized, true);
                } else {
                    mHint.show(R.string.enter_code, false);
                }
                break;
            case NOBODY:
                mHint.show(R.string.no_face, true);
                break;
        }
    }

    private void endTrust() {
        if (mTrusted) {
            mTrusted = false;
            revokeTrust();
        }
    }
}
