/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

/** The face in the setup assistant: first a screen lock, or its code if there is one, then the face. */
public class SetupActivity extends Activity {

    /** Answers of the biometric pages of Android, see BiometricEnrollBase of Settings. */
    private static final int RESULT_FINISHED = RESULT_FIRST_USER;
    private static final int RESULT_SKIP = RESULT_FIRST_USER + 1;

    private static final int REQUEST_LOCK = 1;
    private static final int REQUEST_CODE = 2;
    private static final int REQUEST_CAMERA = 3;
    private static final int REQUEST_ENROLL = 4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            // The answer of the screen in front comes here
            return;
        }
        if (getSetupResult(this) == RESULT_FINISHED) {
            // Nothing left to do: a setup assistant can come after the first start, for example with the Google apps
            finish();
            return;
        }
        final Intent code = getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent(
                getString(R.string.app_name), null);
        if (code != null) {
            startActivityForResult(code, REQUEST_CODE);
        } else {
            // The extras of the assistant give the same look to this screen
            final Intent lock = new Intent("com.android.settings.SETUP_LOCK_SCREEN");
            if (getIntent().getExtras() != null) {
                lock.putExtras(getIntent().getExtras());
            }
            startActivityForResult(lock, REQUEST_LOCK);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQUEST_ENROLL) {
            finish();
        } else if (request == REQUEST_LOCK ? getSystemService(KeyguardManager.class).isDeviceSecure()
                : result == RESULT_OK) {
            addFace();
        } else {
            finish();
        }
    }

    /** Without this answer, a setup assistant takes the end of the page for a step back, and asks again for ever. */
    static int getSetupResult(Context context) {
        return context.getSystemService(KeyguardManager.class).isDeviceSecure() && new FaceData(context).isEnrolled()
                ? RESULT_FINISHED : RESULT_SKIP;
    }

    @Override
    public void finish() {
        setResult(getSetupResult(this));
        super.finish();
    }

    private void addFace() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startActivityForResult(new Intent(this, EnrollActivity.class), REQUEST_ENROLL);
        } else {
            requestPermissions(new String[] {Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            addFace();
        } else {
            finish();
        }
    }
}
