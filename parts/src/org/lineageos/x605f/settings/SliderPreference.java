/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.preference.DialogPreference;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntFunction;

/** A number in a dialog with a slider. Each change applies at once, so that the user sees or feels it. */
class SliderPreference extends DialogPreference {

    private final int mMin;
    private final int mMax;
    private final int mStep;
    private final IntFunction<String> mFormat;
    private final Integer mDefault;
    private int mValue;
    private SeekBar mSlider;
    private TextView mText;

    /** Without a default value, the dialog has no button to come back to it. */
    SliderPreference(Context context, int min, int max, int step, Integer defaultValue, IntFunction<String> format) {
        super(context, null);
        mMin = min;
        mMax = max;
        mStep = step;
        mDefault = defaultValue;
        mFormat = format;
        setPersistent(false);
        setDialogLayoutResource(R.layout.slider_dialog);
        setPositiveButtonText(android.R.string.ok);
        setNegativeButtonText(null);
    }

    void setValue(int value) {
        mValue = value;
    }

    @Override
    protected void onPrepareDialogBuilder(AlertDialog.Builder builder) {
        super.onPrepareDialogBuilder(builder);
        if (mDefault != null) {
            builder.setNeutralButton(R.string.standard, (dialog, which) -> change(mDefault));
        }
    }

    @Override
    protected void onBindDialogView(View view) {
        super.onBindDialogView(view);
        mText = view.findViewById(R.id.value);
        mSlider = view.findViewById(R.id.slider);
        mSlider.setMax((mMax - mMin) / mStep);
        mSlider.setProgress(Math.round((float) (mValue - mMin) / mStep));
        mText.setText(mFormat.apply(mValue));
        mSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean mMoving;

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                mText.setText(mFormat.apply(getValue(progress)));
                // Keyboard and accessibility services do not start a movement
                if (fromUser && !mMoving) {
                    change(getValue(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                mMoving = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                mMoving = false;
                change(getValue(bar.getProgress()));
            }
        });
        view.findViewById(R.id.less).setOnClickListener(button -> move(-1));
        view.findViewById(R.id.more).setOnClickListener(button -> move(1));
    }

    private int getValue(int progress) {
        return mMin + progress * mStep;
    }

    private void move(int steps) {
        mSlider.setProgress(mSlider.getProgress() + steps);
        change(getValue(mSlider.getProgress()));
    }

    private void change(int value) {
        if (value != mValue && callChangeListener(value)) {
            mValue = value;
        }
    }

    @Override
    protected void onDialogClosed(boolean positiveResult) {
        super.onDialogClosed(positiveResult);
        mSlider = null;
        mText = null;
    }
}
