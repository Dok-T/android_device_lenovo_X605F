/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Two fingers scroll or zoom, for a PC that only sees a mouse. They do one of them until they go up. */
final class TwoFingers {

    interface Listener {
        void onScroll(int x, int y);

        /** The wheel with Ctrl, as most programs zoom. */
        void onZoom(int steps);
    }

    private final Listener mListener;
    private final float mDensity;
    private final float mSlop;
    private float mMovedX;
    private float mMovedY;
    private float mRestX;
    private float mRestY;
    private float mRestZoom;
    private float mSpread;
    private boolean mZooming;
    private boolean mScrolling;

    TwoFingers(Context context, Listener listener) {
        mListener = listener;
        mDensity = context.getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    /** The middle of the fingers, without the one that goes up, or -1. */
    static float middle(MotionEvent event, boolean vertical, int without) {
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

    private static float getSpread(MotionEvent event) {
        return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
    }

    void start() {
        mMovedX = mMovedY = mRestX = mRestY = mRestZoom = 0;
        mZooming = mScrolling = false;
    }

    /** Each time a finger comes. */
    void setSpread(MotionEvent event) {
        mSpread = getSpread(event);
    }

    /** x and y: how far the middle of the fingers went. */
    void move(MotionEvent event, float x, float y) {
        final float spread = getSpread(event);
        if (!mZooming && !mScrolling) {
            mMovedX += x;
            mMovedY += y;
            if (Math.abs(spread - mSpread) > 3 * mSlop) {
                mZooming = true;
            } else if (Math.hypot(mMovedX, mMovedY) > mSlop) {
                mScrolling = true;
            }
            return;
        }
        if (mZooming) {
            mRestZoom += (spread - mSpread) / mDensity / 24;
            mSpread = spread;
            final int steps = (int) mRestZoom;
            mRestZoom -= steps;
            if (steps != 0) {
                mListener.onZoom(steps);
            }
            return;
        }
        // The page follows the fingers, like on the tablet
        mRestX -= x / mDensity / 16;
        mRestY += y / mDensity / 16;
        final int columns = (int) mRestX;
        final int lines = (int) mRestY;
        mRestX -= columns;
        mRestY -= lines;
        if (columns != 0 || lines != 0) {
            mListener.onScroll(columns, lines);
        }
    }
}
