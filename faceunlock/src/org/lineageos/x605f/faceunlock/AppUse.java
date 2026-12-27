/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.fingerprint.Fingerprint;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.UserHandle;
import android.util.Log;

import java.util.List;

/**
 * Lets the apps that ask Android for a biometric use the face. Needs Android 9 with AppFingerprintDaemon.
 * Android 9 only knows fingerprints, so the face takes the place of one. Android itself keeps the answer: a
 * fingerprint is registered with its service, or not.
 */
final class AppUse {

    private static final String TAG = "X605FFace";

    private AppUse() {}

    private static FingerprintManager getManager(Context context) {
        return Build.VERSION.SDK_INT == 28
                && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
                ? context.getSystemService(FingerprintManager.class) : null;
    }

    static boolean isAvailable(Context context) {
        final FingerprintManager manager = getManager(context);
        return manager != null && manager.isHardwareDetected();
    }

    static boolean isEnabled(Context context) {
        final FingerprintManager manager = getManager(context);
        return manager != null && manager.hasEnrolledFingerprints(UserHandle.myUserId());
    }

    /** @param done runs on the main thread, also after an error */
    static void setEnabled(Context context, boolean enabled, Runnable done) {
        final FingerprintManager manager = getManager(context);
        if (manager == null || enabled == isEnabled(context)) {
            done.run();
            return;
        }
        if (enabled) {
            manager.enroll(new byte[69], null, 0, UserHandle.myUserId(), new FingerprintManager.EnrollmentCallback() {
                @Override
                public void onEnrollmentError(int code, CharSequence message) {
                    Log.e(TAG, "use in apps: " + code + " " + message);
                    done.run();
                }

                @Override
                public void onEnrollmentProgress(int remaining) {
                    done.run();
                }
            });
            return;
        }
        final List<Fingerprint> faces = manager.getEnrolledFingerprints(UserHandle.myUserId());
        for (Fingerprint face : faces) {
            manager.remove(face, UserHandle.myUserId(), new FingerprintManager.RemovalCallback() {
                @Override
                public void onRemovalError(Fingerprint face, int code, CharSequence message) {
                    Log.e(TAG, "no use in apps: " + code + " " + message);
                    done.run();
                }

                @Override
                public void onRemovalSucceeded(Fingerprint face, int remaining) {
                    done.run();
                }
            });
        }
    }
}
