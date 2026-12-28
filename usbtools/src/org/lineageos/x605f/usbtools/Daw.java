/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Speaks to music software like the mixing consoles it knows: Mackie Control (MCU), or HUI for Pro Tools. The software
 * also speaks: it moves the faders, turns on the lights and writes the names of the tracks.
 */
final class Daw extends Remote.Midi {

    /** The 8 tracks, then the master of MCU. */
    static final int FADERS = 9;
    private static final int LCD = 56;

    private static final Map<String, Integer> MCU = new HashMap<>();
    /** Zone * 8 + port. */
    private static final Map<String, Integer> HUI = new HashMap<>();

    static {
        for (int i = 0; i < 8; i++) {
            final int track = i + 1;
            MCU.put("rec" + track, i);
            MCU.put("solo" + track, 0x08 + i);
            MCU.put("mute" + track, 0x10 + i);
            MCU.put("select" + track, 0x18 + i);
            MCU.put("push" + track, 0x20 + i);
            MCU.put("f" + track, 0x36 + i);
            HUI.put("select" + track, i * 8 + 1);
            HUI.put("mute" + track, i * 8 + 2);
            HUI.put("solo" + track, i * 8 + 3);
            HUI.put("auto" + track, i * 8 + 4);
            HUI.put("push" + track, i * 8 + 5);
            HUI.put("insert" + track, i * 8 + 6);
            HUI.put("rec" + track, i * 8 + 7);
        }
        final Object[] mcu = {"assign_track", 0x28, "assign_send", 0x29, "assign_pan", 0x2a, "assign_plugin", 0x2b,
                "assign_eq", 0x2c, "assign_instrument", 0x2d, "bank_left", 0x2e, "bank_right", 0x2f, "track_left", 0x30,
                "track_right", 0x31, "flip", 0x32, "global", 0x33, "shift", 0x46, "option", 0x47, "control", 0x48,
                "alt", 0x49, "read", 0x4a, "write", 0x4b, "trim", 0x4c, "touch", 0x4d, "latch", 0x4e, "save", 0x50,
                "undo", 0x51, "cancel", 0x52, "enter", 0x53, "marker", 0x54, "nudge", 0x55, "cycle", 0x56, "drop", 0x57,
                "replace", 0x58, "click", 0x59, "solo", 0x5a, "rewind", 0x5b, "forward", 0x5c, "stop", 0x5d,
                "play", 0x5e, "record", 0x5f, "up", 0x60, "down", 0x61, "left", 0x62, "right", 0x63, "zoom", 0x64,
                "scrub", 0x65};
        for (int i = 0; i < mcu.length; i += 2) {
            MCU.put((String) mcu[i], (Integer) mcu[i + 1]);
        }
        final Object[] hui = {"track_left", 80, "bank_left", 81, "track_right", 82, "bank_right", 83, "undo", 67,
                "save", 71, "rewind", 113, "forward", 114, "stop", 115, "play", 116, "record", 117, "cycle", 123};
        for (int i = 0; i < hui.length; i += 2) {
            HUI.put((String) hui[i], (Integer) hui[i + 1]);
        }
    }

    private final boolean mHui;
    private final Runnable mOnChanged;
    private final Map<Integer, String> mNames = new HashMap<>();
    private final Set<String> mLights = new HashSet<>();
    private final float[] mFaders = new float[FADERS];
    private final int[] mFaderHigh = new int[FADERS];
    private final float[] mRings = new float[8];
    private final int[] mMeters = new int[8];
    private final char[] mText = new char[2 * LCD];
    private final char[] mTime = new char[10];
    private int mZone;

    Daw(boolean hui, Output output, Runnable onChanged) {
        super(output);
        mHui = hui;
        mOnChanged = onChanged;
        for (Map.Entry<String, Integer> entry : (hui ? HUI : MCU).entrySet()) {
            mNames.put(entry.getValue(), entry.getKey());
        }
        Arrays.fill(mText, ' ');
        Arrays.fill(mTime, ' ');
    }

