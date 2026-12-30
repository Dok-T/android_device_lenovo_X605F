/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * A graphics tablet: each place here is one place on the screen of the PC. The screen of the tablet feels no pen that
 * is only near, so a button moves the pointer without a line.
 *
 * For a game, the PC gets a mouse in place of the pen: Windows waits after each touch of a pen, to know if it holds or
 * moves.
 *
 * With several fingers, the newest one counts in a game, and not the hand that rests on the glass. For a drawing, two
 * fingers scroll and zoom. Without, only the first one counts.
 */
final class PenView extends View {

    interface Listener extends TwoFingers.Listener {
        /** x and y from 0 to 32767, pressure from 0 to 1023. */
        void onPen(int state, int x, int y, int pressure);

        /** The same places. Buttons: 1 left, 2 right. */
        void onPlace(int buttons, int x, int y);
    }

    private static final int DRAWS = 1;
    private static final int BUTTON = 2;
    private static final int RUBBER = 4;
    private static final int RUBS_OUT = 8;
    private static final int NEAR = 16;
    private static final int MAX_PRESSURE = 1023;
    private static final int LEFT = 1;
    private static final int RIGHT = 2;
    private static final int BACKGROUND = 0xff202124;

    static final String[] SCREENS = {"16:9", "16:10", "21:9", "4:3"};
    private static final float[] SHAPES = {16 / 9f, 16 / 10f, 21 / 9f, 4 / 3f};
    /** In percent of the room. A small one needs less of the arm. */
    static final int[] SIZES = {100, 80, 60, 40};

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mArea = new RectF();
    private final Listener mListener;
    private final TwoFingers mTwoFingers;
    private final float mDensity;
    private final int mSlop;
    private int mShape;
    private int mSize;
    private boolean mGame;
    private boolean mMulti;
    private boolean mInsideOnly;
    private boolean mHover;
    private boolean mButton;
    private boolean mRubber;
    private boolean mPressureOn;
    /** What the pen does until it goes up. */
    private int mState;
    private int mFinger = -1;
    /** Bits of the fingers that came down in the area, or of all when the option is off. */
    private int mInside;
    /** A touch that waits: a second finger may come. */
    private MotionEvent mFirst;
    private final Runnable mStart = this::startFirst;
    /** Two fingers scroll or zoom, and where their middle is. */
    private boolean mTwo;
    private float mMiddleX;
    private float mMiddleY;
    /** Where the other fingers were when the one that counts went up. */
    private MotionEvent mOthers;
    private int mX;
    private int mY;
    /** The lightest and the hardest touch so far: they are not the same for a finger and for a stylus. */
    private float mLightest = Float.MAX_VALUE;
    private float mHardest;
    private float mPressure;

    PenView(Context context, Listener listener) {
        super(context);
        mListener = listener;
        mTwoFingers = new TwoFingers(context, listener);
        mDensity = getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setBackgroundColor(BACKGROUND);
        setContentDescription(context.getString(R.string.tablet));
    }

    void setShape(int shape, int size) {
        mShape = shape;
        mSize = size;
        setArea();
    }

    /** Only while no finger is there. */
    void setGame(boolean on) {
        mGame = on;
    }

    /** Only while no finger is there. */
    void setMulti(boolean on) {
        mMulti = on;
    }

    /** A touch next to the area does nothing. One that comes from the area stays at its edge. */
    void setInsideOnly(boolean on) {
        mInsideOnly = on;
        invalidate();
    }

    void setHover(boolean on) {
        mHover = on;
    }

    void setButton(boolean on) {
        mButton = on;
    }

    void setRubber(boolean on) {
        mRubber = on;
    }

    void setPressure(boolean on) {
        mPressureOn = on;
    }

    private void setArea() {
        final float border = 8 * mDensity;
        final float width = getWidth() - 2 * border;
        final float height = getHeight() - 2 * border;
        final float shape = SHAPES[mShape];
        // The same shape as the screen of the PC: a circle stays a circle
        final float w = Math.min(width, height * shape) * SIZES[mSize] / 100;
        final float left = (getWidth() - w) / 2;
        final float top = (getHeight() - w / shape) / 2;
        mArea.set(left, top, left + w, top + w / shape);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        setArea();
    }

    private static int scale(float value, float from, float to) {
        return Math.round(Math.max(0, Math.min(1, (value - from) / (to - from))) * 32767);
    }

    private void setPlace(float x, float y) {
        mX = scale(x, mArea.left, mArea.right);
        mY = scale(y, mArea.top, mArea.bottom);
    }

    /** The panel measures the surface that touches it more than the force: the larger, the harder. */
    private int getPressure(MotionEvent event, int index, boolean first) {
        final float value = event.getPressure(index) + event.getSize(index);
        mLightest = Math.min(mLightest, value);
        mHardest = Math.max(mHardest, value);
        final float range = mHardest - mLightest;
        // A panel that always says the same
        final float wanted = !mPressureOn || range < 0.02f ? 0.5f : 0.1f + 0.9f * (value - mLightest) / range;
        mPressure = first ? wanted : (mPressure + wanted) / 2;
        return Math.round(mPressure * MAX_PRESSURE);
    }

    private void send(int state, int pressure) {
        mListener.onPen(state, mX, mY, pressure);
    }

