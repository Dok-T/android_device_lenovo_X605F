/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.icu.text.BreakIterator;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.preference.PreferenceManager;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The tablet as the keyboard, the touchpad, the mouse or the graphics tablet of a PC, in every orientation. */
public class KeyboardActivity extends Activity
        implements KeysView.Listener, TouchpadView.Listener, PenView.Listener, UsbToolsService.Listener {

    static final String KEY_LAYOUT = "layout";
    static final String KEY_PRESSURE = "pressure";
    static final String KEY_SCREEN = "pc_screen";
    static final String KEY_GAME = "pen_game";
    static final String KEY_MOVE = "pen_move";
    static final String KEY_SIZE = "pen_size";
    static final String KEY_INSIDE = "pen_inside";
    /** Followed by true for a game, where the newest finger always counted. */
    static final String KEY_MULTI = "pen_multi_";
    /** Followed by true for the graphics tablet, which needs more room than the touchpad. */
    static final String KEY_KEYS = "keys_";
    /** Followed by true in portrait. */
    static final String KEY_PLACE = "place_";

    private static final int ABOVE = 0;
    private static final int RIGHT = 1;
    private static final int BELOW = 2;
    private static final int LEFT = 3;
    private static final String[] ARROWS = {"\u25b2", "\u25b6", "\u25bc", "\u25c0"};

    /** What a hand on the glass can open: the notifications, the navigation, a notification that pops up. */
    private static final int BARS = StatusBarManager.DISABLE_EXPAND | StatusBarManager.DISABLE_NOTIFICATION_ALERTS
            | StatusBarManager.DISABLE_HOME | StatusBarManager.DISABLE_RECENT | StatusBarManager.DISABLE_BACK
            | StatusBarManager.DISABLE_SEARCH;

    private static final int MIN_TEXT = 10;
    private static final int MAX_TEXT = 15;
    /** The buttons of one row in portrait. */
    private static final int MAX_NARROW = 6;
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
    private int mPlaceX;
    private int mPlaceY;
    private boolean mRubber;
    /** For the graphics tablet. Not kept when this screen closes, so that nobody finds it locked. */
    private boolean mAndroidLocked;
    private boolean mButtonsLocked;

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
        setEnabled(move, keys);
        add(bar, move, 1);
        if (tablet) {
            add(bar, createChoice(R.string.lock_android, mAndroidLocked, () -> lockAndroid(!mAndroidLocked)), 1);
        }

        final LinearLayout pad = createRow(true);
        add(pad, tablet ? mPen : mTouchpad, 1);
        final LinearLayout buttons = tablet ? createPenButtons() : createMouseButtons();
        if (tablet && mButtonsLocked) {
            disableAll(bar);
            disableAll(buttons);
        }
        if (isPortrait() && buttons.getChildCount() > MAX_NARROW) {
            pad.addView(splitRow(buttons), new LinearLayout.LayoutParams(-1, dp(56)));
        }
        pad.addView(buttons, new LinearLayout.LayoutParams(-1, dp(56)));
        if (tablet) {
            add(bar, createButtonsLock(), 1);
        }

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

    /** Takes the first half of the buttons to another row. */
    private LinearLayout splitRow(LinearLayout row) {
        final LinearLayout first = createRow(false);
        for (int left = (row.getChildCount() + 1) / 2; left > 0; left--) {
            add(first, row.getChildAt(0), 1);
        }
        return first;
    }

    private static void setEnabled(View view, boolean on) {
        view.setEnabled(on);
        view.setAlpha(on ? 1 : 0.4f);
    }

    private static void disableAll(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            setEnabled(row.getChildAt(i), false);
        }
    }

    /** One touch locks. A hand that rests must not unlock: this takes a long one. */
    private Button createButtonsLock() {
        final Button view = createChoice(mButtonsLocked ? R.string.unlock : R.string.lock_buttons, mButtonsLocked,
                () -> mButtonsLocked = true);
        if (mButtonsLocked) {
            view.setOnClickListener(null);
            view.setOnLongClickListener(v -> {
                releaseAll();
                mButtonsLocked = false;
                arrange();
                return true;
            });
        }
        return view;
    }

    /** Android forgets this by itself if the app stops. */
    private void disableBars(boolean on) {
        final StatusBarManager bars = getSystemService(StatusBarManager.class);
        bars.disable(on ? BARS : StatusBarManager.DISABLE_NONE);
        bars.disable2(on ? StatusBarManager.DISABLE2_ROTATE_SUGGESTIONS : StatusBarManager.DISABLE2_NONE);
    }

    private void lockAndroid(boolean on) {
        mAndroidLocked = on;
        disableBars(on);
    }

    @Override
    public void onBackPressed() {
        if (!mAndroidLocked) {
            super.onBackPressed();
        }
    }

    private void start(int mode) {
        if (mMode != mode) {
            mMode = mode;
            lockAndroid(false);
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
        final boolean multi = mPreferences.getBoolean(KEY_MULTI + game, game);
        final boolean inside = mPreferences.getBoolean(KEY_INSIDE, true);
        mPen.setGame(game);
        mPen.setMulti(multi);
        mPen.setInsideOnly(inside);
        mPen.setPressure(pressure);
        mPen.setShape(screen, size);
        mPen.setRubber(mRubber);
        mPen.setHover(move);
        mPen.setButton(false);
        add(row, createChoice(R.string.pen_game, game, () -> set(KEY_GAME, !game)), 1);
        // One hand on these, the other one draws
        add(row, game ? createChoice(R.string.pen_move, move, () -> set(KEY_MOVE, !move))
                : createHold(R.string.pen_move, mPen::setHover), 1);
        add(row, createHold(R.string.right_click, mPen::setButton), 1);
        if (!game) {
            add(row, createChoice(R.string.rubber, mRubber, () -> mRubber = !mRubber), 1);
            final Button undo = createButton(R.string.undo);
            undo.setOnClickListener(view -> onShortcut(Keys.CTRL_BIT, Keys.find(getLayout(this), 'Z')));
            add(row, undo, 1);
            add(row, createChoice(R.string.pressure, pressure, () -> set(KEY_PRESSURE, !pressure)), 1);
        }
        add(row, createChoice(R.string.pen_multi, multi, () -> set(KEY_MULTI + game, !multi)), 1);
        add(row, createChoice(R.string.pen_inside, inside, () -> set(KEY_INSIDE, !inside)), 1);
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
        final Button view = new Button(activity, null, android.R.attr.borderlessButtonStyle) {
            @Override
            protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                super.onSizeChanged(width, height, oldWidth, oldHeight);
                fitWords(this);
            }
        };
        view.setAllCaps(false);
        view.setMaxLines(2);
        view.setPadding(side, 0, side, 0);
        view.setTextColor(0xffffffff);
        view.setBackground(createBackground(density));
        return view;
    }

    /** Android makes a text smaller to fit on its lines, but only after it cut the long words. */
    private static void fitWords(TextView view) {
        final String text = view.getText().toString();
        final TextPaint paint = new TextPaint(view.getPaint());
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, MAX_TEXT,
                view.getResources().getDisplayMetrics()));
        final int room = view.getWidth() - view.getTotalPaddingLeft() - view.getTotalPaddingRight();
        final BreakIterator words = BreakIterator.getLineInstance();
        words.setText(text);
        int size = MAX_TEXT;
        for (int start = words.first(), end = words.next(); end != BreakIterator.DONE; start = end, end = words.next()) {
            final float width = paint.measureText(text.substring(start, end).trim());
            size = Math.min(size, (int) (MAX_TEXT * room / Math.max(width, 1)));
        }
        view.setAutoSizeTextTypeUniformWithConfiguration(MIN_TEXT, Math.max(size, MIN_TEXT + 1), 1,
                TypedValue.COMPLEX_UNIT_SP);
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
        disableBars(mAndroidLocked);
        onUsbChanged();
    }

    @Override
    protected void onPause() {
        // No key stays down when another app comes to the front
        releaseAll();
        disableBars(false);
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
            lockAndroid(false);
            mButtonsLocked = false;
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
        turnWheel(limit(y), limit(x));
    }

    private void turnWheel(int wheel, int sideways) {
        if (isTablet()) {
            final int x = mPlaceX;
            final int y = mPlaceY;
            post(port -> port.sendPlace(0, x, y, wheel, sideways));
        } else {
            send(0, 0, wheel, sideways);
        }
    }

    @Override
    public void onZoom(int steps) {
        onKeys(new byte[] {Keys.CTRL_BIT, 0, 0, 0, 0, 0, 0, 0});
        turnWheel(limit(steps), 0);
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
        mPlaceX = x;
        mPlaceY = y;
        post(port -> port.sendPlace(buttons, x, y, 0, 0));
    }
}
