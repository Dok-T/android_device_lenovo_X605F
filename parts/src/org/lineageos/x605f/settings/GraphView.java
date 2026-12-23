/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.IntFunction;

/** Line of the last minute, the newest value on the right. A finger on it shows an older value. */
public class GraphView extends View {

    private static final int AREA_ALPHA = 26;
    private static final int GRID_ALPHA = 30;
    private static final int NONE = -1;

    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArea = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGrid = new Paint();
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float mDensity;

    private Sensors.History mHistory = new Sensors.History();
    private int mMin;
    private int mMax = 100;
    private IntFunction<String> mFormat = String::valueOf;
    private float mTouchX = NONE;

    public GraphView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDensity = getResources().getDisplayMetrics().density;
        final int accent = getThemeColor(android.R.attr.colorAccent);
        final int text = getThemeColor(android.R.attr.textColorPrimary);
        mLine.setColor(accent);
        mLine.setStyle(Paint.Style.STROKE);
        mLine.setStrokeWidth(2 * mDensity);
        mLine.setStrokeJoin(Paint.Join.ROUND);
        mLine.setStrokeCap(Paint.Cap.ROUND);
        mArea.setColor(accent);
        mArea.setAlpha(AREA_ALPHA);
        mGrid.setColor(text);
        mGrid.setAlpha(GRID_ALPHA);
        mGrid.setStrokeWidth(mDensity);
        mText.setColor(text);
        mText.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
    }

    private int getThemeColor(int attribute) {
        final TypedArray values = getContext().obtainStyledAttributes(new int[] {attribute});
        try {
            return values.getColor(0, 0xff808080);
        } finally {
            values.recycle();
        }
    }

    void setScale(int min, int max, IntFunction<String> format) {
        mMin = min;
        mMax = max;
        mFormat = format;
    }

    void setHistory(Sensors.History history) {
        mHistory = history;
        invalidate();
    }

    private float getX(int index) {
        final float margin = 5 * mDensity;
        final int age = mHistory.size() - 1 - index;
        return getWidth() - margin - age * (getWidth() - 2 * margin) / (Sensors.History.SIZE - 1);
    }

    private float getY(int value) {
        final float margin = 5 * mDensity;
        final float part = Math.max(0f, Math.min(1f, (float) (value - mMin) / (mMax - mMin)));
        return getHeight() - margin - part * (getHeight() - 2 * margin);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (int value : new int[] {mMin, (mMin + mMax) / 2, mMax}) {
            canvas.drawLine(0, getY(value), getWidth(), getY(value), mGrid);
        }
        final int size = mHistory.size();
        if (size == 0) {
            return;
        }
        final int last = size - 1;
        mPath.rewind();
        mPath.moveTo(getX(0), getY(mHistory.get(0)));
        for (int i = 1; i < size; i++) {
            mPath.lineTo(getX(i), getY(mHistory.get(i)));
        }
        canvas.drawPath(mPath, mLine);
        mPath.lineTo(getX(last), getY(mMin));
        mPath.lineTo(getX(0), getY(mMin));
        mPath.close();
        canvas.drawPath(mPath, mArea);

        mLine.setStyle(Paint.Style.FILL);
        canvas.drawCircle(getX(last), getY(mHistory.get(last)), 4 * mDensity, mLine);
        mLine.setStyle(Paint.Style.STROKE);
        drawTouched(canvas);
    }

    private void drawTouched(Canvas canvas) {
        if (mTouchX == NONE) {
            return;
        }
        int nearest = 0;
        for (int i = 1; i < mHistory.size(); i++) {
            if (Math.abs(getX(i) - mTouchX) < Math.abs(getX(nearest) - mTouchX)) {
                nearest = i;
            }
        }
        final float x = getX(nearest);
        mGrid.setAlpha(AREA_ALPHA * 5);
        canvas.drawLine(x, 0, x, getHeight(), mGrid);
        mGrid.setAlpha(GRID_ALPHA);
        final String text = mFormat.apply(mHistory.get(nearest)) + ", −" + (mHistory.size() - 1 - nearest) + "\u00a0s";
        final float width = mText.measureText(text);
        final float gap = 6 * mDensity;
        final float textX = x + gap + width > getWidth() ? x - gap - width : x + gap;
        canvas.drawText(text, textX, mText.getTextSize(), mText);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                mTouchX = event.getX();
                break;
            default:
                mTouchX = NONE;
                break;
        }
        invalidate();
        return true;
    }
}