    private void draw(MotionEvent event, int index, boolean first) {
        setPlace(event.getX(index), event.getY(index));
        if (mGame) {
            mListener.onPlace(mHover ? 0 : (mState & BUTTON) != 0 ? RIGHT : LEFT, mX, mY);
            return;
        }
        final int contact = mHover ? 0 : (mState & RUBBER) != 0 ? RUBS_OUT : DRAWS;
        final int pressure = getPressure(event, index, first);
        send(mState | contact, contact == 0 ? 0 : pressure);
    }

    /** The pen comes near, then touches. */
    private void start(MotionEvent event, int index) {
        release();
        mFinger = event.getPointerId(index);
        mState = NEAR | (mRubber ? RUBBER : 0) | (mButton ? BUTTON : 0);
        setPlace(event.getX(index), event.getY(index));
        if (mGame) {
            mListener.onPlace(0, mX, mY);
        } else {
            send(mState, 0);
        }
        draw(event, index, true);
    }

    private void startFirst() {
        if (mFirst != null) {
            final MotionEvent first = mFirst;
            mFirst = null;
            start(first, 0);
            first.recycle();
        }
    }

    /** The mouse goes to the middle of the fingers: this is what the wheel moves. */
    private void startTwo(MotionEvent event) {
        release();
        mTwo = true;
        mMiddleX = TwoFingers.middle(event, false, -1);
        mMiddleY = TwoFingers.middle(event, true, -1);
        setPlace(mMiddleX, mMiddleY);
        mListener.onPlace(0, mX, mY);
        mTwoFingers.start();
        mTwoFingers.setSpread(event);
    }

    private void moveTwo(MotionEvent event) {
        final float x = TwoFingers.middle(event, false, -1);
        final float y = TwoFingers.middle(event, true, -1);
        mTwoFingers.move(event, x - mMiddleX, y - mMiddleY);
        mMiddleX = x;
        mMiddleY = y;
    }

    /** The pen goes up, then away: a PC wants to see both. */
    void release() {
        removeCallbacks(mStart);
        if (mFirst != null) {
            mFirst.recycle();
            mFirst = null;
        }
        mTwo = false;
        if (mOthers != null) {
            mOthers.recycle();
            mOthers = null;
        }
        if (mFinger == -1) {
            return;
        }
        mFinger = -1;
        if (mGame) {
            mListener.onPlace(0, mX, mY);
        } else {
            send(mState, 0);
            send(0, 0);
        }
    }

    /** Another finger goes on, if it moves. */
    private void findOther(MotionEvent event) {
        for (int i = 0; mOthers != null && i < event.getPointerCount(); i++) {
            final int before = mOthers.findPointerIndex(event.getPointerId(i));
            if (before >= 0 && Math.hypot(event.getX(i) - mOthers.getX(before),
                    event.getY(i) - mOthers.getY(before)) > mSlop) {
                start(event, i);
            }
        }
    }

    private static boolean isStylus(MotionEvent event, int index) {
        return event.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int index = event.getActionIndex();
        final int finger = 1 << event.getPointerId(index);
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mInside = 0;
        }
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
                && (!mInsideOnly || mArea.contains(event.getX(index), event.getY(index)))) {
            mInside |= finger;
        }
        final int fingers = event.getPointerIdBits();
        if ((fingers & mInside) == fingers) {
            onTouch(event);
        } else if ((fingers & mInside) != 0) {
            // As if the other fingers were not there
            final MotionEvent inside = event.split(fingers & mInside);
            onTouch(inside);
            inside.recycle();
        }
        if (action == MotionEvent.ACTION_POINTER_UP) {
            mInside &= ~finger;
        }
        return true;
    }

    private void onTouch(MotionEvent event) {
        final int index = event.getActionIndex();
        // The finger that counts, or -1
        final int first = event.findPointerIndex(mFinger);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestUnbufferedDispatch(event);
                if (mMulti && !mGame && !isStylus(event, 0)) {
                    release();
                    mFirst = MotionEvent.obtain(event);
                    postDelayed(mStart, ViewConfiguration.getTapTimeout());
                } else {
                    start(event, 0);
                }
                return;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (first >= 0 && isStylus(event, first)) {
                    return;
                }
                // A hand that rests on the glass while a stylus comes: the stylus wins
                if (isStylus(event, index) || (mMulti ? mGame : first < 0)) {
                    start(event, index);
                } else if (first < 0 && event.getPointerCount() == 2) {
                    startTwo(event);
                } else {
                    mTwo = false;
                }
                return;
            case MotionEvent.ACTION_MOVE:
                if (mFirst != null && Math.hypot(event.getX() - mFirst.getX(), event.getY() - mFirst.getY()) > mSlop) {
                    startFirst();
                }
                final int moved = event.findPointerIndex(mFinger);
                if (moved >= 0) {
                    draw(event, moved, false);
                } else if (mTwo) {
                    moveTwo(event);
                } else {
                    findOther(event);
                }
                return;
            case MotionEvent.ACTION_POINTER_UP:
                if (first == index) {
                    release();
                    mOthers = mGame && mMulti ? MotionEvent.obtain(event) : null;
                }
                mTwo = false;
                return;
            case MotionEvent.ACTION_UP:
                startFirst();
                release();
                return;
            case MotionEvent.ACTION_CANCEL:
                release();
                return;
            default:
                // A button of a mouse, a pointer that is only near
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mInsideOnly) {
            canvas.drawColor(0xff000000);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(BACKGROUND);
            canvas.drawRect(mArea, mPaint);
        }
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(2 * mDensity);
        mPaint.setColor(0xff9aa0a6);
        canvas.drawRect(mArea, mPaint);
    }
}
