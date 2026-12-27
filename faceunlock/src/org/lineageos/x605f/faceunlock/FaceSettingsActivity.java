/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

/** Settings of the face unlock, in the security page of Android. Asks for the code first, like for fingerprints. */
public class FaceSettingsActivity extends Activity {

    private static final int REQUEST_CODE = 1;
    private static final String STATE_CONFIRMED = "confirmed";
    private static final String STATE_WAITING = "waiting";

    private boolean mConfirmed;
    /** Another screen of this app, or the code, is in front. */
    private boolean mWaiting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        if (savedInstanceState != null) {
            mConfirmed = savedInstanceState.getBoolean(STATE_CONFIRMED);
            mWaiting = savedInstanceState.getBoolean(STATE_WAITING);
        }
        if (mConfirmed || mWaiting) {
            return;
        }
        final Intent code = getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent(
                getString(R.string.app_name), null);
        if (code == null) {
            // No screen lock: the page only asks to choose one
            showSettings();
        } else {
            startWaiting(code, REQUEST_CODE);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(STATE_CONFIRMED, mConfirmed);
        state.putBoolean(STATE_WAITING, mWaiting);
    }

    void startWaiting(Intent intent, int request) {
        mWaiting = true;
        startActivityForResult(intent, request);
    }

    /** The dialog of the permissions is another activity too. */
    void setWaiting(boolean waiting) {
        mWaiting = waiting;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        mWaiting = false;
        if (request != REQUEST_CODE) {
            return;
        }
        if (result == RESULT_OK) {
            mConfirmed = true;
            showSettings();
        } else {
            finish();
        }
    }

    private void showSettings() {
        getFragmentManager().beginTransaction()
                .replace(android.R.id.content, new FaceSettingsFragment())
                .commitAllowingStateLoss();
    }

    /** The app that asked to add a face waits for the answer. */
    @Override
    public void finish() {
        setResult(SetupActivity.getSetupResult(this));
        super.finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Somebody else may come back later: ask for the code again
        if (!mWaiting && !isChangingConfigurations()) {
            finish();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
