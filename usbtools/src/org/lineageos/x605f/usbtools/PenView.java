/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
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
 * fingers scroll and zoom. Without, only the first one counts, or the one that moves when a hand may rest.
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
    private static final int HANDLE = 0xff8ab4f8;

    static final String[] SCREENS = {"16:9", "16:10", "21:9", "4:3"};
    private static final float[] SHAPES = {16 / 9f, 16 / 10f, 21 / 9f, 4 / 3f};
    /** After the last screen: the frame may have any shape. */
    static final int FREE = SCREENS.length;
    /** In percent of the room. A small one needs less of the arm. */
    static final int[] SIZES = {100, 80, 60, 40};
    private static final float SMALLEST = 0.15f;
    /** How near a finger must come to a corner, and how near the frame to an edge or to the middle, in dp. */
    private static final int REACH = 40;
    private static final int MAGNET = 10;
    private static final int NONE = -1;
    private static final int WHOLE = 4;

    /** Where the frame is, whatever the size of the view: it stays in its corner when the keyboard comes. */
    static final class Frame {
        /** Of the largest one that has this shape. The height only counts without a shape. */
        float width = 1;
        float height = 1;
        /** Of the room that the frame leaves: 0 is left or top, 1 is right or bottom. */
        float x = 0.5f;
        float y = 0.5f;
    }

    interface FrameListener {
        /** The finger that moved the frame is gone. */
        void onFrame(Frame frame);
    }

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mArea = new RectF();
    private final Listener mListener;
    private final TwoFingers mTwoFingers;
    private final float mDensity;
    private final int mSlop;
    private int mShape;
    private Frame mFrame = new Frame();
    /** Not null while the fingers move the frame and draw nothing. */
    private FrameListener mEditor;
    /** The corner that a finger holds: 0 to 3, bit 0 for right and bit 1 for bottom. Or WHOLE, or NONE. */
    private int mHeld = NONE;
    private float mHeldX;
    private float mHeldY;
    private boolean mGame;
    private boolean mMulti;
    private boolean mNoHand;
    /** Without a hand, bits of the fingers that cannot draw any more: they were there while another one drew. */
    private int mResting;
    /** In place of a finger, while a dot stays long enough for the PC to see it. */
    private static final int DOT = 32;
    private static final int DOT_TIME = 20;
    private final Runnable mEndDot = this::release;
    /** Where and when each finger came. */
    private final PointF[] mCame = new PointF[32];
    private final long[] mCameAt = new long[32];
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

    void setFrame(int shape, Frame frame) {
        mShape = shape;
        mFrame = frame;
        setArea();
    }

    /** The frame of now, in the measures that need no shape. */
    Frame getFreeFrame() {
        final Frame frame = new Frame();
        frame.width = mArea.width() / Math.max(1, getWidth() - 2 * getBorder());
        frame.height = mArea.height() / Math.max(1, getHeight() - 2 * getBorder());
        frame.x = mFrame.x;
        frame.y = mFrame.y;
        return frame;
    }

    /** Null to draw. Only while no finger is there. */
    void setEditor(FrameListener editor) {
        mEditor = editor;
        mHeld = NONE;
        invalidate();
    }

    /** Only while no finger is there. */
    void setGame(boolean on) {
        mGame = on;
    }

    /** Only while no finger is there. */
    void setMulti(boolean on) {
        mMulti = on;
    }

    /**
     * The panel says the same of a hand and of a stylus. But the hand rests while the stylus moves: only a finger that
     * moves draws, or one that touches for a short time. Instead of the two fingers.
     */
    void setNoHand(boolean on) {
        mNoHand = on;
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

    private float getBorder() {
        return 8 * mDensity;
    }

    private void setArea() {
        final float width = getWidth() - 2 * getBorder();
        final float height = getHeight() - 2 * getBorder();
        float w = width * mFrame.width;
        float h = height * mFrame.height;
        if (mShape != FREE) {
            // The same shape as the screen of the PC: a circle stays a circle
            w = Math.min(width, height * SHAPES[mShape]) * mFrame.width;
            h = w / SHAPES[mShape];
        }
        final float left = getBorder() + (width - w) * mFrame.x;
        final float top = getBorder() + (height - h) * mFrame.y;
        mArea.set(left, top, left + w, top + h);
        invalidate();
    }

    private static float limit(float value, float from, float to) {
        return Math.max(from, Math.min(to, value));
    }

    /** To an edge or to the middle of the room when it is near. */
    private float attract(float place, float room) {
        final float near = MAGNET * mDensity;
        return place < near ? 0 : place > room - near ? room : Math.abs(place - room / 2) < near ? room / 2 : place;
    }

    private void moveFrame(float x, float y) {
        final float roomX = getWidth() - 2 * getBorder() - mArea.width();
        final float roomY = getHeight() - 2 * getBorder() - mArea.height();
        // Without room there is no place to choose
        if (roomX >= 1) {
            mFrame.x = attract(limit(x - mHeldX - getBorder(), 0, roomX), roomX) / roomX;
        }
        if (roomY >= 1) {
            mFrame.y = attract(limit(y - mHeldY - getBorder(), 0, roomY), roomY) / roomY;
        }
        setArea();
    }

    /** The corner across does not move. */
    private void resizeFrame(float x, float y) {
        final float border = getBorder();
        final float width = getWidth() - 2 * border;
        final float height = getHeight() - 2 * border;
        final boolean right = (mHeld & 1) != 0;
        final boolean bottom = (mHeld & 2) != 0;
        final float fixedX = right ? mArea.left : mArea.right;
        final float fixedY = bottom ? mArea.top : mArea.bottom;
        final float roomX = right ? getWidth() - border - fixedX : fixedX - border;
        final float roomY = bottom ? getHeight() - border - fixedY : fixedY - border;
        float w = Math.min(Math.max((right ? 1 : -1) * (x - mHeldX - fixedX), width * SMALLEST), roomX);
        float h = Math.min(Math.max((bottom ? 1 : -1) * (y - mHeldY - fixedY), height * SMALLEST), roomY);
        if (mShape == FREE) {
            mFrame.width = w / width;
            mFrame.height = h / height;
        } else {
            final float shape = SHAPES[mShape];
            final float largest = Math.min(width, height * shape);
            w = Math.max(w, h * shape);
            w = Math.min(limit(w, largest * SMALLEST, largest), Math.min(roomX, roomY * shape));
            h = w / shape;
            mFrame.width = w / largest;
        }
        final float left = (right ? fixedX : fixedX - w) - border;
        final float top = (bottom ? fixedY : fixedY - h) - border;
        mFrame.x = width - w < 1 ? 0.5f : limit(left / (width - w), 0, 1);
        mFrame.y = height - h < 1 ? 0.5f : limit(top / (height - h), 0, 1);
        setArea();
    }

    private void holdFrame(float x, float y) {
        mHeld = NONE;
        double near = REACH * mDensity;
        for (int corner = 0; corner < WHOLE; corner++) {
            final float cornerX = (corner & 1) != 0 ? mArea.right : mArea.left;
            final float cornerY = (corner & 2) != 0 ? mArea.bottom : mArea.top;
            final double far = Math.hypot(x - cornerX, y - cornerY);
            if (far < near) {
                near = far;
                mHeld = corner;
                mHeldX = x - cornerX;
                mHeldY = y - cornerY;
            }
        }
        if (mHeld == NONE && mArea.contains(x, y)) {
            mHeld = WHOLE;
            mHeldX = x - mArea.left;
            mHeldY = y - mArea.top;
        }
    }

    /** Only the first finger counts. */
    private void onEdit(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            holdFrame(event.getX(), event.getY());
        } else if (action == MotionEvent.ACTION_MOVE && mHeld == WHOLE) {
            moveFrame(event.getX(), event.getY());
        } else if (action == MotionEvent.ACTION_MOVE && mHeld != NONE) {
            resizeFrame(event.getX(), event.getY());
        } else if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_POINTER_DOWN && mHeld != NONE) {
            mHeld = NONE;
            mEditor.onFrame(mFrame);
        }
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
        // A PC program draws straight lines between the places: it needs all of them. A game only needs the last one
        for (int i = 0; !first && !mGame && i < event.getHistorySize(); i++) {
            setPlace(event.getHistoricalX(index, i), event.getHistoricalY(index, i));
            sendTouch(event, index, false);
        }
        setPlace(event.getX(index), event.getY(index));
        sendTouch(event, index, first);
    }

    private void sendTouch(MotionEvent event, int index, boolean first) {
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
        start(event, index, event.getX(index), event.getY(index));
    }

    private void start(MotionEvent event, int index, float x, float y) {
        release();
        mFinger = event.getPointerId(index);
        mState = NEAR | (mRubber ? RUBBER : 0) | (mButton ? BUTTON : 0);
        setPlace(x, y);
        if (mGame) {
            mListener.onPlace(0, mX, mY);
        } else {
            send(mState, 0);
        }
        sendTouch(event, index, true);
    }

    /** The finger goes up. The end of a fast line may only come with this event. */
    private void finish(MotionEvent event, int index) {
        sendEnd(event, index);
        release();
    }

    private void sendEnd(MotionEvent event, int index) {
        final int x = mX;
        final int y = mY;
        setPlace(event.getX(index), event.getY(index));
        if (mX != x || mY != y) {
            // With the force of before: a finger that leaves has none
            if (mGame) {
                sendTouch(event, index, false);
            } else {
                send(mState | (mHover ? 0 : (mState & RUBBER) != 0 ? RUBS_OUT : DRAWS),
                        mHover ? 0 : Math.round(mPressure * MAX_PRESSURE));
            }
        }
    }

    /** The line starts where the finger came. The other ones can only draw after they left. */
    private void startWithoutHand(MotionEvent event, int index) {
        final int finger = event.getPointerId(index);
        mResting = event.getPointerIdBits() & ~(1 << finger);
        start(event, index, mCame[finger].x, mCame[finger].y);
    }

    private void onTouchWithoutHand(MotionEvent event) {
        final int index = event.getActionIndex();
        final int finger = event.getPointerId(index);
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (action == MotionEvent.ACTION_DOWN) {
                requestUnbufferedDispatch(event);
                release();
                mResting = 0;
            } else if (mFinger == DOT) {
                release();
            }
            mCame[finger] = new PointF(event.getX(index), event.getY(index));
            mCameAt[finger] = event.getEventTime();
            if (isStylus(event, index)) {
                startWithoutHand(event, index);
            } else if (mFinger != -1) {
                mResting |= 1 << finger;
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (mFinger == -1) {
                startMoved(event);
            } else if (mFinger != DOT) {
                draw(event, event.findPointerIndex(mFinger), false);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            if (mFinger == -1 && (mResting & 1 << finger) == 0
                    && event.getEventTime() - mCameAt[finger] < ViewConfiguration.getLongPressTimeout()) {
                startWithoutHand(event, index);
                sendEnd(event, index);
                mFinger = DOT;
                postDelayed(mEndDot, DOT_TIME);
            } else if (mFinger == finger) {
                finish(event, index);
            }
            mResting &= ~(1 << finger);
        } else {
            release();
        }
    }

    /** The finger that moved the most, if it is enough. */
    private void startMoved(MotionEvent event) {
        double most = mSlop;
        int mover = -1;
        for (int i = 0; i < event.getPointerCount(); i++) {
            final int finger = event.getPointerId(i);
            final double moved = Math.hypot(event.getX(i) - mCame[finger].x, event.getY(i) - mCame[finger].y);
            if (moved > most && (mResting & 1 << finger) == 0) {
                most = moved;
                mover = i;
            }
        }
        if (mover != -1) {
            startWithoutHand(event, mover);
            draw(event, mover, false);
        }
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
        removeCallbacks(mEndDot);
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
        if (mEditor != null) {
            onEdit(event);
            return true;
        }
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
        if (mNoHand) {
            onTouchWithoutHand(event);
            return;
        }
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
                    finish(event, index);
                    mOthers = mGame && mMulti ? MotionEvent.obtain(event) : null;
                }
                mTwo = false;
                return;
            case MotionEvent.ACTION_UP:
                startFirst();
                if (mFinger == event.getPointerId(index)) {
                    finish(event, index);
                } else {
                    release();
                }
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
        if (mInsideOnly || mEditor != null) {
            canvas.drawColor(0xff000000);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(BACKGROUND);
            canvas.drawRect(mArea, mPaint);
        }
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(2 * mDensity);
        mPaint.setColor(mEditor != null ? HANDLE : 0xff9aa0a6);
        canvas.drawRect(mArea, mPaint);
        if (mEditor != null) {
            mPaint.setStyle(Paint.Style.FILL);
            for (int corner = 0; corner < WHOLE; corner++) {
                canvas.drawCircle((corner & 1) != 0 ? mArea.right : mArea.left,
                        (corner & 2) != 0 ? mArea.bottom : mArea.top, 8 * mDensity, mPaint);
            }
        }
    }
}
