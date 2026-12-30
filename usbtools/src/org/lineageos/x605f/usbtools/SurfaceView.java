/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.List;

/** Draws the controls of a profile and gives each finger to one of them, or lets the user move them. */
@SuppressLint("ViewConstructor")
final class SurfaceView extends View {

    /** Another control was chosen while they are moved, or null. */
    interface OnSelect {
        void onSelect(Control control);
    }

    static final int[] COLORS = {0xff2a2d30, 0xff1a73e8, 0xff188038, 0xffd93025, 0xfff9ab00, 0xffe8710a, 0xff9334e6,
            0xff12899c};
    private static final int LIGHT = 0xffffffff;
    private static final int DIM = 0xff9aa0a6;
    private static final int FINGERS = Player.VOICES;
    private static final int BLINK_MS = 300;
    /** A key of a piano is black after these white keys. */
    private static final int[] WHITE = {0, 2, 4, 5, 7, 9, 11};

    private static final class Finger {
        int index;
        Control control;
        float startX;
        float startY;
        float lastX;
        float lastY;
        float start;
        long time;
        boolean moved;
        /** The note of a piano or of a pad, or -1. */
        int note = -1;
        int velocity;
        String action;
    }

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private final Finger[] mFingers = new Finger[FINGERS];
    private final float mDensity;
    private final int mSlop;
    private final OnSelect mOnSelect;
    private Profile mProfile;
    private Player mPlayer;
    private Remote mRemote;
    private String mLayout = "us";
    private boolean mMac;
    private boolean mEdit;
    private Control mSelected;
    private boolean mResize;
    /** Two taps on a knob put it back to the middle. */
    private Control mTapped;
    private long mTapTime;

    SurfaceView(Context context, OnSelect onSelect) {
        super(context);
        mOnSelect = onSelect;
        mDensity = context.getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        mPaint.setTextAlign(Paint.Align.CENTER);
        setBackgroundColor(0xff000000);
        for (int i = 0; i < FINGERS; i++) {
            mFingers[i] = new Finger();
            mFingers[i].index = i;
        }
    }

    void setProfile(Profile profile, Player player, Remote remote, String layout, boolean mac) {
        release();
        mProfile = profile;
        mPlayer = player;
        mRemote = remote;
        mLayout = layout;
        mMac = mac;
        mSelected = null;
        for (Control control : profile.controls) {
            control.value = getRest(control);
        }
        invalidate();
    }

    /** Where a control is when nobody touches it. */
    private static float getRest(Control control) {
        switch (control.type) {
            case Control.WHEEL:
                return control.action.matches("pad:(lt|rt|whammy)") ? 0 : 0.5f;
            case Control.KNOB:
                return 0.5f;
            default:
                return 0;
        }
    }

    void setEdit(boolean edit) {
        release();
        mEdit = edit;
        select(null);
    }

    Control getSelected() {
        return mSelected;
    }

    void select(Control control) {
        mSelected = control;
        mOnSelect.onSelect(control);
        invalidate();
    }

    /** All the fingers up, without a touch. */
    void release() {
        for (Finger finger : mFingers) {
            if (finger.control != null) {
                up(finger);
            }
        }
        if (mProfile != null) {
            for (Control control : mProfile.controls) {
                // What the software lights stays as it is
                if (control.down && control.type.equals(Control.TOGGLE) && getLight(control) < 0) {
                    mPlayer.press(control.action, false, 0);
                }
                control.down = false;
                control.step = 0;
            }
        }
        if (mPlayer != null) {
            mPlayer.releaseAll();
        }
        invalidate();
    }

    void setTilt(float value) {
        if (mProfile == null || mPlayer == null || mEdit) {
            return;
        }
        for (Control control : mProfile.controls) {
            if (control.type.equals(Control.TILT) && Math.abs(control.value - value) > 0.01f) {
                control.value = value;
                mPlayer.setTilt(control.action, value);
                invalidate();
            }
        }
    }

    private RectF getRect(Control control) {
        final float cellX = getWidth() / (float) Control.COLUMNS;
        final float cellY = getHeight() / (float) Control.ROWS;
        final float gap = 1.5f * mDensity;
        mRect.set(control.x * cellX + gap, control.y * cellY + gap, (control.x + control.width) * cellX - gap,
                (control.y + control.height) * cellY - gap);
        return mRect;
    }

