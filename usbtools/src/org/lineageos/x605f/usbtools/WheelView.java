/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** The wheel of a mouse: slide to scroll, tap to click, hold to keep the button down. */
final class WheelView extends View {

    /** As on the touchpad of the tablet, in dp for one step of the wheel. */
    private static final int STEP = 12;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TouchpadView.Listener mListener;
    private final float mDensity;
    private final float mSlop;
    private float mY;
    private float mRest;
    private boolean mScrolling;
    private boolean mDown;
    private final Runnable mHold = () -> {
        mDown = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        middle(true);
    };

    WheelView(Context context, TouchpadView.Listener listener) {
        super(context);
        mListener = listener;
        mDensity = getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setContentDescription(context.getString(R.string.wheel));
    }

    private void middle(boolean down) {
        mListener.onButton(TouchpadView.MIDDLE, down);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mY = event.getY();
                mRest = 0;
                mScrolling = false;
                postDelayed(mHold, ViewConfiguration.getLongPressTimeout());
                setPressed(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mDown || (!mScrolling && Math.abs(event.getY() - mY) < mSlop)) {
                    return true;
                }
                if (!mScrolling) {
                    mScrolling = true;
                    removeCallbacks(mHold);
                }
                mRest += (event.getY() - mY) / mDensity / STEP;
                mY = event.getY();
                final int steps = (int) mRest;
                if (steps != 0) {
                    mRest -= steps;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    mListener.onScroll(0, steps);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(mHold);
                setPressed(false);
                if (mDown) {
                    mDown = false;
                    middle(false);
                } else if (!mScrolling && event.getActionMasked() == MotionEvent.ACTION_UP) {
                    middle(true);
                    middle(false);
                }
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float radius = 6 * mDensity;
        mPaint.setColor(isPressed() ? 0xff1a73e8 : 0xff3c4043);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, mPaint);
        mPaint.setColor(0xffdadce0);
        mPaint.setStrokeWidth(2 * mDensity);
        for (int i = -2; i <= 2; i++) {
            final float y = getHeight() / 2f + i * 8 * mDensity;
            final float side = (12 - 2 * Math.abs(i)) * mDensity;
            canvas.drawLine(getWidth() / 2f - side, y, getWidth() / 2f + side, y, mPaint);
        }
    }
}
