/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

/** The notes of a grid of pads where no note is wrong. Each row starts about a fourth above the one below. */
final class Scale {

    /** In the order of R.array.scales. */
    private static final int[][] STEPS = {
            {0, 2, 4, 5, 7, 9, 11}, {0, 2, 3, 5, 7, 8, 10}, {0, 2, 3, 5, 7, 9, 10}, {0, 2, 4, 5, 7, 9, 10},
            {0, 1, 3, 5, 7, 8, 10}, {0, 2, 4, 6, 7, 9, 11}, {0, 2, 3, 5, 7, 8, 11}, {0, 2, 4, 7, 9}, {0, 3, 5, 7, 10},
            {0, 3, 5, 6, 7, 10}, {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}};
    static final int COUNT = STEPS.length;
    static final int MINOR = 1;
    private static final String[] NAMES = {"C", "C\u266f", "D", "D\u266f", "E", "F", "F\u266f", "G", "G\u266f", "A",
            "A\u266f", "B"};

    private Scale() {
    }

    /** The row 0 is at the bottom. */
    static int getNote(int scale, int root, int first, int column, int row) {
        final int[] steps = STEPS[scale];
        final int place = row * Math.round(steps.length * 5 / 12f) + column;
        return first + root + 12 * (place / steps.length) + steps[place % steps.length];
    }

    static String getName(int note) {
        return NAMES[Math.floorMod(note, 12)];
    }
}
