/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.preference.DialogPreference;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Choice between all the colours that the LED can show: the red LED is on or off, the green and the blue LED have
 * four levels.
 */
public class ColorPreference extends DialogPreference {

    private static final int[] ON_OFF = {0, 0xff};
    private static final int[] LEVELS = {0, 0x3f, 0x7f, 0xbf, 0xff};

    private final List<Integer> mColors = new ArrayList<>();
    private int mColumns = 1;
    private int mColor;

    public ColorPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setPositiveButtonText(null);
        setNegativeButtonText(android.R.string.cancel);
    }

    /** One row for each blue level, one column for each mix of red and green. */
    void setLeds(boolean red, boolean green, boolean blue) {
        final int[] none = {0};
        final int[] reds = red ? ON_OFF : none;
        final int[] greens = green ? LEVELS : none;
        final int[] blues = blue ? LEVELS : none;
        mColors.clear();
        for (int b : blues) {
            for (int r : reds) {
                for (int g : greens) {
                    mColors.add(r << 16 | g << 8 | b);
                }
            }
        }
        mColumns = reds.length * greens.length;
    }

    int getColor() {
        return mColor;
    }

    void setColor(int color) {
        mColor = color;
        setIcon(createCircle(color, false));
        setSummary(getName(color));
    }

    @Override
    protected View onCreateDialogView() {
        final int padding = getSize(16);
        final GridView grid = new GridView(getContext());
        grid.setNumColumns(mColumns);
        grid.setPadding(padding, padding, padding, 0);
        grid.setVerticalSpacing(getSize(8));
        grid.setAdapter(new ColorAdapter());
        grid.setOnItemClickListener((parent, view, position, id) -> {
            final int color = mColors.get(position);
            if (callChangeListener(color)) {
                setColor(color);
            }
            getDialog().dismiss();
        });
        return grid;
    }

    private int getSize(int dp) {
        return Math.round(dp * getContext().getResources().getDisplayMetrics().density);
    }

    /** The screen shows a weak LED too dark: only keep the proportions, and part of the level. */
    private static int toScreenColor(int color) {
        final int red = color >> 16 & 0xff;
        final int green = color >> 8 & 0xff;
        final int blue = color & 0xff;
        final int max = Math.max(red, Math.max(green, blue));
        if (max == 0) {
            return 0xff000000;
        }
        final int level = 0x60 + max * (0xff - 0x60) / 0xff;
        return 0xff000000 | red * level / max << 16 | green * level / max << 8 | blue * level / max;
    }

    private GradientDrawable createCircle(int color, boolean selected) {
        final GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(toScreenColor(color));
        circle.setStroke(getSize(selected ? 4 : 1), selected ? 0xff000000 : 0xff808080);
        circle.setSize(getSize(32), getSize(32));
        return circle;
    }

    /** For example "Red 100%, Green 50%". */
    private String getName(int color) {
        final int[] names = {R.string.red, R.string.green, R.string.blue};
        final NumberFormat percent = NumberFormat.getPercentInstance();
        final StringBuilder name = new StringBuilder();
        for (int i = 0; i < names.length; i++) {
            final int value = color >> 16 - 8 * i & 0xff;
            if (value == 0) {
                continue;
            }
            if (name.length() > 0) {
                name.append(", ");
            }
            // Four steps
            name.append(getContext().getString(names[i])).append(' ')
                    .append(percent.format(Math.round(value * 4 / 255f) / 4f));
        }
        return name.length() == 0 ? getContext().getString(R.string.led_mode_off) : name.toString();
    }

    private class ColorAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return mColors.size();
        }

        @Override
        public Object getItem(int position) {
            return mColors.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            // Black is the "off" mode
            return mColors.get(position) != 0;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final int color = mColors.get(position);
            final FrameLayout cell = new FrameLayout(getContext());
            cell.setLayoutParams(new AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT, getSize(48)));
            if (color != 0) {
                final View circle = new View(getContext());
                circle.setBackground(createCircle(color, color == mColor));
                cell.addView(circle, new FrameLayout.LayoutParams(getSize(36), getSize(36), Gravity.CENTER));
                cell.setContentDescription(getName(color));
            }
            return cell;
        }
    }
}
