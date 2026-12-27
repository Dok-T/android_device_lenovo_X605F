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

/**
 * A graphics tablet: each place here is one place on the screen of the PC. The screen of the tablet feels no pen that
 * is only near, so a button moves the pointer without a line.
 */
final class PenView extends View {

    interface Listener {
        /** x and y from 0 to 32767, pressure from 0 to 1023. */
        void onPen(int state, int x, int y, int pressure);
    }

    private static final int DRAWS = 1;
    private static final int BUTTON = 2;
    private static final int RUBBER = 4;
    private static final int RUBS_OUT = 8;
    private static final int NEAR = 16;
    private static final int MAX_PRESSURE = 1023;

    static final String[] SCREENS = {"16:9", "16:10", "21:9", "4:3"};
    private static final float[] SHAPES = {16 / 9f, 16 / 10f, 21 / 9f, 4 / 3f};

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mArea = new RectF();
    private final Listener mListener;
    private final float mDensity;
    private int mShape;
    private boolean mHover;
    private boolean mButton;
    private boolean mRubber;
    private boolean mPressureOn;
    /** What the pen does until it goes up. */
    private int mState;
    private int mFinger = -1;
    private int mX;
    private int mY;
    /** The lightest and the hardest touch so far: they are not the same for a finger and for a stylus. */
    private float mLightest = Float.MAX_VALUE;
    private float mHardest;
    private float mPressure;

    PenView(Context context, Listener listener) {
        super(context);
        mListener = listener;
        mDensity = getResources().getDisplayMetrics().density;
        setBackgroundColor(0xff202124);
        setContentDescription(context.getString(R.string.tablet));
    }

    void setShape(int shape) {
        mShape = shape;
        setArea();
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
        final float w = Math.min(width, height * shape);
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

    private void setPlace(MotionEvent event, int index) {
        mX = scale(event.getX(index), mArea.left, mArea.right);
        mY = scale(event.getY(index), mArea.top, mArea.bottom);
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
        setPlace(event, index);
        final int contact = mHover ? 0 : (mState & RUBBER) != 0 ? RUBS_OUT : DRAWS;
        final int pressure = getPressure(event, index, first);
        send(mState | contact, contact == 0 ? 0 : pressure);
    }

    /** The pen goes up, then away: a PC wants to see both. */
    void release() {
        if (mFinger != -1) {
            mFinger = -1;
            send(mState, 0);
            send(0, 0);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestUnbufferedDispatch(event);
                mFinger = event.getPointerId(0);
                mState = NEAR | (mRubber ? RUBBER : 0) | (mButton ? BUTTON : 0);
                setPlace(event, 0);
                send(mState, 0);
                draw(event, 0, true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                // A hand that rests on the glass while a stylus comes: the stylus wins
                final int first = event.findPointerIndex(mFinger);
                if (event.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS
                        && (first < 0 || event.getToolType(first) != MotionEvent.TOOL_TYPE_STYLUS)) {
                    release();
                    mFinger = event.getPointerId(index);
                    draw(event, index, true);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                final int moved = event.findPointerIndex(mFinger);
                if (moved >= 0) {
                    draw(event, moved, false);
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(index) == mFinger) {
                    release();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(2 * mDensity);
        mPaint.setColor(0xff9aa0a6);
        canvas.drawRect(mArea, mPaint);
    }
}
