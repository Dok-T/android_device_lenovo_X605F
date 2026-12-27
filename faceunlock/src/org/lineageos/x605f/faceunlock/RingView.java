/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/** Shows its child in a circle, with the progress around it. */
public class RingView extends FrameLayout {

    private static final float STROKE_DP = 6;
    private static final int TRACK_ALPHA = 60;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mStroke;
    private float mProgress;

    public RingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mStroke = STROKE_DP * getResources().getDisplayMetrics().density;
        final TypedArray colors = context.obtainStyledAttributes(new int[] {android.R.attr.colorAccent});
        mPaint.setColor(colors.getColor(0, 0xff167c80));
        colors.recycle();
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(mStroke);
        mPaint.setStrokeCap(Paint.Cap.ROUND);
        final int padding = Math.round(mStroke * 2);
        setPadding(padding, padding, padding, padding);
        setWillNotDraw(false);
    }

    void setProgress(float progress) {
        mProgress = progress;
        invalidate();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        final View child = getChildAt(0);
        child.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        child.setClipToOutline(true);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        final int width = MeasureSpec.getSize(widthSpec);
        final int height = MeasureSpec.getSize(heightSpec);
        final int side = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? width : Math.min(width, height);
        final int spec = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
        super.onMeasure(spec, spec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final float edge = mStroke / 2;
        mPaint.setAlpha(TRACK_ALPHA);
        canvas.drawOval(edge, edge, getWidth() - edge, getHeight() - edge, mPaint);
        if (mProgress > 0) {
            mPaint.setAlpha(255);
            canvas.drawArc(edge, edge, getWidth() - edge, getHeight() - edge, -90, 360 * mProgress, false, mPaint);
        }
    }
}