    /** The names for the choices of the user. */
    static List<String> getNames(boolean hui) {
        final List<String> names = new ArrayList<>(new TreeSet<>((hui ? HUI : MCU).keySet()));
        for (int i = 1; i <= FADERS; i++) {
            if (i < FADERS) {
                names.add("pan" + i);
                names.add("name" + i);
            }
            if (i < FADERS || !hui) {
                names.add("fader" + i);
            }
        }
        names.add("jog");
        names.add("time");
        return names;
    }

    private void sendHui(int number, boolean down) {
        send(0xb0, 0x0f, number / 8, 0xb0, 0x2f, (down ? 0x40 : 0) | number % 8);
    }

    @Override
    boolean knows(String action) {
        return action.startsWith("daw:");
    }

    /** The track of a name that ends with its number, from 0. The master is the ninth fader. */
    private static int getTrack(String action) {
        return action.charAt(action.length() - 1) - '1';
    }

    @Override
    void press(String action, boolean down) {
        final String value = Player.getValue(action);
        final String name = value.startsWith("pan") ? value.replace("pan", "push") : value;
        final Integer number = (mHui ? HUI : MCU).get(name);
        if (number == null) {
            return;
        }
        if (mHui) {
            sendHui(number, down);
        } else {
            send(0x90, number, down ? 0x7f : 0);
        }
    }

    @Override
    void touch(String action, boolean down) {
        final int track = getTrack(action);
        if (!action.startsWith("daw:fader") || track < 0 || track >= (mHui ? 8 : FADERS)) {
            return;
        }
        if (mHui) {
            sendHui(track * 8, down);
        } else {
            send(0x90, 0x68 + track, down ? 0x7f : 0);
        }
    }

    @Override
    void move(String action, float value) {
        final int track = getTrack(action);
        if (!action.startsWith("daw:fader") || track < 0 || track >= (mHui ? 8 : FADERS)) {
            return;
        }
        mFaders[track] = value;
        final int position = Math.round(value * 0x3fff);
        if (mHui) {
            send(0xb0, track, position >> 7, 0xb0, 0x20 + track, position & 0x7f);
        } else {
            send(0xe0 + track, position & 0x7f, position >> 7);
        }
    }

    @Override
    void turn(String action, int steps) {
        final int track = action.equals("daw:jog") ? 0 : getTrack(action) + 1;
        if (track < 0 || track > 8 || steps == 0) {
            return;
        }
        final int size = Math.min(Math.abs(steps), 0x3f);
        // The two consoles do not agree on the sign
        final int value = steps > 0 == mHui ? 0x40 | size : size;
        send(0xb0, track == 0 ? (mHui ? 0x0d : 0x3c) : (mHui ? 0x40 : 0x10) + track - 1, value);
    }

    @Override
    boolean isEndless(String action) {
        return !action.startsWith("daw:fader");
    }

    @Override
    int getLight(String action) {
        return mLights.contains(Player.getValue(action)) ? ON : OFF;
    }

    /** Less than 0 when the lights around a knob are off. */
    @Override
    float getValue(String action) {
        final int track = getTrack(action);
        if (action.startsWith("daw:fader")) {
            return track >= 0 && track < FADERS ? mFaders[track] : 0;
        }
        return track >= 0 && track < 8 ? mRings[track] : 0;
    }

    @Override
    float getMeter(String action) {
        final int track = getTrack(action);
        return track >= 0 && track < 8 ? mMeters[track] / 12f : 0;
    }

    @Override
    String getText(String action) {
        final int track = getTrack(action);
        if (action.startsWith("daw:name") && track >= 0 && track < 8) {
            return getLine(track, 0) + "\n" + getLine(track, 1);
        }
        return action.equals("daw:time") ? new String(mTime).trim() : null;
    }

    private String getLine(int track, int line) {
        return new String(mText, line * LCD + track * 7, 7).trim();
    }

    private void setLight(int number, boolean on) {
        final String name = mNames.get(number);
        if (name != null && (on ? mLights.add(name) : mLights.remove(name))) {
            mOnChanged.run();
        }
    }

