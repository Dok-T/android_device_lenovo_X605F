/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Does what the controls of the screen say, with these actions:
 * <pre>
 * key:Ctrl+Shift+Z      a key of the keyboard. A letter is the one of the layout of the PC. Mod is Cmd on a Mac
 * pos:1a                a key by its place (USB number), for the games that want WASD in every country
 * mouse:left            left, right, middle, back, forward, wheel (for a knob), move (for a stick)
 * pad:A                 a button of a gamepad; lx, ly, rx, ry, lt, rt, left, right (stick), whammy and star of a
 *                       guitar. A minus sign turns a tilt round: -star
 * note:60,64,67/2       notes, on the channel 2
 * cc:7/2=100            a controller, with this value for a button
 * bend, program:5       other MIDI messages
 * octave:1              moves the notes up or down
 * daw:play              a button of a mixing console; fader1, pan1, jog
 * </pre>
 */
final class Player {

    interface Output {
        void onKeys(byte[] report);

        void onMouse(int buttons, int x, int y, int wheel);

        void onPad(byte[] state);

        void onMidiOut(byte[] data);
    }

    private static final Map<String, Integer> KEYS = new HashMap<>();
    /** Bits of the two bytes of buttons, little endian. */
    private static final Map<String, Integer> PAD = new HashMap<>();
    private static final String[] MOUSE = {"left", "right", "middle", "back", "forward"};
    static final String[] MODIFIERS = {"Mod", "Ctrl", "Shift", "Alt", "Win"};

    static {
        final Object[] keys = {"Enter", 0x28, "Esc", 0x29, "Backspace", 0x2a, "Tab", 0x2b, "Space", 0x2c, "Caps", 0x39,
                "Print", 0x46, "Insert", 0x49, "Home", 0x4a, "PageUp", 0x4b, "Delete", 0x4c, "End", 0x4d,
                "PageDown", 0x4e, "Right", 0x4f, "Left", 0x50, "Down", 0x51, "Up", 0x52, "Menu", 0x65,
                "Num/", 0x54, "Num*", 0x55, "Num-", 0x56, "NumPlus", 0x57, "NumEnter", 0x58, "Num0", 0x62, "Num.", 0x63};
        for (int i = 0; i < keys.length; i += 2) {
            KEYS.put((String) keys[i], (Integer) keys[i + 1]);
        }
        for (int i = 1; i <= 24; i++) {
            KEYS.put("F" + i, i <= 12 ? 0x39 + i : 0x67 + i - 12);
        }
        for (int i = 1; i <= 9; i++) {
            KEYS.put("Num" + i, 0x58 + i);
        }
        final String[] pad = {"UP", "DOWN", "LEFT", "RIGHT", "START", "BACK", "L3", "R3", "LB", "RB", "GUIDE", null,
                "A", "B", "X", "Y"};
        for (int i = 0; i < pad.length; i++) {
            if (pad[i] != null) {
                PAD.put(pad[i], 1 << i);
            }
        }
    }

    private final Output mOutput;
    private final String mLayout;
    private final boolean mMac;
    /** Only with a console, or null. */
    private final Daw mDaw;
    /** True when the game knows the tilt of a guitar. Otherwise it is also the button Back. */
    private boolean mXbox;
    /** The whammy bar of a guitar is not in the middle when nobody touches it. */
    private int mRest;

    /** Two controls can hold the same key. */
    private final List<Integer> mKeys = new ArrayList<>();
    private final List<Integer> mModifiers = new ArrayList<>();
    private final List<Integer> mMouse = new ArrayList<>();
    private final List<Integer> mPad = new ArrayList<>();
    private final Map<String, int[]> mNotes = new HashMap<>();
    private final int[] mAxes = new int[6];
    private byte[] mLastKeys = new byte[8];
    private byte[] mLastPad = new byte[12];
    private float mMouseX;
    private float mMouseY;
    private int mOctave;
    private boolean mStar;

    Player(Output output, String layout, boolean mac, Daw daw) {
        mOutput = output;
        mLayout = layout;
        mMac = mac;
        mDaw = daw;
    }

    void setXbox(boolean xbox) {
        mXbox = xbox;
    }

    void setGuitar(boolean guitar) {
        mRest = guitar ? -0x8000 : 0;
        mAxes[2] = mRest;
        sendPad();
    }

    static List<String> getKeyNames() {
        final List<String> names = new ArrayList<>(KEYS.keySet());
        names.sort((a, b) -> KEYS.get(a) - KEYS.get(b));
        return names;
    }

    static String[] getPadNames() {
        return new String[] {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "UP", "DOWN", "LEFT", "RIGHT", "BACK", "START",
                "GUIDE", "L3", "R3"};
    }