    /** The last control is above the others. */
    private Control find(float x, float y) {
        if (mProfile == null) {
            return null;
        }
        final List<Control> controls = mProfile.controls;
        for (int i = controls.size() - 1; i >= 0; i--) {
            if (getRect(controls.get(i)).contains(x, y)) {
                return controls.get(i);
            }
        }
        return null;
    }

    // Touch

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mEdit) {
            edit(event);
            return true;
        }
        if (mPlayer == null) {
            return true;
        }
        final int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.getPointerId(index) < FINGERS) {
                    final Control control = find(event.getX(index), event.getY(index));
                    if (control != null && !control.type.equals(Control.TEXT) && !control.type.equals(Control.TILT)) {
                        down(mFingers[event.getPointerId(index)], control, event.getX(index), event.getY(index),
                                event.getEventTime());
                    }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    if (event.getPointerId(i) < FINGERS && mFingers[event.getPointerId(i)].control != null) {
                        move(mFingers[event.getPointerId(i)], event.getX(i), event.getY(i), event.getEventTime());
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(index) < FINGERS && mFingers[event.getPointerId(index)].control != null) {
                    final Finger finger = mFingers[event.getPointerId(index)];
                    tap(finger, event.getEventTime());
                    up(finger);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                for (Finger finger : mFingers) {
                    if (finger.control != null) {
                        up(finger);
                    }
                }
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    private void down(Finger finger, Control control, float x, float y, long time) {
        finger.control = control;
        finger.startX = finger.lastX = x;
        finger.startY = finger.lastY = y;
        finger.time = time;
        finger.moved = false;
        finger.note = -1;
        finger.action = null;
        switch (control.type) {
            case Control.BUTTON:
            case Control.FRET:
                pressButton(finger, control, y);
                break;
            case Control.TOGGLE:
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                control.down = getLight(control) >= 0 ? getLight(control) == 0 : !control.down;
                mPlayer.press(control.action, control.down, 100);
                break;
            case Control.STEPS:
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                control.step = (control.step + 1) % Control.split(control.action).length;
                finger.action = Control.pick(control.action, control.step);
                mPlayer.press(finger.action, true, 100);
                break;
            case Control.PIANO:
                playPiano(finger, x, y);
                break;
            case Control.SCALE:
                playScale(finger, x, y);
                break;
            case Control.FADER:
            case Control.WHEEL:
                control.down = true;
                if (isRemote(control)) {
                    mRemote.touch(control.action, true);
                    control.value = getPlace(control);
                }
                finger.start = control.value;
                break;
            case Control.STICK:
            case Control.CROSS:
            case Control.XY:
                moveStick(control, x, y);
                break;
            default:
                control.down = true;
                if (control.type.equals(Control.KNOB) && !mPlayer.isEndless(control.action)) {
                    control.value = getPlace(control);
                }
                finger.start = control.value;
                break;
        }
    }

    private void pressButton(Finger finger, Control control, float y) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        final boolean held = control.down;
        control.down = true;
        for (String action : Control.split(control.action)) {
            // Two fingers on one key are one press, as on a real keyboard: up() lets it go only once. A note starts again
            if (!held || Player.getKind(action).equals("note")) {
                mPlayer.press(action, true, getVelocity(y, getRect(control)));
            }
        }
        finger.control = control;
    }

    /** Louder near the lower edge, as on the key of a piano: this screen does not feel how hard a finger is. */
    private static int getVelocity(float y, RectF rect) {
        return 50 + Math.round(77 * Math.max(0, Math.min(1, (y - rect.top) / rect.height())));
    }

    private void move(Finger finger, float x, float y, long time) {
        final Control control = finger.control;
        final float dx = x - finger.lastX;
        final float dy = y - finger.lastY;
        if (Math.hypot(x - finger.startX, y - finger.startY) > mSlop) {
            finger.moved = true;
        }
        switch (control.type) {
            case Control.FRET:
                final Control next = find(x, y);
                if (next != null && next != control && next.type.equals(Control.FRET)) {
                    up(finger);
                    down(finger, next, x, y, time);
                    return;
                }
                break;
            case Control.PIANO:
                playPiano(finger, x, y);
                break;
            case Control.SCALE:
                playScale(finger, x, y);
                break;
            case Control.FADER:
            case Control.WHEEL:
                // From where it is: a touch never makes the sound jump
                final RectF rect = getRect(control);
                final boolean flat = rect.width() > rect.height();
                final float size = (flat ? rect.width() : rect.height()) - 24 * mDensity;
                setValue(control, finger.start + (flat ? x - finger.startX : finger.startY - y) / size);
                break;
            case Control.KNOB:
                final float turn = x - finger.startX + finger.startY - y;
                if (mPlayer.isEndless(control.action)) {
                    final int steps = (int) (turn / (8 * mDensity)) - (int) finger.start;
                    if (steps != 0) {
                        finger.start += steps;
                        control.value = (control.value + steps / 24f + 1) % 1;
                        mPlayer.turn(control.action, steps);
                    }
                } else {
                    setValue(control, finger.start + turn / (200 * mDensity));
                }
                break;
            case Control.JOG:
                final RectF wheel = getRect(control);
                final double before = Math.atan2(finger.lastY - wheel.centerY(), finger.lastX - wheel.centerX());
                double angle = Math.atan2(y - wheel.centerY(), x - wheel.centerX()) - before;
                if (angle > Math.PI) {
                    angle -= 2 * Math.PI;
                } else if (angle < -Math.PI) {
                    angle += 2 * Math.PI;
                }
                final float old = control.value2;
                control.value2 = (float) (old + angle);
                final int steps = (int) Math.floor(control.value2 / (Math.PI / 12)) - (int) Math.floor(old / (Math.PI / 12));
                if (steps != 0) {
                    mPlayer.turn(control.action, steps);
                }
                break;
            case Control.STICK:
            case Control.CROSS:
            case Control.XY:
                moveStick(control, x, y);
                break;
            case Control.TRACKPAD:
                // At once, even if this becomes a tap: a game must not wait for the first 8 dp of each touch
                mPlayer.moveMouse(dx * 1.4f, dy * 1.4f);
                break;
            default:
                break;
        }
        finger.lastX = x;
        finger.lastY = y;
    }

    private void tap(Finger finger, long time) {
        final Control control = finger.control;
        if (finger.moved || time - finger.time > 250) {
            return;
        }
        if (control.type.equals(Control.TRACKPAD)) {
            mPlayer.press("mouse:left", true, 100);
            mPlayer.press("mouse:left", false, 0);
        } else if (control.type.equals(Control.KNOB) && isRemote(control) && mPlayer.isEndless(control.action)) {
            mPlayer.press(control.action, true, 100);
            mPlayer.press(control.action, false, 0);
        } else if (control.type.equals(Control.KNOB) && !mPlayer.isEndless(control.action)) {
            if (mTapped == control && time - mTapTime < 400) {
                setValue(control, 0.5f);
                mTapped = null;
            } else {
                mTapped = control;
                mTapTime = time;
            }
        }
    }

    private void up(Finger finger) {
        final Control control = finger.control;
        finger.control = null;
        if (control.type.equals(Control.TOGGLE)) {
            return;
        }
        if (finger.action != null) {
            // Each touch has its own step
            mPlayer.press(finger.action, false, 0);
            finger.action = null;
        }
        for (Finger other : mFingers) {
            // The other hand still holds it
            if (other.control == control && !control.type.equals(Control.PIANO)
                    && !control.type.equals(Control.SCALE)) {
                return;
            }
        }
        if (finger.note >= 0) {
            stopNote(finger, control);
        }
        control.down = false;
        switch (control.type) {
            case Control.BUTTON:
            case Control.FRET:
                final String[] actions = Control.split(control.action);
                for (int i = actions.length - 1; i >= 0; i--) {
                    mPlayer.press(actions[i], false, 0);
                }
                break;
            case Control.FADER:
                if (isRemote(control)) {
                    mRemote.touch(control.action, false);
                }
                break;
            case Control.WHEEL:
                setValue(control, getRest(control));
                break;
            case Control.STICK:
            case Control.CROSS:
                control.value = 0;
                control.value2 = 0;
                mPlayer.setStick(control, 0, 0);
                break;
            default:
                break;
        }
    }

    private void setValue(Control control, float value) {
        final float limited = Math.max(0, Math.min(1, value));
        if (limited != control.value) {
            control.value = limited;
            mPlayer.setValue(control.action, limited);
        }
    }

    private void moveStick(Control control, float x, float y) {
        final RectF rect = getRect(control);
        final boolean pad = control.type.equals(Control.XY);
        final float reach = pad ? 0 : Math.min(rect.width(), rect.height()) / 2 * 0.7f;
        float dx = (x - rect.centerX()) / (pad ? rect.width() / 2 : reach);
        float dy = (rect.centerY() - y) / (pad ? rect.height() / 2 : reach);
        final float length = (float) Math.hypot(dx, dy);
        if (pad) {
            dx = Math.max(-1, Math.min(1, dx));
            dy = Math.max(-1, Math.min(1, dy));
        } else if (length > 1) {
            dx /= length;
            dy /= length;
        }
        control.down = true;
        control.value = dx;
        control.value2 = dy;
        mPlayer.setStick(control, dx, dy);
    }

    // The piano: note:first note:number of white keys, the first one is always a C, a D...

    private static int getFirst(Control control) {
        return parse(control.action.split("[:/]"), 1, 48);
    }

    private static int getWhites(Control control) {
        return Math.max(5, Math.min(52, parse(control.action.split("[:/]"), 2, 14)));
    }

    private static int parse(String[] part, int index, int other) {
        try {
            return Integer.parseInt(part[index]);
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
            return other;
        }
    }

    private static String getNote(Control control, int note) {
        final int slash = control.action.indexOf('/');
        return "note:" + note + (slash < 0 ? "" : control.action.substring(slash));
    }

    /** The note of a white key from the left of the piano. */
    private static int getWhite(int first, int index) {
        int octave = first / 12;
        int step = 0;
        while (step < 6 && WHITE[step] < first % 12) {
            step++;
        }
        step += index;
        octave += step / 7;
        return octave * 12 + WHITE[step % 7];
    }

    private void playPiano(Finger finger, float x, float y) {
        final Control control = finger.control;
        final RectF rect = getRect(control);
        final int whites = getWhites(control);
        final float width = rect.width() / whites;
        final int index = Math.max(0, Math.min(whites - 1, (int) ((x - rect.left) / width)));
        int note = getWhite(getFirst(control), index);
        float depth = (y - rect.top) / rect.height();
        if (depth < 0.6f) {
            final float inside = (x - rect.left) / width - index;
            if (inside > 0.7f && index < whites - 1 && isBlack(note + 1)) {
                note++;
            } else if (inside < 0.3f && index > 0 && isBlack(note - 1)) {
                note--;
            }
            depth = isBlack(note) ? depth / 0.6f : depth;
        }
        if (note == finger.note) {
            return;
        }
        stopNote(finger, control);
        // Louder near the edge, as on a real key
        mPlayer.press(getNote(control, note), true, 50 + Math.round(77 * Math.max(0, Math.min(1, depth))));
        finger.note = note;
    }

    // The pads of a scale: note:first note:columns x rows, or mpe: where each finger also bends its note

    private static final int[] PADS = {8, 5};

    /** The columns and the rows. */
    private static int[] getPads(Control control) {
        final String[] part = control.action.split("[:/]");
        try {
            final String[] size = part[2].split("x");
            return new int[] {Math.max(1, Math.min(16, Integer.parseInt(size[0]))),
                    Math.max(1, Math.min(12, Integer.parseInt(size[1])))};
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
            return PADS;
        }
    }

    private int getPadNote(Control control, int column, int row) {
        return Scale.getNote(mPlayer.getScale(), mPlayer.getRoot(), getFirst(control), column, row);
    }

    private void playScale(Finger finger, float x, float y) {
        final Control control = finger.control;
        final RectF rect = getRect(control);
        final int[] pads = getPads(control);
        final float right = Math.max(0, Math.min(pads[0] - 0.001f, (x - rect.left) * pads[0] / rect.width()));
        final float up = Math.max(0, Math.min(pads[1] - 0.001f, (rect.bottom - y) * pads[1] / rect.height()));
        final float height = up - (int) up;
        final int velocity = 50 + Math.round(77 * (1 - height));
        final int note = getPadNote(control, (int) right, (int) up);
        if (!control.action.startsWith("mpe:")) {
            if (note != finger.note) {
                stopNote(finger, control);
                mPlayer.press(getNote(control, note), true, velocity);
                finger.note = note;
            }
            return;
        }
        if (finger.note < 0) {
            finger.note = note;
            finger.velocity = velocity;
            finger.start = height;
            mPlayer.startVoice(finger.index, note, velocity, height);
            return;
        }
        if (!finger.moved) {
            return;
        }
        // In the middle of a pad the note is right, between two it slides. A finger stays in the row where it started
        final int row = Math.max(0, Math.min(pads[1] - 1,
                (int) ((rect.bottom - finger.startY) * pads[1] / rect.height())));
        final float place = Math.max(0, Math.min(pads[0] - 1, right - 0.5f));
        final int low = getPadNote(control, (int) place, row);
        final int high = getPadNote(control, Math.min(pads[0] - 1, (int) place + 1), row);
        // Less than half a pad from where it started: only the vibrato of a hand
        final float before = Math.max(0, Math.min(pads[0] - 1, (finger.startX - rect.left) * pads[0] / rect.width() - 0.5f));
        final int lowBefore = getPadNote(control, (int) before, row);
        final int highBefore = getPadNote(control, Math.min(pads[0] - 1, (int) before + 1), row);
        final float offset = lowBefore + (highBefore - lowBefore) * (before - (int) before) - finger.note;
        final float pitch = low + (high - low) * (place - (int) place) - offset * Math.max(0, 1 - Math.abs(place - before));
        final float tall = Math.max(0, Math.min(1, (rect.bottom - y) * pads[1] / rect.height() - row));
        mPlayer.moveVoice(finger.index, pitch, tall, finger.velocity + Math.round((tall - finger.start) * 127));
    }

    private void stopNote(Finger finger, Control control) {
        final int note = finger.note;
        finger.note = -1;
        if (control.action.startsWith("mpe:")) {
            mPlayer.stopVoice(finger.index);
        } else if (note >= 0 && !isPlayed(control, note)) {
            // The same note is on several pads: the last finger ends it
            mPlayer.press(getNote(control, note), false, 0);
        }
    }

    private static boolean isBlack(int note) {
        final int step = note % 12;
        return step == 1 || step == 3 || step == 6 || step == 8 || step == 10;
    }

    private boolean isPlayed(Control control, int note) {
        for (Finger finger : mFingers) {
            if (finger.control == control && finger.note == note) {
                return true;
            }
        }
        return false;
    }

    // Changes of the user

    private void edit(MotionEvent event) {
        final float x = event.getX();
        final float y = event.getY();
        final Finger finger = mFingers[0];
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                final Control old = mSelected;
                mResize = old != null && isCorner(old, x, y);
                if (!mResize) {
                    select(find(x, y));
                }
                finger.startX = x;
                finger.startY = y;
                if (mSelected != null) {
                    finger.lastX = mResize ? mSelected.width : mSelected.x;
                    finger.lastY = mResize ? mSelected.height : mSelected.y;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (mSelected == null) {
                    break;
                }
                final int dx = Math.round(finger.lastX + (x - finger.startX) * Control.COLUMNS / getWidth());
                final int dy = Math.round(finger.lastY + (y - finger.startY) * Control.ROWS / getHeight());
                if (mResize) {
                    mSelected.width = Math.min(dx, Control.COLUMNS - mSelected.x);
                    mSelected.height = Math.min(dy, Control.ROWS - mSelected.y);
                } else {
                    mSelected.x = dx;
                    mSelected.y = dy;
                }
                mSelected.limit();
                invalidate();
                break;
            default:
                break;
        }
    }

    private boolean isCorner(Control control, float x, float y) {
        final RectF rect = getRect(control);
        final float size = 28 * mDensity;
        return x > rect.right - size && x < rect.right + size / 2 && y > rect.bottom - size && y < rect.bottom + size / 2;
    }

    // Drawing

    private boolean isRemote(Control control) {
        return mRemote != null && mRemote.knows(control.action);
    }

    private int getLight(Control control) {
        return isRemote(control) ? mRemote.getLight(control.action) : Remote.UNKNOWN;
    }

    /** Where the software says that a knob or a fader is, or else where the finger left it. */
    private float getPlace(Control control) {
        final float place = isRemote(control) ? mRemote.getValue(control.action) : Remote.UNKNOWN;
        return place < 0 ? control.value : place;
    }

    private String getLabel(Control control) {
        final String label = Control.pick(control.label, control.step);
        if (control.type.equals(Control.TEXT) && control.action.equals("scale:name") && mPlayer != null) {
            return Scale.getName(mPlayer.getRoot()) + " "
                    + getResources().getStringArray(R.array.scales)[mPlayer.getScale()];
        }
        if (isRemote(control) && (label.isEmpty() || control.type.equals(Control.TEXT))) {
            final String text = mRemote.getText(control.action);
            if (text != null) {
                return text;
            }
        }
        if (!label.isEmpty() || control.type.equals(Control.PIANO) || control.type.equals(Control.STICK)
                || control.type.equals(Control.CROSS) || control.type.equals(Control.TEXT)) {
            return label;
        }
        return Player.getLabel(Control.pick(control.action, control.step), mLayout, mMac);
    }

    private static int darken(int color) {
        return 0xff000000 | (color >> 16 & 0xff) / 3 << 16 | (color >> 8 & 0xff) / 3 << 8 | (color & 0xff) / 3;
    }

    private void drawText(Canvas canvas, String text, float x, float y, float width, float height, int color) {
        final String[] lines = text.split("\n");
        float size = Math.min(18 * mDensity, height / lines.length * 0.7f);
        mPaint.setTextSize(size);
        for (String line : lines) {
            final float wide = mPaint.measureText(line);
            if (wide > width) {
                size = Math.max(8 * mDensity, size * width / wide);
                mPaint.setTextSize(size);
            }
        }
        mPaint.setColor(color);
        mPaint.setStyle(Paint.Style.FILL);
        float line = y - (lines.length - 1) * size * 0.6f - (mPaint.ascent() + mPaint.descent()) / 2;
        for (String part : lines) {
            canvas.drawText(part, x, line, mPaint);
            line += size * 1.2f;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mProfile == null) {
            return;
        }
        for (Control control : mProfile.controls) {
            draw(canvas, control);
        }
        if (mEdit && mSelected != null) {
            final RectF rect = getRect(mSelected);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(3 * mDensity);
            mPaint.setColor(LIGHT);
            canvas.drawRoundRect(rect, 6 * mDensity, 6 * mDensity, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(rect.right - 8 * mDensity, rect.bottom - 8 * mDensity, 9 * mDensity, mPaint);
        }
    }

    private void draw(Canvas canvas, Control control) {
        final RectF rect = getRect(control);
        final float x = rect.centerX();
        final float y = rect.centerY();
        final float width = rect.width();
        final float height = rect.height();
        final float corner = 6 * mDensity;
        final int color = COLORS[control.color];
        final int accent = control.color == 0 ? COLORS[1] : color;
        final float radius = Math.min(width, height) / 2;
        final String label = getLabel(control);
        final boolean remote = isRemote(control);
        int light = getLight(control);
        if (light > 0 && (light & Remote.BLINK) != 0) {
            postInvalidateDelayed(BLINK_MS);
            light = SystemClock.uptimeMillis() / BLINK_MS % 2 == 0 ? Remote.OFF : light & ~Remote.BLINK;
        }
        final boolean on = control.down || light > 0;
        mPaint.setStyle(Paint.Style.FILL);
        switch (control.type) {
            case Control.KNOB:
            case Control.JOG:
                final float size = Math.min(radius * 0.8f, height * 0.36f);
                final boolean jog = control.type.equals(Control.JOG);
                final float round = jog ? radius * 0.92f : size;
                final float middle = jog ? y : rect.top + size + 4 * mDensity;
                mPaint.setColor(on ? accent : COLORS[0]);
                canvas.drawCircle(x, middle, round, mPaint);
                final float turn = jog || !remote ? control.value
                        : mPlayer.isEndless(control.action) ? mRemote.getValue(control.action)
                        : control.down ? control.value : getPlace(control);
                final double angle = jog ? control.value2 - Math.PI / 2 : (0.75 + turn * 1.5) * Math.PI;
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(4 * mDensity);
                mPaint.setColor(accent);
                if (jog) {
                    canvas.drawCircle(x, middle, round, mPaint);
                } else if (turn >= 0) {
                    mRect.set(x - round, middle - round, x + round, middle + round);
                    canvas.drawArc(mRect, 135, 270 * turn, false, mPaint);
                }
                if (jog || turn >= 0) {
                    mPaint.setColor(LIGHT);
                    canvas.drawLine(x + (float) Math.cos(angle) * round * 0.5f,
                            middle + (float) Math.sin(angle) * round * 0.5f, x + (float) Math.cos(angle) * round * 0.85f,
                            middle + (float) Math.sin(angle) * round * 0.85f, mPaint);
                }
                if (jog) {
                    drawText(canvas, label, x, y, round, round * 0.5f, DIM);
                } else {
                    drawText(canvas, label, x, middle + size + height * 0.12f, width, height * 0.22f, LIGHT);
                }
                break;
            case Control.FADER:
            case Control.WHEEL:
                final boolean flat = width > height;
                final float value = control.down ? control.value : getPlace(control);
                mPaint.setColor(darken(COLORS[0]));
                canvas.drawRoundRect(rect, corner, corner, mPaint);
                if (remote) {
                    final float level = mRemote.getMeter(control.action);
                    mPaint.setColor(level > 0.9f ? COLORS[3] : COLORS[2]);
                    canvas.drawRect(rect.right - 6 * mDensity, rect.bottom - height * level, rect.right, rect.bottom, mPaint);
                }
                final float handle = 12 * mDensity;
                final float place = flat ? rect.left + handle + (width - 2 * handle) * value
                        : rect.bottom - handle - (height - 2 * handle) * value;
                mPaint.setColor(COLORS[0]);
                if (flat) {
                    canvas.drawRect(rect.left + handle, y - 2 * mDensity, rect.right - handle, y + 2 * mDensity, mPaint);
                    mRect.set(place - handle, rect.top + corner, place + handle, rect.bottom - corner);
                } else {
                    canvas.drawRect(x - 2 * mDensity, rect.top + handle, x + 2 * mDensity, rect.bottom - handle, mPaint);
                    mRect.set(rect.left + corner, place - handle, rect.right - corner, place + handle);
                }
                mPaint.setColor(accent);
                canvas.drawRoundRect(mRect, corner, corner, mPaint);
                if (flat) {
                    drawText(canvas, label, x, y, width * 0.6f, height * 0.4f, LIGHT);
                } else {
                    drawText(canvas, label, x, place, width - 2 * corner, 2 * handle, LIGHT);
                }
                break;
            case Control.STICK:
            case Control.XY:
                final boolean pad = control.type.equals(Control.XY);
                mPaint.setColor(darken(accent));
                if (pad) {
                    canvas.drawRoundRect(rect, corner, corner, mPaint);
                } else {
                    canvas.drawCircle(x, y, radius, mPaint);
                }
                drawText(canvas, label, x, y, width * 0.8f, height * 0.2f, DIM);
                mPaint.setColor(on ? LIGHT : accent);
                final float reach = radius * 0.6f;
                canvas.drawCircle(x + (pad ? control.value * width / 2 : control.value * reach),
                        y - control.value2 * (pad ? height / 2 : reach), pad ? 14 * mDensity : radius * 0.4f, mPaint);
                break;
            case Control.CROSS:
                mPaint.setColor(COLORS[0]);
                final float arm = radius * 0.34f;
                canvas.drawRoundRect(x - radius, y - arm, x + radius, y + arm, corner, corner, mPaint);
                canvas.drawRoundRect(x - arm, y - radius, x + arm, y + radius, corner, corner, mPaint);
                final String arrows = "\u25b2\u25c0\u25bc\u25b6";
                for (int i = 0; i < 4; i++) {
                    drawText(canvas, arrows.substring(i, i + 1), x + (i == 1 ? -1 : i == 3 ? 1 : 0) * radius * 0.7f,
                            y + (i == 0 ? -1 : i == 2 ? 1 : 0) * radius * 0.7f, arm, arm * 1.4f,
                            (control.step >> i & 1) != 0 ? accent : LIGHT);
                }
                break;
            case Control.PIANO:
                drawPiano(canvas, control);
                break;
            case Control.SCALE:
                drawScale(canvas, control);
                break;
            case Control.TILT:
                mPaint.setColor(darken(accent));
                canvas.drawRoundRect(rect, corner, corner, mPaint);
                mPaint.setColor(accent);
                canvas.drawRect(Math.min(x, x + control.value * width / 2), rect.top,
                        Math.max(x, x + control.value * width / 2), rect.bottom, mPaint);
                drawText(canvas, label, x, y, width * 0.9f, height * 0.7f, LIGHT);
                break;
            case Control.TRACKPAD:
                mPaint.setColor(on ? 0xff202326 : 0xff141618);
                canvas.drawRoundRect(rect, corner, corner, mPaint);
                drawText(canvas, label, x, y, width * 0.8f, Math.min(height * 0.3f, 24 * mDensity), DIM);
                break;
            case Control.TEXT:
                mPaint.setColor(darken(accent));
                canvas.drawRoundRect(rect, corner, corner, mPaint);
                drawText(canvas, label, x, y, width * 0.9f, height * 0.8f, LIGHT);
                break;
            default:
                // A button that the software can light is dark until then
                if (light > 0 && light < COLORS.length) {
                    mPaint.setColor(COLORS[light]);
                } else if (on || (control.type.equals(Control.STEPS) && control.step > 0)) {
                    mPaint.setColor(accent);
                } else {
                    mPaint.setColor(light == Remote.OFF || control.type.equals(Control.TOGGLE) ? darken(accent) : color);
                }
                canvas.drawRoundRect(rect, corner, corner, mPaint);
                if (control.down && control.color != 0) {
                    mPaint.setColor(0x60ffffff);
                    canvas.drawRoundRect(rect, corner, corner, mPaint);
                }
                drawText(canvas, label, x, y, width * 0.88f, height * 0.8f, LIGHT);
                break;
        }
    }

    private void drawScale(Canvas canvas, Control control) {
        if (mPlayer == null) {
            return;
        }
        final RectF rect = new RectF(getRect(control));
        final int[] pads = getPads(control);
        final float width = rect.width() / pads[0];
        final float height = rect.height() / pads[1];
        final float gap = 1.5f * mDensity;
        final int accent = COLORS[control.color == 0 ? 1 : control.color];
        for (int row = 0; row < pads[1]; row++) {
            for (int column = 0; column < pads[0]; column++) {
                final int note = getPadNote(control, column, row);
                final float left = rect.left + column * width;
                final float top = rect.bottom - (row + 1) * height;
                final boolean root = Math.floorMod(note - mPlayer.getRoot(), 12) == 0;
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(isPlayed(control, note) ? LIGHT : root ? accent : COLORS[0]);
                canvas.drawRoundRect(left + gap, top + gap, left + width - gap, top + height - gap, 6 * mDensity,
                        6 * mDensity, mPaint);
                drawText(canvas, Scale.getName(note) + (root ? note / 12 - 1 + mPlayer.getOctave() : ""),
                        left + width / 2, top + height / 2, width * 0.8f, height * 0.5f,
                        isPlayed(control, note) ? 0xff202124 : root ? LIGHT : DIM);
            }
        }
    }

    private void drawPiano(Canvas canvas, Control control) {
        final RectF rect = new RectF(getRect(control));
        final int whites = getWhites(control);
        final int first = getFirst(control);
        final float width = rect.width() / whites;
        final float corner = 3 * mDensity;
        for (int i = 0; i < whites; i++) {
            final int note = getWhite(first, i);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(isPlayed(control, note) ? COLORS[1] : 0xffe8eaed);
            canvas.drawRoundRect(rect.left + i * width + mDensity, rect.top, rect.left + (i + 1) * width - mDensity,
                    rect.bottom, corner, corner, mPaint);
            if (note % 12 == 0) {
                drawText(canvas, "C" + (note / 12 - 1 + (mPlayer == null ? 0 : mPlayer.getOctave())),
                        rect.left + (i + 0.5f) * width, rect.bottom - 14 * mDensity, width, 24 * mDensity, 0xff5f6368);
            }
        }
        for (int i = 0; i < whites - 1; i++) {
            final int note = getWhite(first, i) + 1;
            if (isBlack(note)) {
                mPaint.setColor(isPlayed(control, note) ? COLORS[1] : 0xff202124);
                canvas.drawRoundRect(rect.left + (i + 0.7f) * width, rect.top, rect.left + (i + 1.3f) * width,
                        rect.top + rect.height() * 0.6f, corner, corner, mPaint);
            }
        }
    }
}
