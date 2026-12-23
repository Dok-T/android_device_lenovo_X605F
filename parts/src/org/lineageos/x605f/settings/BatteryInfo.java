/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

/** Values of the fuel gauge that Android does not give to apps. */
final class BatteryInfo {

    private static final String GAUGE = "/sys/class/power_supply/bms/";

    /** The gauge counts the charges of each eighth of the battery. */
    private static final int PARTS = 8;

    private BatteryInfo() {
    }

    /** Full charges since the counter exists, or -1. */
    static int getCycles() {
        int sum = 0;
        for (int part = 1; part <= PARTS; part++) {
            if (!KernelFile.write(GAUGE + "cycle_count_id", String.valueOf(part))) {
                return -1;
            }
            final long count = KernelFile.readNumber(GAUGE + "cycle_count");
            if (count < 0) {
                return -1;
            }
            sum += (int) count;
        }
        return Math.round((float) sum / PARTS);
    }

    /** Capacity that the gauge measured at the last full charge, in mAh, or -1. */
    static int getCapacity() {
        return toMilli(KernelFile.readNumber(GAUGE + "charge_full"));
    }

    /** Capacity of a new battery, in mAh, or -1. */
    static int getDesignCapacity() {
        return toMilli(KernelFile.readNumber(GAUGE + "charge_full_design"));
    }

    private static int toMilli(long micro) {
        return micro <= 0 ? -1 : (int) (micro / 1000);
    }
}