    static String getKind(String action) {
        final int colon = action.indexOf(':');
        return colon < 0 ? action : action.substring(0, colon);
    }

    static String getValue(String action) {
        final int colon = action.indexOf(':');
        return colon < 0 ? "" : action.substring(colon + 1);
    }

    /** What a control without a label shows. */
    static String getLabel(String action, String layout, boolean mac) {
        final String value = getValue(action);
        switch (getKind(action)) {
            case "pos":
                final int code = parse(value, 16, 0);
                for (List<Keys.Key> row : Keys.getRows(layout)) {
                    for (Keys.Key key : row) {
                        if (key.code == code) {
                            return key.isCharacter() ? key.label.substring(0, 1) : key.label;
                        }
                    }
                }
                return value;
            case "key":
                return value.replace("Mod", mac ? "\u2318" : "Ctrl").replace("+", " ").trim();
            default:
                return value.isEmpty() ? action : value;
        }
    }

    private static int parse(String text, int radix, int other) {
        try {
            return Integer.parseInt(text.trim(), radix);
        } catch (NumberFormatException e) {
            return other;
        }
    }

    /** The key, with the modifiers in the bits from 8: Ctrl, Shift, Alt, Win, then the right side. Or -1. */
    int find(String text) {
        int modifiers = 0;
        String name = text;
        for (int plus = name.indexOf('+'); plus > 0 && plus < name.length() - 1; plus = name.indexOf('+')) {
            final int bit = getModifier(name.substring(0, plus));
            if (bit == 0) {
                return -1;
            }
            modifiers |= bit;
            name = name.substring(plus + 1);
        }
        final int alone = getModifier(name);
        if (alone != 0) {
            return (modifiers | alone) << 8;
        }
        final Integer code = KEYS.get(name);
        if (code != null) {
            return modifiers << 8 | code;
        }
        for (int level = 0; level < 3 && name.length() == 1; level++) {
            for (List<Keys.Key> row : Keys.getRows(mLayout)) {
                for (Keys.Key key : row) {
                    if (!key.isCharacter()) {
                        continue;
                    }
                    // A letter has no label for Shift: the second sign is the one with Alt Gr
                    final boolean letter = Character.isLetter(key.label.charAt(0)) && key.label.length() < 3
                            && Character.isUpperCase(key.label.charAt(0));
                    final int place = level == 2 && letter ? 1 : level;
                    if ((level != 1 || !letter) && place < key.label.length()
                            && key.label.substring(place, place + 1).equalsIgnoreCase(name)) {
                        return (modifiers | (level == 1 ? 2 : level == 2 ? 0x40 : 0)) << 8 | key.code;
                    }
                }
            }
        }
        return -1;
    }

    private int getModifier(String name) {
        switch (name) {
            case "Mod":
                return mMac ? 8 : 1;
            case "Ctrl":
                return 1;
            case "Shift":
                return 2;
            case "Alt":
                return 4;
            case "Win":
            case "Cmd":
                return 8;
            case "AltGr":
                return 0x40;
            default:
                return 0;
        }
    }

    private static void hold(List<Integer> list, int value, boolean down) {
        if (down) {
            list.add(value);
        } else {
            list.remove((Integer) value);
        }
    }

    private static int join(List<Integer> list) {
        int all = 0;
        for (int value : list) {
            all |= value;
        }
        return all;
    }

    private void pressKey(int key, boolean down) {
        if (key < 0) {
            return;
        }
        final int code = key & 0xff;
        // The modifiers go down before the key and up after it: some programs look at each report
        if (down && key >> 8 != 0) {
            hold(mModifiers, key >> 8, true);
            sendKeys();
        }
        if (code != 0) {
            hold(mKeys, code, down);
            sendKeys();
        }
        if (!down && key >> 8 != 0) {
            hold(mModifiers, key >> 8, false);
            sendKeys();
        }
    }

    private void sendKeys() {
        final byte[] report = new byte[8];
        report[0] = (byte) join(mModifiers);
        int count = 0;
        // The newest six: that is what a finger expects
        for (int i = mKeys.size() - 1; i >= 0 && count < 6; i--) {
            final byte code = (byte) (int) mKeys.get(i);
            boolean known = false;
            for (int j = 0; j < count; j++) {
                known |= report[2 + j] == code;
            }
            if (!known) {
                report[2 + count++] = code;
            }
        }
        if (!Arrays.equals(report, mLastKeys)) {
            mLastKeys = report;
            mOutput.onKeys(report.clone());
        }
    }

