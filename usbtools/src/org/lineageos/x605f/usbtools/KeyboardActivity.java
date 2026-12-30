/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.preference.PreferenceManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

/** The tablet as the keyboard, the touchpad, the mouse or the graphics tablet of a PC, in every orientation. */
public class KeyboardActivity extends Activity
        implements KeysView.Listener, TouchpadView.Listener, PenView.Listener, UsbToolsService.Listener {

    static final String KEY_LAYOUT = "layout";
    static final String KEY_PRESSURE = "pressure";
    static final String KEY_SCREEN = "pc_screen";
    static final String KEY_GAME = "pen_game";
    static final String KEY_MOVE = "pen_move";
    static final String KEY_SIZE = "pen_size";
    /** Followed by true for the graphics tablet, which needs more room than the touchpad. */
    static final String KEY_KEYS = "keys_";
    /** Followed by true in portrait. */
    static final String KEY_PLACE = "place_";

    private static final int ABOVE = 0;
    private static final int RIGHT = 1;
    private static final int BELOW = 2;
    private static final int LEFT = 3;
    private static final String[] ARROWS = {"\u25b2", "\u25b6", "\u25bc", "\u25c0"};

    private static final int BLUE = 0xff1a73e8;
    private static final int GRAY = 0xff2a2d30;

    private HandlerThread mThread;
    /** The port may wait for the PC, which must not stop the screen. */
    private Handler mHandler;
    private SharedPreferences mPreferences;
    private LinearLayout mPage;
    private KeysView mKeys;
    private TouchpadView mTouchpad;
    private PenView mPen;
    private int mButtons;
    private int mMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mThread = new HandlerThread("Keyboard");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        mKeys = new KeysView(this, getLayout(this), this);
        mTouchpad = new TouchpadView(this, this);
        mPen = new PenView(this, this);
        mMode = UsbToolsService.getMode();
        mPage = createRow(true);
        mPage.setBackgroundColor(0xff000000);
        // Left is left in every language
        mPage.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setContentView(mPage);
        arrange();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        releaseAll();
        arrange();
    }

    static String getLayout(Activity activity) {
        return PreferenceManager.getDefaultSharedPreferences(activity).getString(KEY_LAYOUT,
                Keys.getDefaultLayout(activity.getResources().getConfiguration().getLocales().get(0)));
    }

    private boolean isPortrait() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    private boolean isTablet() {
        return mMode == UsbToolsService.MODE_TABLET;
    }

    private boolean hasKeys() {
        return mPreferences.getBoolean(KEY_KEYS + isTablet(), !isTablet());
    }

    private int getPlace() {
        return mPreferences.getInt(KEY_PLACE + isPortrait(), isPortrait() ? BELOW : ABOVE);
    }

    private int dp(float size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private LinearLayout createRow(boolean vertical) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        // The fingers of both hands: one on the touchpad, one on a button
        row.setMotionEventSplittingEnabled(true);
        return row;
    }

    private static void add(LinearLayout row, View view, float share) {
        if (view.getParent() != null) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        row.addView(view, row.getOrientation() == LinearLayout.VERTICAL
                ? new LinearLayout.LayoutParams(-1, 0, share) : new LinearLayout.LayoutParams(0, -1, share));
    }

    /** Puts everything on the screen again, after a choice or a turn of the tablet. */
    private void arrange() {
        final Configuration configuration = getResources().getConfiguration();
        final boolean tablet = isTablet();
        final boolean keys = hasKeys();
        final int place = getPlace();

        final LinearLayout bar = createRow(false);
        // The PC sees another device then: this takes a second
        add(bar, createChoice(R.string.trackpad, !tablet, () -> start(UsbToolsService.MODE_KEYBOARD)), 1);
        add(bar, createChoice(R.string.tablet, tablet, () -> start(UsbToolsService.MODE_TABLET)), 1);
        add(bar, createChoice(R.string.keys, keys, () -> set(KEY_KEYS + tablet, !keys)), 1);
        final Button move = createChoice(R.string.place, false, () ->
                mPreferences.edit().putInt(KEY_PLACE + isPortrait(), (place + (isPortrait() ? 2 : 1)) % 4).apply());
        move.setText(getString(R.string.place) + " " + ARROWS[place]);
        move.setEnabled(keys);
        move.setAlpha(keys ? 1 : 0.4f);
        add(bar, move, 1);

        final LinearLayout pad = createRow(true);
        add(pad, tablet ? mPen : mTouchpad, 1);
        pad.addView(tablet ? createPenButtons() : createMouseButtons(), new LinearLayout.LayoutParams(-1, dp(56)));

        final boolean sides = place == LEFT || place == RIGHT;
        final LinearLayout body = createRow(!sides);
        add(body, pad, 1);
        if (mKeys.getParent() != null) {
            ((ViewGroup) mKeys.getParent()).removeView(mKeys);
        }
        if (keys) {
            // Keys a little higher than wide, and room for the touchpad
            final float width = configuration.screenWidthDp * (sides ? 0.62f : 1);
            final float room = (configuration.screenHeightDp - 48) * (sides ? 1 : 0.55f);
            final LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(sides ? dp(width) : -1,
                    dp(Math.min(room, width / KeysView.COLUMNS * (sides ? 1.6f : 1.25f) * KeysView.ROWS)));
            size.gravity = Gravity.BOTTOM;
            body.addView(mKeys, place == ABOVE || place == LEFT ? 1 : 0, size);
        }

        mPage.removeAllViews();
        mPage.addView(bar, new LinearLayout.LayoutParams(-1, dp(48)));
        add(mPage, body, 1);
    }

    private void start(int mode) {
        if (mMode != mode) {
            mMode = mode;
            UsbToolsService.start(this, mode, null);
        }
    }

    private void set(String key, boolean value) {
        mPreferences.edit().putBoolean(key, value).apply();
    }

    private LinearLayout createMouseButtons() {
        final LinearLayout row = createRow(false);
        add(row, createHold(R.string.left_click, down -> onButton(TouchpadView.LEFT, down)), 3);
        final WheelView wheel = new WheelView(this, this);
        add(row, wheel, 2);
        ((LinearLayout.LayoutParams) wheel.getLayoutParams()).setMargins(dp(2), dp(2), dp(2), dp(2));
        add(row, createHold(R.string.right_click, down -> onButton(TouchpadView.RIGHT, down)), 3);
        return row;
    }

    private LinearLayout createPenButtons() {
        final LinearLayout row = createRow(false);
        final boolean pressure = mPreferences.getBoolean(KEY_PRESSURE, true);
        final int screen = mPreferences.getInt(KEY_SCREEN, 0);
        final int size = mPreferences.getInt(KEY_SIZE, 0);
        final boolean game = mPreferences.getBoolean(KEY_GAME, false);
        // In a game, the keyboard of the PC often clicks: this one stays on then
        final boolean move = game && mPreferences.getBoolean(KEY_MOVE, false);
        mPen.setGame(game);
        mPen.setPressure(pressure);
        mPen.setShape(screen, size);
        mPen.setRubber(false);
        mPen.setHover(move);
        mPen.setButton(false);
        add(row, createChoice(R.string.pen_game, game, () -> set(KEY_GAME, !game)), 1);
        // One hand on these, the other one draws
        add(row, game ? createChoice(R.string.pen_move, move, () -> set(KEY_MOVE, !move))
                : createHold(R.string.pen_move, mPen::setHover), 1);
        add(row, createHold(R.string.right_click, mPen::setButton), 1);
        if (!game) {
            final Button rubber = createButton(R.string.rubber);
            rubber.setOnClickListener(view -> {
                view.setActivated(!view.isActivated());
                mPen.setRubber(view.isActivated());
            });
            add(row, rubber, 1);
            final Button undo = createButton(R.string.undo);
            undo.setOnClickListener(view -> onShortcut(Keys.CTRL_BIT, Keys.find(getLayout(this), 'Z')));
            add(row, undo, 1);
            add(row, createChoice(R.string.pressure, pressure, () -> set(KEY_PRESSURE, !pressure)), 1);
        }
        final Button area = createChoice(R.string.pen_size, false, () ->
                mPreferences.edit().putInt(KEY_SIZE, (size + 1) % PenView.SIZES.length).apply());
        area.setText(getString(R.string.pen_size) + " " + PenView.SIZES[size] + " %");
        add(row, area, 1);
        final Button shape = createChoice(R.string.tablet, false, () ->
                mPreferences.edit().putInt(KEY_SCREEN, (screen + 1) % PenView.SCREENS.length).apply());
        shape.setText("PC " + PenView.SCREENS[screen]);
        add(row, shape, 1);
        return row;
    }

    private static GradientDrawable createBackground(float density) {
        final GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(6 * density);
        shape.setStroke(Math.round(2 * density), 0xff000000);
        shape.setColor(new ColorStateList(new int[][] {{android.R.attr.state_pressed},
                {android.R.attr.state_activated}, {}}, new int[] {BLUE, BLUE, GRAY}));
        return shape;
    }

    private Button createButton(int text) {
        final Button view = createButton(this);
        view.setText(text);
        return view;
    }

    static Button createButton(Activity activity) {
        final float density = activity.getResources().getDisplayMetrics().density;
        final int side = Math.round(6 * density);
        final Button view = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        view.setAllCaps(false);
        view.setMaxLines(2);
        view.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP);
        view.setPadding(side, 0, side, 0);
        view.setTextColor(0xffffffff);
        view.setBackground(createBackground(density));
        return view;
    }

    /** A button that changes the screen. */
    private Button createChoice(int text, boolean on, Runnable action) {
        final Button view = createButton(text);
        view.setActivated(on);
        view.setSelected(on);
        view.setOnClickListener(v -> {
            releaseAll();
            action.run();
            arrange();
        });
        return view;
    }

    private interface Hold {
        void onHold(boolean down);
    }

    /** A button that counts as long as a finger is on it. */
    private Button createHold(int text, Hold hold) {
        final Button view = createButton(text);
        view.setOnTouchListener((v, event) -> {
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                hold.onHold(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                hold.onHold(false);
            }
            return true;
        });
        return view;
    }

    private void releaseAll() {
        mKeys.releaseAll();
        mPen.release();
        mTouchpad.release();
        mButtons = 0;
        send(0, 0, 0, 0);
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
        releaseAll();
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
            hideBars(this);
        }
    }

    static void hideBars(Activity activity) {
        activity.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onUsbChanged() {
        final int mode = UsbToolsService.getMode();
        if (!UsbToolsService.isKeyboard(mode)) {
            finish();
            return;
        }
        if (mode != mMode) {
            mMode = mode;
            arrange();
        }
        mKeys.setLights(UsbToolsService.getLights());
        mTouchpad.setPrecise(UsbToolsService.isTouchpadPrecise());
    }

    private interface Message {
        void sendTo(UsbPort port);
    }

    private void post(Message message) {
        final UsbPort port = UsbToolsService.getKeyboard();
        if (port != null) {
            mHandler.post(() -> message.sendTo(port));
        }
    }

    @Override
    public void onKeys(byte[] report) {
        post(port -> port.sendKeys(report));
    }

    @Override
    public void onShortcut(int modifiers, int key) {
        final byte[] report = {(byte) modifiers, 0, (byte) key, 0, 0, 0, 0, 0};
        onKeys(report);
        // The keys that a finger holds on the screen, or none
        onKeys(mKeys.getReport());
    }

    private void send(int x, int y, int wheel, int sideways) {
        final int buttons = mButtons;
        post(port -> port.sendMouse(buttons, x, y, wheel, sideways));
    }

    private static int limit(int value) {
        return Math.max(-127, Math.min(127, value));
    }

    @Override
    public void onMove(int x, int y) {
        send(limit(x), limit(y), 0, 0);
    }

    @Override
    public void onScroll(int x, int y) {
        send(0, 0, limit(y), limit(x));
    }

    @Override
    public void onZoom(int steps) {
        onKeys(new byte[] {Keys.CTRL_BIT, 0, 0, 0, 0, 0, 0, 0});
        send(0, 0, limit(steps), 0);
        onKeys(mKeys.getReport());
    }

    @Override
    public void onButton(int button, boolean down) {
        mButtons = down ? mButtons | button : mButtons & ~button;
        send(0, 0, 0, 0);
    }

    @Override
    public void onFingers(byte[] fingers) {
        post(port -> port.sendFingers(fingers));
    }

    @Override
    public void onPen(int state, int x, int y, int pressure) {
        post(port -> port.sendPen(state, x, y, pressure));
    }

    @Override
    public void onPlace(int buttons, int x, int y) {
        post(port -> port.sendPlace(buttons, x, y));
    }
}
