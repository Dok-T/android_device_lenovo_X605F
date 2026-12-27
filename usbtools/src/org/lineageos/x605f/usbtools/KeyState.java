/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.util.ArrayList;
import java.util.List;

/**
 * The keys that are down for the PC. A short press on Shift, Ctrl, Alt or Win keeps it down until the next key, or
 * until a second press: one finger is enough for Ctrl + C, and Win alone opens the menu at the second press.
 */
final class KeyState {

    private final List<Integer> mKeys = new ArrayList<>();
    /** Modifiers with a finger on them. */
    private int mPressed;
    /** Modifiers that stay down without a finger. */
    private int mHeld;
    /** Modifiers that must not stay down when their finger goes up. */
    private int mUsed;

    private static int getBit(int code) {
        return 1 << (code - Keys.CTRL);
    }

    void press(int code) {
        if (code < Keys.CTRL) {
            if (!mKeys.contains(code)) {
                mKeys.add(code);
            }
            mUsed |= mPressed;
            return;
        }
        final int bit = getBit(code);
        mPressed |= bit;
        if ((mHeld & bit) != 0) {
            mHeld &= ~bit;
            mUsed |= bit;
        } else {
            mUsed &= ~bit;
        }
    }

    void release(int code) {
        if (code < Keys.CTRL) {
            mKeys.remove((Integer) code);
            mHeld = 0;
            return;
        }
        final int bit = getBit(code);
        mPressed &= ~bit;
        if ((mUsed & bit) == 0) {
            mHeld |= bit;
        }
        mUsed &= ~bit;
    }

    /** The finger left the key in another way than up. */
    void clear() {
        mKeys.clear();
        mPressed = 0;
        mHeld = 0;
        mUsed = 0;
    }

    boolean isDown(int code) {
        return code < Keys.CTRL ? mKeys.contains(code) : ((mPressed | mHeld) & getBit(code)) != 0;
    }

    /** The boot protocol of USB HID: the modifiers, a zero, then six keys at most. */
    byte[] getReport() {
        final byte[] report = new byte[8];
        report[0] = (byte) (mPressed | mHeld);
        final int first = Math.max(0, mKeys.size() - 6);
        for (int i = first; i < mKeys.size(); i++) {
            report[2 + i - first] = (byte) (int) mKeys.get(i);
        }
        return report;
    }
}
