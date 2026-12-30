/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.app.Service;
import android.content.Intent;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Slog;

import java.util.HashSet;
import java.util.Set;

/**
 * Looks for the owner when the lock screen or an app asks Android who is there. AppFaceHal, in the Android framework
 * (patches/frameworks/base), binds to it for one check. Its permission keeps every other app out.
 */
public class CheckService extends Service {

    private static final String TAG = "X605FFace";
    /** Time for Android to say which cameras are in use. */
    private static final long CAMERAS_KNOWN = 100;

    // Same values in AppFaceHal
    private static final int MSG_CHECK = 1;
    private static final int MSG_RESULT = 2;
    private static final int MSG_DELETE = 3;
    private static final int MSG_HINT = 4;
    private static final int RESULT_OWNER = 0;
    private static final int RESULT_OTHER_FACE = 1;
    private static final int RESULT_NOBODY = 2;
    private static final int RESULT_UNAVAILABLE = 3;
    private static final int HINT_LOOKING = 0;
    private static final int HINT_DARK = 1;
    private static final int HINT_FAR = 2;
    private static final int HINT_NO_FACE = 3;

    private final Handler mMain = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message message) {
            if (message.what == MSG_CHECK && message.replyTo != null) {
                final Messenger client = message.replyTo;
                postDelayed(() -> check(client), CAMERAS_KNOWN);
            } else if (message.what == MSG_DELETE) {
                new FaceData(CheckService.this).delete();
            }
        }
    };
    private final Set<String> mBusyCameras = new HashSet<>();
    private final CameraManager.AvailabilityCallback mCameraCallback = new CameraManager.AvailabilityCallback() {
        @Override
        public void onCameraAvailable(String id) {
            mBusyCameras.remove(id);
        }

        @Override
        public void onCameraUnavailable(String id) {
            mBusyCameras.add(id);
        }
    };

    private HandlerThread mThread;
    private Handler mWorker;
    private FaceCheck mCheck;

    @Override
    public void onCreate() {
        super.onCreate();
        mThread = new HandlerThread("face-app");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        getSystemService(CameraManager.class).registerAvailabilityCallback(mCameraCallback, mMain);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new Messenger(mMain).getBinder();
    }

    /** The answer came, or the user closed the dialog of the app. */
    @Override
    public void onDestroy() {
        mMain.removeCallbacksAndMessages(null);
        getSystemService(CameraManager.class).unregisterAvailabilityCallback(mCameraCallback);
        if (mCheck != null) {
            mCheck.stop();
        }
        mThread.quitSafely();
        super.onDestroy();
    }

    private void check(Messenger client) {
        if (mCheck != null) {
            return;
        }
        final FaceData data = new FaceData(this);
        // Never take the camera from a call
        if (!data.isEnrolled() || !mBusyCameras.isEmpty()) {
            Slog.i(TAG, "no check, cameras in use: " + mBusyCameras);
            reply(client, MSG_RESULT, RESULT_UNAVAILABLE);
            return;
        }
        mCheck = new FaceCheck(this, mWorker, data, new FaceCheck.Listener() {
            @Override
            public void onHint(FaceCheck.Hint hint) {
                switch (hint) {
                    case LOOKING:
                        reply(client, MSG_HINT, HINT_LOOKING);
                        break;
                    case DARK:
                        reply(client, MSG_HINT, HINT_DARK);
                        break;
                    case FAR:
                        reply(client, MSG_HINT, HINT_FAR);
                        break;
                    case NO_FACE:
                        reply(client, MSG_HINT, HINT_NO_FACE);
                        break;
                }
            }

            @Override
            public void onResult(FaceCheck check, FaceCheck.Result result) {
                Slog.i(TAG, "face check: " + result);
                switch (result) {
                    case OWNER:
                        reply(client, MSG_RESULT, RESULT_OWNER);
                        break;
                    case OTHER_FACE:
                    case PHOTO:
                        reply(client, MSG_RESULT, RESULT_OTHER_FACE);
                        break;
                    case NOBODY:
                        reply(client, MSG_RESULT, RESULT_NOBODY);
                        break;
                }
            }
        });
        mCheck.start();
    }

    private static void reply(Messenger client, int what, int value) {
        try {
            client.send(Message.obtain(null, what, value, 0));
        } catch (RemoteException e) {
            Slog.w(TAG, "reply", e);
        }
    }
}
