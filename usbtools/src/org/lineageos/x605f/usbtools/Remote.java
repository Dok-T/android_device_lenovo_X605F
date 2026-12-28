/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.io.ByteArrayOutputStream;

/**
 * A program of the PC that answers: it lights the buttons, moves the faders and writes names. Everything is asked with
 * the action of a control, see Player.
 */
abstract class Remote {

    /** The program said nothing about this control yet. */
    static final int UNKNOWN = -1;
    static final int OFF = 0;
    /** From 1 to 7 it is an index in SurfaceView.COLORS. This one is the color of the button. */
    static final int ON = 0x100;
    static final int BLINK = 0x200;

    /** Whether this control belongs to the program. */
    abstract boolean knows(String action);

    void press(String action, boolean down) {
    }

    /** A finger is on a fader: the software must not move it. */
    void touch(String action, boolean down) {
    }

    /** A knob or a fader: 0 to 1. */
    void move(String action, float value) {
    }

    /** A knob without an end, or the big wheel. */
    void turn(String action, int steps) {
    }

    boolean isEndless(String action) {
        return false;
    }

    int getLight(String action) {
        return UNKNOWN;
    }

    /** The place of a knob or a fader, 0 to 1, or less than 0. */
    float getValue(String action) {
        return UNKNOWN;
    }

    /** The level of the sound next to a fader, 0 to 1. */
    float getMeter(String action) {
        return 0;
    }

    /** What the program calls it, or null. */
    String getText(String action) {
        return null;
    }

    /** MIDI from the PC. */
    void receive(byte[] data) {
    }

    /** The screen is there, or not any more. */
    void start() {
    }

    void stop() {
    }

    /** Puts the messages of a MIDI cable together: one can come in pieces. */
    abstract static class Midi extends Remote {

        interface Output {
            void onMidi(byte[] data);
        }

        private final Output mOutput;
        private final ByteArrayOutputStream mSysex = new ByteArrayOutputStream();
        private boolean mInSysex;
        private int mStatus;
        private int mFirst = -1;

        Midi(Output output) {
            mOutput = output;
        }

        abstract void onMessage(int status, int first, int second);

        /** Without the first and the last byte. */
        abstract void onSysex(byte[] data);

        final void send(int... data) {
            final byte[] bytes = new byte[data.length];
            for (int i = 0; i < data.length; i++) {
                bytes[i] = (byte) data[i];
            }
            mOutput.onMidi(bytes);
        }

        @Override
        final void receive(byte[] data) {
            for (byte signed : data) {
                final int value = signed & 0xff;
                if (value >= 0xf8) {
                    continue;
                }
                if (value == 0xf0) {
                    mInSysex = true;
                    mSysex.reset();
                } else if (value >= 0x80) {
                    if (mInSysex && value == 0xf7) {
                        onSysex(mSysex.toByteArray());
                    }
                    mInSysex = false;
                    mStatus = value < 0xf0 ? value : 0;
                    mFirst = -1;
                } else if (mInSysex) {
                    if (mSysex.size() < 1024) {
                        mSysex.write(value);
                    }
                } else if (mStatus >= 0xc0 && mStatus < 0xe0) {
                    onMessage(mStatus, value, 0);
                } else if (mStatus != 0 && mFirst < 0) {
                    mFirst = value;
                } else if (mStatus != 0) {
                    onMessage(mStatus, mFirst, value);
                    mFirst = -1;
                }
            }
        }
    }
}
