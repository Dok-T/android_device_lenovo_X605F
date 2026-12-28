/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

/**
 * One thing to touch on a screen of controls. Its place is in a grid of 64 x 40, so that it fits every orientation.
 * What it does is a text, see Player: {@code key:Ctrl+C}, {@code pad:A}, {@code cc:7/2}... With several of them
 * between bars, a button does one after the other, and a knob does the first to the left and the second to the right.
 */
final class Control {

    static final int COLUMNS = 64;
    static final int ROWS = 40;

    /** Down as long as a finger is on it. */
    static final String BUTTON = "button";
    /** Like a button, but a finger can slide from one to the next. */
    static final String FRET = "fret";
    /** Down until the next touch. */
    static final String TOGGLE = "toggle";
    /** The next of its actions at each touch. */
    static final String STEPS = "steps";
    static final String KNOB = "knob";
    static final String FADER = "fader";
    /** A fader that goes back to the middle. */
    static final String WHEEL = "wheel";
    static final String JOG = "jog";
    static final String STICK = "stick";
    static final String CROSS = "cross";
    static final String PIANO = "piano";
    /** Pads with the notes of a scale. */
    static final String SCALE = "scale";
    static final String XY = "xy";
    static final String TRACKPAD = "trackpad";
    /** Follows how the tablet is held. */
    static final String TILT = "tilt";
    /** Only shows a text of the music software. */
    static final String TEXT = "text";

    static final String[] TYPES = {BUTTON, TOGGLE, STEPS, KNOB, FADER, WHEEL, JOG, STICK, CROSS, PIANO, XY, TRACKPAD,
            TILT, FRET, TEXT, SCALE};

    String type = BUTTON;
    int x;
    int y;
    int width = 8;
    int height = 6;
    String label = "";
    /** Index in SurfaceView.COLORS. */
    int color;
    String action = "";

    // What the screen shows, never saved
    float value;
    float value2;
    int step;
    boolean down;

    static Control parse(String line) {
        final String[] part = line.split(";", 8);
        if (part.length != 8) {
            throw new IllegalArgumentException(line);
        }
        final Control control = new Control();
        control.type = part[0];
        control.x = Integer.parseInt(part[1]);
        control.y = Integer.parseInt(part[2]);
        control.width = Integer.parseInt(part[3]);
        control.height = Integer.parseInt(part[4]);
        control.color = Integer.parseInt(part[5]);
        control.label = part[6];
        control.action = part[7];
        control.limit();
        return control;
    }

    @Override
    public String toString() {
        return type + ";" + x + ";" + y + ";" + width + ";" + height + ";" + color + ";"
                + label.replace(';', ',').replace('\n', ' ') + ";" + action.replace('\n', ' ');
    }

    /** Never outside of the screen. */
    void limit() {
        width = Math.max(2, Math.min(COLUMNS, width));
        height = Math.max(2, Math.min(ROWS, height));
        x = Math.max(0, Math.min(COLUMNS - width, x));
        y = Math.max(0, Math.min(ROWS - height, y));
        if (color < 0 || color >= SurfaceView.COLORS.length) {
            color = 0;
        }
    }

    boolean isButton() {
        return type.equals(BUTTON) || type.equals(FRET) || type.equals(TOGGLE) || type.equals(STEPS);
    }

    /** The part of a text between bars that counts now. */
    static String pick(String text, int index) {
        final String[] part = split(text);
        return part[Math.min(index, part.length - 1)];
    }

    static String[] split(String text) {
        return text.split("\\|", -1);
    }
}
