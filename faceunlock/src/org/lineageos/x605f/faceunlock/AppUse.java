/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.face.Face;
import android.hardware.face.FaceManager;
import android.os.Build;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

/**
 * Lets the apps that ask Android for a biometric use the face. Needs Android 10 with AppFaceDaemon. Android itself
 * keeps the answer: a face is registered with its face service, or not.
 */
final class AppUse {

    private static final String TAG = "X605FFace";

    // Hidden names of Settings.Secure in Android 10
    private static final String FACE_UNLOCK_KEYGUARD_ENABLED = "face_unlock_keyguard_enabled";
    private static final String FACE_UNLOCK_APP_ENABLED = "face_unlock_app_enabled";

    private AppUse() {}

    private static FaceManager getManager(Context context) {
        return Build.VERSION.SDK_INT == 29
                && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FACE)
                ? context.getSystemService(FaceManager.class) : null;
    }

    static boolean isAvailable(Context context) {
        final FaceManager manager = getManager(context);
        return manager != null && manager.isHardwareDetected();
    }

    static boolean isEnabled(Context context) {
        final FaceManager manager = getManager(context);
        return manager != null && manager.hasEnrolledTemplates(UserHandle.myUserId());
    }

    /** @param done runs on the main thread, also after an error */
    static void setEnabled(Context context, boolean enabled, Runnable done) {
        final FaceManager manager = getManager(context);
        if (manager == null || enabled == isEnabled(context)) {
            done.run();
            return;
        }
        if (enabled) {
            // The trust agent opens the lock screen: the lock screen must not look for the face a second time
            Settings.Secure.putInt(context.getContentResolver(), FACE_UNLOCK_KEYGUARD_ENABLED, 0);
            Settings.Secure.putInt(context.getContentResolver(), FACE_UNLOCK_APP_ENABLED, 1);
            manager.enroll(UserHandle.myUserId(), new byte[0], null, new FaceManager.EnrollmentCallback() {
                @Override
                public void onEnrollmentError(int code, CharSequence message) {
                    Log.e(TAG, "use in apps: " + code + " " + message);
                    done.run();
                }

                @Override
                public void onEnrollmentProgress(int remaining) {
                    done.run();
                }
            }, new int[0]);
            return;
        }
        final List<Face> faces = manager.getEnrolledFaces(UserHandle.myUserId());
        for (Face face : faces) {
            manager.remove(face, UserHandle.myUserId(), new FaceManager.RemovalCallback() {
                @Override
                public void onRemovalError(Face face, int code, CharSequence message) {
                    Log.e(TAG, "no use in apps: " + code + " " + message);
                    done.run();
                }

                @Override
                public void onRemovalSucceeded(Face face, int remaining) {
                    done.run();
                }
            });
        }
    }
}
