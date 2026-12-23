/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Opens the app of an entry of the Android settings. */
public class LaunchActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final ExternalApp app = ExternalApp.fromTile(this, getIntent().getComponent());
        final Intent intent = app == null ? null : app.getIntent(this);
        if (intent != null) {
            startActivity(intent);
        }
        finish();
    }
}
