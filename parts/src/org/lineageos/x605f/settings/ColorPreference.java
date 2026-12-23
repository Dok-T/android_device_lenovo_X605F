/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.preference.DialogPreference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.text.NumberFormat;

/**
 * Mixes a colour that the LED can show, with one slider for each LED. With an older kernel, the green and the blue one
 * only have four levels, and the red one is only on or off. The LED shows the mix while the dialog is open.
 */
public class ColorPreference extends DialogPreference {

    private static final int LEVEL_MAX = 0xff;
    private static final int[] NAMES = {R.string.red, R.string.green, R.string.blue};
    private static final int[] SLIDERS = {R.id.red, R.id.green, R.id.blue};
    private static final int[] VALUES = {R.id.red_value, R.id.green_value, R.id.blue_value};
    private static final int[] ROWS = {R.id.red_row, R.id.green_row, R.id.blue_row};
    /** Steps of each LED above zero. */
    private static final int[] STEPS = {isDimmable("red") ? 20 : 1, isDimmable("green") ? 20 : 4,
            isDimmable("blue") ? 20 : 4};
    private static final int[] PALETTE = {0xff0000, 0xff3f00, 0xff7f00, 0xffff00, 0x00ff00, 0x00ff7f, 0x00ffff, 0x007fff,
            0x0000ff, 0xff00ff, 0xff007f, 0xffffff};

    private final boolean[] mPresent = {true, true, true};
    private final int[] mLevels = new int[3];
    private int mColor;
    private View mView;

    public ColorPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setDialogLayoutResource(R.layout.color_dialog);
        setPositiveButtonText(android.R.string.ok);
        setNegativeButtonText(android.R.string.cancel);
        final String[] leds = {"red", "green", "blue"};
        for (int i = 0; i < leds.length; i++) {
            mPresent[i] = KernelFile.exists("/sys/class/leds/" + leds[i]);
        }
    }

    static boolean isRedDimmable() {
        return isDimmable("red");
    }

    private static boolean isDimmable(String led) {
        return KernelFile.exists("/sys/class/leds/" + led + "/dim_levels");
    }

    int getColor() {
        return mColor;
    }

    void setColor(int color) {
        mColor = color & Light.RGB;
        setIcon(createCircle(mColor));
        setSummary(getName(getContext(), mColor));
    }

    @Override
    protected void onBindDialogView(View view) {
        super.onBindDialogView(view);
        mView = view;
        for (int i = 0; i < SLIDERS.length; i++) {
            final int led = i;
            view.findViewById(ROWS[i]).setVisibility(mPresent[i] ? View.VISIBLE : View.GONE);
            final SeekBar slider = view.findViewById(SLIDERS[i]);
            slider.setMax(STEPS[i]);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (fromUser) {
                        mLevels[led] = progress;
                        showMix();
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                }
            });
        }
        addPalette(view.findViewById(R.id.palette));
        view.findViewById(R.id.note).setVisibility(isRedDimmable() ? View.GONE : View.VISIBLE);
        select(mColor);
    }

    private void addPalette(LinearLayout palette) {
        for (int color : PALETTE) {
            boolean possible = true;
            for (int i = 0; i < mPresent.length; i++) {
                possible &= mPresent[i] || getChannel(color, i) == 0;
            }
            if (!possible) {
                continue;
            }
            final View circle = new View(getContext());
            circle.setBackground(createCircle(color));
            circle.setContentDescription(getName(getContext(), color));
            circle.setOnClickListener(clicked -> select(color));
            // Large enough for a finger
            final LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(getSize(36), getSize(36));
            size.setMargins(getSize(6), getSize(6), getSize(6), getSize(6));
            palette.addView(circle, size);
        }
    }

    private void select(int color) {
        for (int i = 0; i < mLevels.length; i++) {
            mLevels[i] = mPresent[i] ? toLevel(color, i) : 0;
            this.<SeekBar>findInDialog(SLIDERS[i]).setProgress(mLevels[i]);
        }
        showMix();
    }

    private <T extends View> T findInDialog(int id) {
        return mView.findViewById(id);
    }

    private int getMix() {
        int color = 0;
        for (int i = 0; i < mLevels.length; i++) {
            color |= mLevels[i] * LEVEL_MAX / STEPS[i] << 16 - 8 * i;
        }
        return color;
    }

    private void showMix() {
        final int color = getMix();
        findInDialog(R.id.circle).setBackground(createCircle(color));
        this.<TextView>findInDialog(R.id.name).setText(getName(getContext(), color));
        for (int i = 0; i < mLevels.length; i++) {
            this.<TextView>findInDialog(VALUES[i]).setText(
                    NumberFormat.getPercentInstance().format((float) mLevels[i] / STEPS[i]));
            this.<SeekBar>findInDialog(SLIDERS[i]).setProgressTintList(ColorStateList.valueOf(
                    toScreenColor(LEVEL_MAX << 16 - 8 * i)));
        }
        final Light light = new Light();
        light.color = color;
        light.effect = Light.Effect.STEADY;
        light.startPreview();
    }

    @Override
    protected void onDialogClosed(boolean positiveResult) {
        super.onDialogClosed(positiveResult);
        mView = null;
        final int color = getMix();
        if (positiveResult && callChangeListener(color)) {
            setColor(color);
        }
    }

    @Override
    public void onDismiss(DialogInterface dialog) {
        // First, because the screen can start its own preview of the new colour
        Light.stopPreview();
        super.onDismiss(dialog);
    }

    private static int getChannel(int color, int led) {
        return color >> 16 - 8 * led & LEVEL_MAX;
    }

    private static int toLevel(int color, int led) {
        return Math.round((float) getChannel(color, led) * STEPS[led] / LEVEL_MAX);
    }

    private int getSize(int dp) {
        return Math.round(dp * getContext().getResources().getDisplayMetrics().density);
    }

    /** The screen shows a weak LED too dark: only keep the proportions, and part of the level. */
    private static int toScreenColor(int color) {
        final int max = Math.max(getChannel(color, 0), Math.max(getChannel(color, 1), getChannel(color, 2)));
        if (max == 0) {
            return 0xff000000;
        }
        final int level = 0x60 + max * (LEVEL_MAX - 0x60) / LEVEL_MAX;
        int result = 0xff;
        for (int i = 0; i < NAMES.length; i++) {
            result = result << 8 | getChannel(color, i) * level / max;
        }
        return result;
    }

    private GradientDrawable createCircle(int color) {
        final GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(toScreenColor(color));
        circle.setStroke(getSize(1), 0xff808080);
        circle.setSize(getSize(32), getSize(32));
        return circle;
    }

    /** For example "Red 100%, Green 50%". */
    static String getName(Context context, int color) {
        final NumberFormat percent = NumberFormat.getPercentInstance();
        final StringBuilder name = new StringBuilder();
        for (int i = 0; i < NAMES.length; i++) {
            final int level = toLevel(color, i);
            if (level > 0) {
                name.append(name.length() == 0 ? "" : ", ").append(context.getString(NAMES[i])).append(' ')
                        .append(percent.format((float) level / STEPS[i]));
            }
        }
        return name.length() == 0 ? context.getString(R.string.off) : name.toString();
    }
}
