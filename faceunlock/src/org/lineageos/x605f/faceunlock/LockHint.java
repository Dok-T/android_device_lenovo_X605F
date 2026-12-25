/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/** Says on the lock screen what the face unlock does. Android only shows that for its own face sensors. */
final class LockHint {

    /** Another app may open over the lock screen, for example an alarm: do not stay on it. */
    private static final long STAY = 10000;
    /** Over the text of the lock screen, under the keys of the code. */
    private static final int BOTTOM = 124;

    private final Context mContext;
    private final WindowManager mWindows;
    private final Runnable mAgain;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mHide = this::hide;

    private View mView;
    private ValueAnimator mPulse;

    /** @param again what to do when the user wants another check */
    LockHint(Context context, Runnable again) {
        mContext = context;
        mWindows = context.getSystemService(WindowManager.class);
        mAgain = again;
    }

    /** The camera looks for the face, until another call. */
    void showLooking() {
        show(R.string.hint_look, false);
        mHandler.removeCallbacks(mHide);
        mPulse = ObjectAnimator.ofFloat(mView.findViewById(R.id.icon), View.ALPHA, 1, 0.3f);
        mPulse.setDuration(700);
        mPulse.setRepeatCount(ValueAnimator.INFINITE);
        mPulse.setRepeatMode(ValueAnimator.REVERSE);
        mPulse.start();
    }

    void show(int text, boolean again) {
        final boolean first = mView == null;
        if (first) {
            mView = LayoutInflater.from(mContext).inflate(R.layout.lock_hint, null);
        }
        stopPulse();
        mView.<TextView>findViewById(R.id.text).setText(text);
        mView.findViewById(R.id.again).setVisibility(again ? View.VISIBLE : View.GONE);
        mView.setOnClickListener(again ? view -> mAgain.run() : null);
        mView.setClickable(again);
        if (first) {
            mWindows.addView(mView, getPlace(again));
        } else {
            mWindows.updateViewLayout(mView, getPlace(again));
        }
        mHandler.removeCallbacks(mHide);
        mHandler.postDelayed(mHide, STAY);
    }

    private WindowManager.LayoutParams getPlace(boolean touch) {
        final WindowManager.LayoutParams place = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | (touch ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                PixelFormat.TRANSLUCENT);
        place.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        place.y = Math.round(BOTTOM * mContext.getResources().getDisplayMetrics().density);
        place.windowAnimations = android.R.style.Animation_Toast;
        place.setTitle("X605FFaceHint");
        return place;
    }

    void hide() {
        mHandler.removeCallbacks(mHide);
        stopPulse();
        if (mView != null) {
            mWindows.removeView(mView);
            mView = null;
        }
    }

    private void stopPulse() {
        if (mPulse != null) {
            mPulse.cancel();
            mPulse = null;
            mView.findViewById(R.id.icon).setAlpha(1);
        }
    }
}