    private void sendPad() {
        final int buttons = join(mPad) | (mStar && !mXbox ? PAD.get("BACK") : 0);
        final byte[] state = new byte[12];
        state[0] = (byte) buttons;
        state[1] = (byte) (buttons >> 8);
        state[2] = (byte) mAxes[4];
        state[3] = (byte) mAxes[5];
        for (int i = 0; i < 4; i++) {
            state[4 + 2 * i] = (byte) mAxes[i];
            state[5 + 2 * i] = (byte) (mAxes[i] >> 8);
        }
        if (!Arrays.equals(state, mLastPad)) {
            mLastPad = state;
            mOutput.onPad(state.clone());
        }
    }

    /** The channel after a slash, 0 to 15. */
    private static int getChannel(String value) {
        final int slash = value.indexOf('/');
        return slash < 0 ? 0 : Math.max(0, Math.min(15, parse(value.substring(slash + 1).split("=")[0], 10, 1) - 1));
    }

    private static int getNumber(String value) {
        return Math.max(0, Math.min(127, parse(value.split("[/=]")[0], 10, 0)));
    }

    private void sendMidi(int status, int first, int second) {
        mOutput.onMidiOut(new byte[] {(byte) status, (byte) first, (byte) second});
    }

    private void pressNotes(String value, boolean down, int velocity) {
        final int channel = getChannel(value);
        if (!down) {
            // The notes that went down, even after a change of octave
            final int[] notes = mNotes.remove(value);
            for (int i = 0; notes != null && i < notes.length; i++) {
                sendMidi(0x80 | channel, notes[i], 0);
            }
            return;
        }
        final String[] text = value.split("/")[0].split(",");
        final int[] notes = new int[text.length];
        for (int i = 0; i < text.length; i++) {
            notes[i] = Math.max(0, Math.min(127, parse(text[i], 10, 60) + 12 * mOctave));
        }
        pressNotes(value, false, 0);
        mNotes.put(value, notes);
        for (int note : notes) {
            sendMidi(0x90 | channel, note, Math.max(1, Math.min(127, velocity)));
        }
    }

    int getOctave() {
        return mOctave;
    }

    /** A finger on a button, or away from it. */
    void press(String action, boolean down, int velocity) {
        final String value = getValue(action);
        switch (getKind(action)) {
            case "key":
                pressKey(find(value), down);
                break;
            case "pos":
                pressKey(parse(value, 16, -1), down);
                break;
            case "mouse":
                if (value.equals("wheel") || value.equals("wheelup") || value.equals("wheeldown")) {
                    if (down) {
                        mOutput.onMouse(join(mMouse), 0, 0, value.equals("wheeldown") ? -1 : 1);
                    }
                    break;
                }
                final int button = Arrays.asList(MOUSE).indexOf(value);
                if (button >= 0) {
                    hold(mMouse, 1 << button, down);
                    mOutput.onMouse(join(mMouse), 0, 0, 0);
                }
                break;
            case "pad":
                final Integer bit = PAD.get(value);
                if (bit != null) {
                    hold(mPad, bit, down);
                } else if (value.equalsIgnoreCase("LT") || value.equalsIgnoreCase("RT")) {
                    mAxes[value.equalsIgnoreCase("LT") ? 4 : 5] = down ? 255 : 0;
                }
                sendPad();
                break;
            case "note":
                pressNotes(value, down, velocity);
                break;
            case "cc":
                final int equals = value.indexOf('=');
                if (equals < 0) {
                    sendMidi(0xb0 | getChannel(value), getNumber(value), down ? 127 : 0);
                } else if (down) {
                    sendMidi(0xb0 | getChannel(value), getNumber(value), getNumber(value.substring(equals + 1)));
                }
                break;
            case "program":
                if (down) {
                    mOutput.onMidiOut(new byte[] {(byte) (0xc0 | getChannel(value)), (byte) getNumber(value)});
                }
                break;
            case "octave":
                if (down) {
                    mOctave = Math.max(-4, Math.min(4, mOctave + parse(value, 10, 0)));
                }
                break;
            case "daw":
                if (mDaw != null) {
                    if (value.startsWith("fader")) {
                        mDaw.touch(getTrack(value), down);
                    } else {
                        mDaw.press(value.startsWith("pan") ? value.replace("pan", "push") : value, down);
                    }
                }
                break;
            default:
                break;
        }
    }

    /** From 0. The master is the ninth fader. */
    static int getTrack(String value) {
        return value.isEmpty() ? -1 : value.charAt(value.length() - 1) - '1';
    }

