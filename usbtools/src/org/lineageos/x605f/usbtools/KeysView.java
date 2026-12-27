/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/** The keyboard on the screen, for several fingers. */
final class KeysView extends View {

    interface Listener {
        void onKeys(byte[] report);
    }

    static final int COLUMNS = 16;
    static final int ROWS = 6;
    private static final float ROW_WIDTH = COLUMNS;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mArea = new RectF();
    private final List<List<Keys.Key>> mRows;
    private final Listener mListener;
    private final KeyState mState = new KeyState();
    private final SparseArray<Keys.Key> mFingers = new SparseArray<>();
    private final float mGap;
    private int mLights;

    KeysView(Context context, String layout, Listener listener) {
        super(context);
        mRows = Keys.getRows(layout);
        mListener = listener;
        mGap = 2 * getResources().getDisplayMetrics().density;
    }

    void setLights(int lights) {
        mLights = lights;
        invalidate();
    }

    void releaseAll() {
        mFingers.clear();
        mState.clear();
        send();
    }

    /** What the PC must see now. */
    byte[] getReport() {
        return mState.getReport();
    }

    private void send() {
        mListener.onKeys(mState.getReport());
        invalidate();
    }

    private Keys.Key find(float x, float y) {
        final int number = (int) (y * mRows.size() / getHeight());
        final List<Keys.Key> row = mRows.get(Math.max(0, Math.min(number, mRows.size() - 1)));
        float right = 0;
        for (Keys.Key key : row) {
            right += key.width * getWidth() / ROW_WIDTH;
            if (x < right) {
                return key;
            }
        }
        return row.get(row.size() - 1);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int index = event.getActionIndex();
        final int finger = event.getPointerId(index);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                final Keys.Key down = find(event.getX(index), event.getY(index));
                mFingers.put(finger, down);
                mState.press(down.code);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                send();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                final Keys.Key up = mFingers.get(finger);
                mFingers.remove(finger);
                if (up != null) {
                    mState.release(up.code);
                    send();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float height = (float) getHeight() / mRows.size();
        for (int i = 0; i < mRows.size(); i++) {
            float left = 0;
            for (Keys.Key key : mRows.get(i)) {
                final float width = key.width * getWidth() / ROW_WIDTH;
                mArea.set(left + mGap, i * height + mGap, left + width - mGap, (i + 1) * height - mGap);
                draw(canvas, key);
                left += width;
            }
        }
    }

    private void draw(Canvas canvas, Keys.Key key) {
        final boolean light = key.code == Keys.CAPS_LOCK && (mLights & 2) != 0;
        mPaint.setColor(mState.isDown(key.code) || light ? 0xff1a73e8 : key.isCharacter() ? 0xff3c4043 : 0xff2a2d30);
        canvas.drawRoundRect(mArea, 3 * mGap, 3 * mGap, mPaint);
        mPaint.setColor(0xffffffff);
        mPaint.setTextAlign(Paint.Align.CENTER);
        // In a narrow and high key, the words must stay inside
        final float size = Math.min(mArea.height(), 1.3f * getWidth() / ROW_WIDTH);
        if (!key.isCharacter()) {
            mPaint.setTextSize(size * 0.26f);
            canvas.drawText(key.label, mArea.centerX(), mArea.centerY() + size * 0.1f, mPaint);
            return;
        }
        final boolean letter = Character.isLetter(key.label.charAt(0)) && Character.isUpperCase(key.label.charAt(0));
        if (key.label.length() == 1 || letter) {
            mPaint.setTextSize(size * 0.38f);
            canvas.drawText(key.label, 0, 1, mArea.centerX(), mArea.centerY() + size * 0.13f, mPaint);
            if (key.label.length() > 1) {
                mPaint.setTextSize(size * 0.24f);
                canvas.drawText(key.label, 1, 2, mArea.right - 4 * mGap, mArea.bottom - 3 * mGap, mPaint);
            }
            return;
        }
        // Like on a real key: shift at the top, the key alone at the bottom, Alt Gr on the right
        mPaint.setTextSize(size * 0.30f);
        final float side = Math.min(mArea.width(), size) * 0.2f;
        canvas.drawText(key.label, 1, 2, mArea.centerX() - side, mArea.centerY() - size * 0.08f, mPaint);
        canvas.drawText(key.label, 0, 1, mArea.centerX() - side, mArea.bottom - size * 0.14f, mPaint);
        if (key.label.length() > 2) {
            mPaint.setColor(0xff9aa0a6);
            canvas.drawText(key.label, 2, 3, mArea.centerX() + side, mArea.bottom - size * 0.14f, mPaint);
        }
    }
}
