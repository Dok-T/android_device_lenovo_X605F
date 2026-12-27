/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Arrays;

/**
 * The touchpad. A PC that knows touchpads gets each finger and makes the gestures itself, as with the one of a laptop:
 * taps, scrolling, zoom, three and four fingers. For the others, this view makes a mouse of them.
 */
final class TouchpadView extends View {

    interface Listener {
        void onMove(int x, int y);

        void onScroll(int x, int y);

        void onButton(int button, boolean down);

        /** The fingers of a precision touchpad, as the daemon wants them. */
        void onFingers(byte[] fingers);

        /** A key with modifiers, down then up. */
        void onShortcut(int modifiers, int key);

        /** The wheel with Ctrl, as most programs zoom. */
        void onZoom(int steps);
    }

    static final int LEFT = 1;
    static final int RIGHT = 2;
    static final int MIDDLE = 4;

    /** The daemon describes a square of 8.66 inches with 500 points per inch, and five fingers. */
    private static final int POINTS = 4330;
    private static final int FINGERS = 5;

    private static final int TAP_TIME = 200;

    private final Listener mListener;
    private final float mDensity;
    private final float mSlop;
    private float mX;
    private float mY;
    private float mRestX;
    private float mRestY;
    private float mRestScrollX;
    private float mRestScrollY;
    private float mRestZoom;
    private float mSpread;
    private float mSwipeX;
    private float mSwipeY;
    /** Two fingers do one thing until they go up. */
    private boolean mZooming;
    private boolean mScrolling;
    private boolean mSwiped;
    private boolean mPrecise;
    /** The finger in each of the five places of a report, or -1. */
    private final int[] mPlaces = {-1, -1, -1, -1, -1};
    private final byte[] mLastPlaces = new byte[FINGERS * 4];
    private float mDistance;
    private int mFingers;
    private long mDownTime;
    private long mLastMove;
    private long mTapTime;
    private boolean mDragging;
    private final Runnable mEndOfClick = () -> button(LEFT, false);

    TouchpadView(Context context, Listener listener) {
        super(context);
        mListener = listener;
        mDensity = getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setBackgroundColor(0xff202124);
        setContentDescription(context.getString(R.string.trackpad));
    }

    /** All the fingers go up, for the PC too. */
    void release() {
        removeCallbacks(mEndOfClick);
        mDragging = false;
        mFingers = 0;
        if (mPrecise) {
            final byte[] report = new byte[FINGERS * 5 + 3];
            int count = 0;
            for (int i = 0; i < FINGERS; i++) {
                if (mPlaces[i] != -1) {
                    System.arraycopy(mLastPlaces, 4 * i, report, 5 * count + 1, 4);
                    report[5 * count++] = (byte) (i << 4 | 1);
                }
            }
            if (count > 0) {
                report[FINGERS * 5 + 2] = (byte) count;
                mListener.onFingers(report);
            }
        }
        Arrays.fill(mPlaces, -1);
    }

    /** True when the PC wants the fingers. */
    void setPrecise(boolean precise) {
        if (mPrecise != precise) {
            mPrecise = precise;
            Arrays.fill(mPlaces, -1);
        }
    }

    private int getPoint(float pixel, int size) {
        // The panel gives a wrong size in inches to Android: the density is nearer to the truth
        final float point = POINTS / 2f + (pixel - size / 2f) / mDensity / 160 * 500;
        return Math.round(Math.max(0, Math.min(POINTS, point)));
    }

    private int findPlace(int finger) {
        for (int i = 0; i < FINGERS; i++) {
            if (mPlaces[i] == finger) {
                return i;
            }
        }
        return -1;
    }

