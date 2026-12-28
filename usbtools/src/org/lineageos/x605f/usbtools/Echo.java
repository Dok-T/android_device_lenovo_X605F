/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Notes and controllers in the two directions: the software sends back the note of a button to light it, and the
 * controller of a fader to move it. That is what most software with a "feedback" setting does.
 *
 * {@code apc}: the colors and the answer that Ableton Live expects when the user chooses the control surface APC mini.
 * {@code script}: our own scripts for FL Studio and Cubase, see usbtools/pc. The velocity is the color, and a text is
 * the exclusive message 7D 58 36, its number as in {@code text:3}, and the letters.
 */
final class Echo extends Remote.Midi {

    private static final int TEXTS = 64;
    /** Off, green, green that blinks, red, red that blinks, yellow, yellow that blinks. */
    private static final int[] APC = {OFF, 2, 2 | BLINK, 3, 3 | BLINK, 4, 4 | BLINK};

    private final boolean mApc;
    private final boolean mScript;
    private final Runnable mOnChanged;
    /** Status << 8 | number, for the notes and the controllers. */
    private final Map<Integer, Integer> mValues = new HashMap<>();
    private final String[] mTexts = new String[TEXTS];

    Echo(String protocol, Output output, Runnable onChanged) {
        super(output);
        mApc = protocol.equals(Profile.APC);
        mScript = protocol.equals(Profile.SCRIPT);
        mOnChanged = onChanged;
    }

    /** The first number of note:60/2 and its channel, or -1 when it is something else. */
    private static int getKey(String action) {
        final boolean note = action.startsWith("note:");
        if (!note && !action.startsWith("cc:")) {
            return -1;
        }
        final String value = Player.getValue(action);
        // A chord, a piano, a fixed value or several actions have no light of their own
        if (!value.matches("\\d+(/\\d+)?")) {
            return -1;
        }
        return (note ? 0x90 : 0xb0) << 8 | Player.getChannel(value) << 8 | Player.getNumber(value);
    }

    private static int getTextIndex(String action) {
        try {
            final int index = Integer.parseInt(Player.getValue(action));
            return index >= 0 && index < TEXTS ? index : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    boolean knows(String action) {
        return getKey(action) >= 0 || (action.startsWith("text:") && getTextIndex(action) >= 0);
    }

    @Override
    void move(String action, float value) {
        mValues.put(getKey(action), Math.round(value * 127));
    }

    @Override
    void press(String action, boolean down) {
        // Once the software lights a switch, the switch shows it at once and not after the answer
        if (action.startsWith("cc:")) {
            mValues.computeIfPresent(getKey(action), (key, old) -> down ? 127 : 0);
        }
    }

    @Override
    int getLight(String action) {
        final Integer value = mValues.get(getKey(action));
        if (value == null) {
            return mApc || mScript ? OFF : UNKNOWN;
        }
        if (mApc && action.startsWith("note:")) {
            return value < APC.length ? APC[value] : ON;
        }
        return value == 0 ? OFF : mScript && value < SurfaceView.COLORS.length ? value : ON;
    }

    @Override
    float getValue(String action) {
        final Integer value = mValues.get(getKey(action));
        return value == null ? UNKNOWN : value / 127f;
    }

    /** The levels are the controllers 32 above those of the faders. */
    @Override
    float getMeter(String action) {
        final Integer value = mScript && action.startsWith("cc:") ? mValues.get(getKey(action) + 32) : null;
        return value == null ? 0 : value / 127f;
    }

    @Override
    String getText(String action) {
        if (action.startsWith("text:")) {
            final String text = mTexts[getTextIndex(action)];
            return text == null ? "" : text;
        }
        return mApc || mScript ? "" : null;
    }

    @Override
    void start() {
        if (mScript) {
            send(0xf0, 0x7d, 0x58, 0x36, 0x7f, 1, 0xf7);
        }
    }

    @Override
    void onMessage(int status, int first, int second) {
        final int kind = status & 0xf0;
        if (kind == 0x80) {
            mValues.put((status | 0x10) << 8 | first, 0);
        } else if (kind == 0x90 || kind == 0xb0) {
            mValues.put(status << 8 | first, second);
        } else {
            return;
        }
        mOnChanged.run();
    }

    @Override
    void onSysex(byte[] data) {
        if (mApc && data.length == 4 && data[0] == 0x7e && data[2] == 6 && data[3] == 1) {
            // Live: who is there? The answer has a version and a serial number that it only writes in its log
            send(0xf0, 0x7e, data[1], 6, 2, 0x47, 0x28, 0, 0x19, 0, 1, 0, 0, 0, 0xf7);
        } else if (mScript && data.length >= 4 && data[0] == 0x7d && data[1] == 0x58 && data[2] == 0x36
                && data[3] < TEXTS) {
            mTexts[data[3]] = new String(data, 4, data.length - 4, StandardCharsets.US_ASCII).trim();
            mOnChanged.run();
        }
    }
}