    /** A knob or a fader: 0 to 1. */
    void setValue(String action, float position) {
        final String value = getValue(action);
        switch (getKind(action)) {
            case "cc":
                sendMidi(0xb0 | getChannel(value), getNumber(value), Math.round(position * 127));
                break;
            case "bend":
                final int bend = Math.min(0x3fff, Math.round(position * 0x4000));
                sendMidi(0xe0 | getChannel(value), bend & 0x7f, bend >> 7);
                break;
            case "daw":
                if (mDaw != null && value.startsWith("fader")) {
                    mDaw.move(getTrack(value), position);
                }
                break;
            case "pad":
                if (value.equals("lt") || value.equals("rt")) {
                    mAxes[value.equals("lt") ? 4 : 5] = Math.round(position * 255);
                    sendPad();
                } else {
                    setAxis(value, position * 2 - 1);
                }
                break;
            default:
                break;
        }
    }

    /** A knob without an end, or the big wheel. */
    void turn(String action, int steps) {
        final String[] part = Control.split(action);
        if (part.length > 1) {
            for (int i = 0; i < Math.abs(steps); i++) {
                press(part[steps > 0 ? 1 : 0], true, 100);
                press(part[steps > 0 ? 1 : 0], false, 0);
            }
            return;
        }
        final String value = getValue(action);
        if (action.startsWith("mouse:")) {
            mOutput.onMouse(join(mMouse), 0, 0, Math.max(-127, Math.min(127, steps)));
        } else if (action.startsWith("daw:") && mDaw != null) {
            mDaw.turn(value.equals("jog") ? 0 : getTrack(value) + 1, steps);
        }
    }

    /** True for the knobs that turn without an end. */
    static boolean isEndless(String action) {
        return action.indexOf('|') >= 0 || action.startsWith("mouse:") || action.startsWith("daw:");
    }

    private void setAxis(String name, float value) {
        final int number = Math.round(Math.max(-1, Math.min(1, value)) * 0x7fff);
        switch (name) {
            case "lx":
                mAxes[0] = number;
                break;
            case "ly":
                mAxes[1] = number;
                break;
            case "rx":
                mAxes[2] = number;
                break;
            case "ry":
                mAxes[3] = number;
                break;
            case "whammy":
                mAxes[2] = value <= -1 ? -0x8000 : number;
                break;
            case "star":
                // The neck of the guitar goes up. Two limits, or a hand that shakes would press it many times
                mAxes[3] = Math.max(0, number);
                mStar = value > (mStar ? 0.45f : 0.65f);
                break;
            default:
                return;
        }
        sendPad();
    }

    /** From -1 to 1, up and right are positive. A stick of keys has the four keys: up, left, down, right. */
    void setStick(Control control, float x, float y) {
        final String action = control.action;
        final String[] keys = Control.split(action);
        if (keys.length == 1 && action.startsWith("pad:")) {
            final String side = getValue(action).equals("right") ? "r" : "l";
            setAxis(side + "x", x);
            setAxis(side + "y", y);
            return;
        }
        if (keys.length == 4) {
            final int now = (y > 0.38f ? 1 : 0) | (x < -0.38f ? 2 : 0) | (y < -0.38f ? 4 : 0) | (x > 0.38f ? 8 : 0);
            for (int i = 0; i < 4; i++) {
                if (((now ^ control.step) >> i & 1) != 0) {
                    press(keys[i], (now >> i & 1) != 0, 100);
                }
            }
            control.step = now;
        } else if (keys.length == 2) {
            // An XY pad: two values
            setValue(keys[0], (x + 1) / 2);
            setValue(keys[1], (y + 1) / 2);
        }
    }

    /** The tilt of the tablet, -1 to 1: positive when its left side goes up. */
    void setTilt(String action, float value) {
        if (action.startsWith("pad:-")) {
            setAxis(action.substring(5), -value);
        } else if (action.startsWith("pad:")) {
            setAxis(getValue(action), value);
        } else if (!action.isEmpty()) {
            setValue(action, (Math.max(-1, Math.min(1, value)) + 1) / 2);
        }
    }

    /** The fractions stay for the next move: a slow finger moves the pointer slowly. */
    void moveMouse(float x, float y) {
        mMouseX += x;
        mMouseY += y;
        final int dx = (int) mMouseX;
        final int dy = (int) mMouseY;
        if (dx != 0 || dy != 0) {
            mMouseX -= dx;
            mMouseY -= dy;
            mOutput.onMouse(join(mMouse), Math.max(-127, Math.min(127, dx)), Math.max(-127, Math.min(127, dy)), 0);
        }
    }

    void releaseAll() {
        mKeys.clear();
        mModifiers.clear();
        sendKeys();
        if (!mMouse.isEmpty()) {
            mMouse.clear();
            mOutput.onMouse(0, 0, 0, 0);
        }
        mPad.clear();
        Arrays.fill(mAxes, 0);
        mAxes[2] = mRest;
        mStar = false;
        sendPad();
        for (String notes : new ArrayList<>(mNotes.keySet())) {
            pressNotes(notes, false, 0);
        }
    }
}
