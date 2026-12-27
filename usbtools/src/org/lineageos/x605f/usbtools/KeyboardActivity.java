/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.preference.PreferenceManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

/** The keyboard and the touchpad, on the whole screen. */
public class KeyboardActivity extends Activity
        implements KeysView.Listener, TouchpadView.Listener, UsbToolsService.Listener {

    static final String KEY_LAYOUT = "layout";

    private HandlerThread mThread;
    /** The port may wait for the PC, which must not stop the screen. */
    private Handler mHandler;
    private KeysView mKeys;
    private int mButtons;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mThread = new HandlerThread("Keyboard");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mKeys = new KeysView(this, getLayout(this), this);

        final LinearLayout buttons = new LinearLayout(this);
        buttons.addView(createButton(R.string.left_click, 1), new LinearLayout.LayoutParams(0, -1, 1));
        buttons.addView(createButton(R.string.right_click, 2), new LinearLayout.LayoutParams(0, -1, 1));
        final LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff000000);
        // The fingers of both hands: one on the touchpad, one on a button
        page.setMotionEventSplittingEnabled(true);
        page.addView(new TouchpadView(this, this), new LinearLayout.LayoutParams(-1, 0, 38));
        page.addView(buttons, new LinearLayout.LayoutParams(-1, 0, 10));
        page.addView(mKeys, new LinearLayout.LayoutParams(-1, 0, 52));
        setContentView(page);
    }

    static String getLayout(Activity activity) {
        return PreferenceManager.getDefaultSharedPreferences(activity).getString(KEY_LAYOUT,
                Keys.getDefaultLayout(activity.getResources().getConfiguration().getLocales().get(0)));
    }

    private Button createButton(int text, int button) {
        final Button view = new Button(this, null, android.R.attr.borderlessButtonStyle);
        view.setText(text);
        view.setTextColor(0xffffffff);
        view.setBackgroundColor(0xff2a2d30);
        view.setOnTouchListener((v, event) -> {
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                onButton(button, true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                onButton(button, false);
            }
            return true;
        });
        return view;
    }

    @Override
    protected void onResume() {
        super.onResume();
        UsbToolsService.setListener(this);
        onUsbChanged();
    }

    @Override
    protected void onPause() {
        // No key stays down when another app comes to the front
        mKeys.releaseAll();
        mButtons = 0;
        send(0, 0, 0);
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
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    public void onUsbChanged() {
        if (UsbToolsService.getMode() != UsbToolsService.MODE_KEYBOARD && !isFinishing()) {
            finish();
            return;
        }
        mKeys.setLights(UsbToolsService.getLights());
    }

    @Override
    public void onKeys(byte[] report) {
        final UsbPort port = UsbToolsService.getKeyboard();
        if (port != null) {
            mHandler.post(() -> port.sendKeys(report));
        }
    }

    private void send(int x, int y, int wheel) {
        final UsbPort port = UsbToolsService.getKeyboard();
        final int buttons = mButtons;
        if (port != null) {
            mHandler.post(() -> port.sendMouse(buttons, x, y, wheel));
        }
    }

    private static int limit(int value) {
        return Math.max(-127, Math.min(127, value));
    }

    @Override
    public void onMove(int x, int y) {
        send(limit(x), limit(y), 0);
    }

    @Override
    public void onScroll(int lines) {
        // The page follows the fingers, like on the tablet
        send(0, 0, limit(lines));
    }

    @Override
    public void onButton(int button, boolean down) {
        mButtons = down ? mButtons | button : mButtons & ~button;
        send(0, 0, 0);
    }
}