    @Override
    void onMessage(int status, int first, int second) {
        if (mHui) {
            onHui(status, first, second);
        } else if (status == 0x90 || status == 0x80) {
            setLight(first, status == 0x90 && second != 0);
        } else if (status >= 0xe0 && status < 0xe0 + FADERS) {
            mFaders[status - 0xe0] = (second << 7 | first) / (float) 0x3fff;
            mOnChanged.run();
        } else if (status == 0xb0 && first >= 0x30 && first < 0x38) {
            final int place = second & 0x0f;
            mRings[first - 0x30] = place == 0 ? -1 : (Math.min(place, 11) - 1) / 10f;
            mOnChanged.run();
        } else if (status == 0xb0 && first >= 0x40 && first < 0x4a) {
            final int code = second & 0x3f;
            // From the right, in ASCII without its bit 6
            mTime[9 - (first - 0x40)] = (char) (code < 0x20 ? code + 0x40 : code);
            mOnChanged.run();
        } else if (status == 0xd0 && first >> 4 < 8) {
            mMeters[first >> 4] = Math.min(first & 0x0f, 12);
            mOnChanged.run();
        }
    }

    private void onHui(int status, int first, int second) {
        if (status == 0x90 && first == 0 && second == 0) {
            // Pro Tools asks every second whether the console is still there
            send(0x90, 0, 0x7f);
        } else if (status == 0xb0 && first == 0x0c) {
            mZone = second;
        } else if (status == 0xb0 && first == 0x2c) {
            setLight(mZone * 8 + (second & 7), (second & 0x40) != 0);
        } else if (status == 0xb0 && first < 8) {
            mFaderHigh[first] = second;
        } else if (status == 0xb0 && first >= 0x20 && first < 0x28) {
            mFaders[first - 0x20] = (mFaderHigh[first - 0x20] << 7 | second) / (float) 0x3fff;
            mOnChanged.run();
        } else if (status == 0xb0 && first >= 0x10 && first < 0x18) {
            final int place = second & 0x0f;
            mRings[first - 0x10] = place == 0 ? -1 : (Math.min(place, 11) - 1) / 10f;
            mOnChanged.run();
        } else if (status == 0xa0 && first < 8) {
            // The left half of the meter, 0 to 12
            if (second >> 4 == 0) {
                mMeters[first] = Math.min(second & 0x0f, 12);
                mOnChanged.run();
            }
        }
    }

    @Override
    void onSysex(byte[] data) {
        // 00 00 66: Mackie, then the console
        if (data.length < 5 || data[0] != 0 || data[1] != 0 || data[2] != 0x66) {
            return;
        }
        if (mHui) {
            if (data[3] == 5 && data[4] == 0 && data.length >= 11 && data[5] == 0x10 && data[6] < 8) {
                for (int i = 0; i < 4; i++) {
                    mText[data[6] * 7 + i] = getChar(data[7 + i]);
                }
                mOnChanged.run();
            }
            return;
        }
        if (data[3] != 0x14) {
            return;
        }
        if (data[4] == 0x12 && data.length > 6) {
            for (int i = 6; i < data.length && data[5] + i - 6 < mText.length; i++) {
                mText[data[5] + i - 6] = getChar(data[i]);
            }
            mOnChanged.run();
        } else if (data[4] == 0) {
            // Logic: who is there? A serial number, then a question whose answer we do not check
            send(0xf0, 0, 0, 0x66, 0x14, 1, 'X', '6', '0', '5', 'F', '0', '1', 1, 2, 3, 4, 0xf7);
        } else if (data[4] == 2) {
            send(0xf0, 0, 0, 0x66, 0x14, 3, 'X', '6', '0', '5', 'F', '0', '1', 0xf7);
        } else if (data[4] == 0x13) {
            send(0xf0, 0, 0, 0x66, 0x14, 0x14, 'V', '1', '.', '0', '0', 0xf7);
        }
    }

    private static char getChar(byte value) {
        return value < 0x20 || value == 0x7f ? ' ' : (char) value;
    }
}
