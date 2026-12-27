/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * A touchpad: one finger moves the pointer, a tap clicks, a tap with two fingers is the right click, two fingers
 * scroll, and a tap followed by a move drags.
 */
final class TouchpadView extends View {

    interface Listener {
        void onMove(int x, int y);

        void onScroll(int lines);

        /** 1: left, 2: right. */
        void onButton(int button, boolean down);
    }

    private static final int TAP_TIME = 200;

    private final Listener mListener;
    private final float mDensity;
    private final float mSlop;
    private float mX;
    private float mY;
    private float mRestX;
    private float mRestY;
    private float mRestScroll;
    private float mDistance;
    private int mFingers;
    private long mDownTime;
    private long mLastMove;
    private long mTapTime;
    private boolean mDragging;
    private final Runnable mEndOfClick = () -> button(1, false);

    TouchpadView(Context context, Listener listener) {
        super(context);
        mListener = listener;
        mDensity = getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setBackgroundColor(0xff202124);
    }

    private void button(int button, boolean down) {
        mListener.onButton(button, down);
    }

    private static float middle(MotionEvent event, boolean vertical, int without) {
        float sum = 0;
        int count = 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (i != without) {
                sum += vertical ? event.getY(i) : event.getX(i);
                count++;
            }
        }
        return sum / count;
    }

    private void setPlace(MotionEvent event, int without) {
        mX = middle(event, false, without);
        mY = middle(event, true, without);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mFingers = 1;
                mDistance = 0;
                mRestX = mRestY = mRestScroll = 0;
                mDownTime = mLastMove = event.getEventTime();
                setPlace(event, -1);
                // The left button of the tap before stays down: this finger drags
                if (event.getEventTime() - mTapTime < TAP_TIME) {
                    removeCallbacks(mEndOfClick);
                    mDragging = true;
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                mFingers = Math.max(mFingers, event.getPointerCount());
                setPlace(event, -1);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                setPlace(event, event.getActionIndex());
                return true;
            case MotionEvent.ACTION_MOVE:
                move(event);
                return true;
            case MotionEvent.ACTION_UP:
                up(event.getEventTime() - mDownTime < TAP_TIME && mDistance < mSlop, event.getEventTime());
                return true;
            case MotionEvent.ACTION_CANCEL:
                up(false, event.getEventTime());
                return true;
            default:
                return true;
        }
    }

    private void move(MotionEvent event) {
        final float x = middle(event, false, -1) - mX;
        final float y = middle(event, true, -1) - mY;
        mX += x;
        mY += y;
        final float distance = (float) Math.hypot(x, y);
        mDistance += distance;
        final long time = Math.max(1, event.getEventTime() - mLastMove);
        mLastMove = event.getEventTime();
        if (mDistance < mSlop && mFingers == 1) {
            // Maybe a tap: the pointer stays where it is
            return;
        }
        if (event.getPointerCount() > 1) {
            mRestScroll += y / mDensity / 16;
            final int lines = (int) mRestScroll;
            mRestScroll -= lines;
            if (lines != 0) {
                mListener.onScroll(lines);
            }
            return;
        }
        // A fast finger goes farther
        final float speed = Math.min(3, 0.8f + distance / mDensity / time);
        mRestX += x / mDensity * speed;
        mRestY += y / mDensity * speed;
        final int moveX = (int) mRestX;
        final int moveY = (int) mRestY;
        mRestX -= moveX;
        mRestY -= moveY;
        if (moveX != 0 || moveY != 0) {
            mListener.onMove(moveX, moveY);
        }
    }

    private void up(boolean tap, long time) {
        if (mDragging) {
            mDragging = false;
            button(1, false);
            if (tap) {
                // A double tap
                button(1, true);
                button(1, false);
            }
            return;
        }
        if (!tap) {
            return;
        }
        if (mFingers == 1) {
            button(1, true);
            mTapTime = time;
            postDelayed(mEndOfClick, TAP_TIME);
        } else if (mFingers == 2) {
            button(2, true);
            button(2, false);
        }
    }
}