    private void sendFingers(MotionEvent event) {
        final int action = event.getActionMasked();
        final int actionFinger = event.getPointerId(event.getActionIndex());
        if (action == MotionEvent.ACTION_DOWN) {
            requestUnbufferedDispatch(event);
            Arrays.fill(mPlaces, -1);
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            final int free = findPlace(-1);
            if (free >= 0) {
                mPlaces[free] = actionFinger;
            }
        }
        final boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
        final byte[] report = new byte[FINGERS * 5 + 3];
        int count = 0;
        for (int i = 0; i < FINGERS; i++) {
            final int index = mPlaces[i] == -1 ? -1 : event.findPointerIndex(mPlaces[i]);
            if (index < 0) {
                mPlaces[i] = -1;
                continue;
            }
            // Its last place comes once more when a finger goes up
            final boolean gone = action == MotionEvent.ACTION_CANCEL || (up && mPlaces[i] == actionFinger);
            final int x = getPoint(event.getX(index), getWidth());
            final int y = getPoint(event.getY(index), getHeight());
            final int at = 5 * count++;
            report[at] = (byte) (i << 4 | (gone ? 1 : 3));
            report[at + 1] = (byte) x;
            report[at + 2] = (byte) (x >> 8);
            report[at + 3] = (byte) y;
            report[at + 4] = (byte) (y >> 8);
            System.arraycopy(report, at + 1, mLastPlaces, 4 * i, 4);
            if (gone) {
                mPlaces[i] = -1;
            }
        }
        if (count == 0) {
            return;
        }
        final long time = event.getEventTime() * 10;
        report[FINGERS * 5] = (byte) time;
        report[FINGERS * 5 + 1] = (byte) (time >> 8);
        report[FINGERS * 5 + 2] = (byte) count;
        mListener.onFingers(report);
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
        if (mPrecise) {
            sendFingers(event);
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mFingers = 1;
                mDistance = 0;
                mRestX = mRestY = mRestScrollX = mRestScrollY = mRestZoom = mSwipeX = mSwipeY = 0;
                mZooming = mScrolling = mSwiped = false;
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
                mSpread = getSpread(event);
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

    private static float getSpread(MotionEvent event) {
        return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
    }

    private void moveTwo(MotionEvent event, float x, float y) {
        final float spread = getSpread(event);
        if (!mZooming && !mScrolling) {
            mSwipeX += x;
            mSwipeY += y;
            if (Math.abs(spread - mSpread) > 3 * mSlop) {
                mZooming = true;
            } else if (Math.hypot(mSwipeX, mSwipeY) > mSlop) {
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
        mRestScrollX -= x / mDensity / 16;
        mRestScrollY += y / mDensity / 16;
        final int columns = (int) mRestScrollX;
        final int lines = (int) mRestScrollY;
        mRestScrollX -= columns;
        mRestScrollY -= lines;
        if (columns != 0 || lines != 0) {
            mListener.onScroll(columns, lines);
        }
    }

    /** Three fingers or more, as Windows does it. */
    private void swipe(float x, float y) {
        mSwipeX += x;
        mSwipeY += y;
        if (mSwiped || Math.hypot(mSwipeX, mSwipeY) < 48 * mDensity) {
            return;
        }
        mSwiped = true;
        if (Math.abs(mSwipeY) > Math.abs(mSwipeX)) {
            // Up: all the windows. Down: the desktop
            mListener.onShortcut(Keys.WIN_BIT, mSwipeY < 0 ? Keys.TAB : Keys.D);
        } else {
            // The next desktop comes from the side that the fingers leave
            mListener.onShortcut(Keys.WIN_BIT | Keys.CTRL_BIT, mSwipeX < 0 ? Keys.RIGHT : Keys.LEFT);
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
        if (mFingers > 2) {
            swipe(x, y);
            return;
        }
        if (event.getPointerCount() > 1) {
            moveTwo(event, x, y);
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
            button(LEFT, false);
            if (tap) {
                // A double tap
                button(LEFT, true);
                button(LEFT, false);
            }
            return;
        }
        if (!tap) {
            return;
        }
        if (mFingers == 1) {
            button(LEFT, true);
            mTapTime = time;
            postDelayed(mEndOfClick, TAP_TIME);
        } else {
            final int button = mFingers == 2 ? RIGHT : MIDDLE;
            button(button, true);
            button(button, false);
        }
    }
}
