/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** One reading of the speeds, loads and temperatures of the tablet. */
final class Sensors {

    private static final String THERMAL = "/sys/class/thermal/";
    private static final String CPU = "/sys/devices/system/cpu/cpu";
    private static final String GPU = "/sys/class/kgsl/kgsl-3d0/";
    static final int CORES = 8;
    static final int UNKNOWN = -1;

    /** Percent. */
    int cpuLoad = UNKNOWN;
    final int[] coreLoads = new int[CORES];
    /** MHz, 0 for a core that is off. */
    final int[] coreSpeeds = new int[CORES];
    int gpuLoad = UNKNOWN;
    int gpuSpeed = UNKNOWN;
    /** Percent of the memory in use, and its size in MB. */
    int memoryUse = UNKNOWN;
    int memorySize;
    /** Tenths of a degree. */
    int cpuTemperature = UNKNOWN;
    int gpuTemperature = UNKNOWN;
    int caseTemperature = UNKNOWN;
    int batteryTemperature = UNKNOWN;

    /** Reads the sensors that this kernel has. It keeps the previous counters, because a load is a difference. */
    static final class Reader {
        private final long[] mBusy = new long[CORES + 1];
        private final long[] mTotal = new long[CORES + 1];
        private final Map<String, String> mZones = new TreeMap<>();

        Reader() {
            for (String zone : KernelFile.list(THERMAL)) {
                if (zone.startsWith("thermal_zone")) {
                    mZones.put(THERMAL + zone + "/temp", KernelFile.read(THERMAL + zone + "/type"));
                }
            }
        }

        Sensors read() {
            final Sensors sensors = new Sensors();
            readLoads(sensors);
            for (int core = 0; core < CORES; core++) {
                final long speed = KernelFile.readNumber(CPU + core + "/cpufreq/scaling_cur_freq");
                sensors.coreSpeeds[core] = speed <= 0 ? 0 : (int) (speed / 1000);
            }
            sensors.gpuLoad = toInt(KernelFile.read(GPU + "gpu_busy_percentage").replaceAll("\\D", ""));
            final long gpuSpeed = KernelFile.readNumber(GPU + "gpuclk");
            sensors.gpuSpeed = gpuSpeed < 0 ? UNKNOWN : (int) (gpuSpeed / 1000000);
            readMemory(sensors);
            readTemperatures(sensors);
            return sensors;
        }

        /** "cpu  user nice system idle iowait irq softirq steal", then one line for each core that is on. */
        private void readLoads(Sensors sensors) {
            for (String line : KernelFile.readLines("/proc/stat", CORES + 1)) {
                final String[] words = line.split("\\s+");
                if (!words[0].startsWith("cpu") || words.length < 6) {
                    continue;
                }
                final int core = words[0].equals("cpu") ? CORES : toInt(words[0].substring(3));
                if (core < 0 || core > CORES) {
                    continue;
                }
                long total = 0;
                for (int i = 1; i < Math.min(words.length, 9); i++) {
                    total += Long.parseLong(words[i]);
                }
                final long busy = total - Long.parseLong(words[4]) - Long.parseLong(words[5]);
                final long elapsed = total - mTotal[core];
                final int load = elapsed <= 0 ? 0
                        : (int) Math.max(0, Math.min(100, 100 * (busy - mBusy[core]) / elapsed));
                mTotal[core] = total;
                mBusy[core] = busy;
                if (core == CORES) {
                    sensors.cpuLoad = load;
                } else {
                    sensors.coreLoads[core] = load;
                }
            }
        }

        private static void readMemory(Sensors sensors) {
            long total = 0;
            long available = 0;
            for (String line : KernelFile.readLines("/proc/meminfo", 5)) {
                final String[] words = line.split("\\s+");
                if (line.startsWith("MemTotal:")) {
                    total = Long.parseLong(words[1]);
                } else if (line.startsWith("MemAvailable:")) {
                    available = Long.parseLong(words[1]);
                }
            }
            if (total > 0) {
                sensors.memoryUse = (int) (100 * (total - available) / total);
                sensors.memorySize = (int) (total / 1024);
            }
        }

        private void readTemperatures(Sensors sensors) {
            for (Map.Entry<String, String> zone : mZones.entrySet()) {
                final String type = zone.getValue();
                final boolean cpu = type.matches("apc\\d-(cpu\\d|l2)-usr");
                final boolean gpu = type.matches("gpu\\d-usr");
                final boolean outside = type.startsWith("case-therm");
                final boolean battery = type.equals("battery");
                if (!cpu && !gpu && !outside && !battery) {
                    continue;
                }
                final long raw = KernelFile.readNumber(zone.getKey());
                if (raw <= 0) {
                    continue;
                }
                // Thousandths of a degree. The 3.18 kernel gives degrees or tenths for some zones.
                final int tenths = (int) (raw >= 10000 ? raw / 100 : raw >= 150 ? raw : raw * 10);
                if (cpu) {
                    sensors.cpuTemperature = Math.max(sensors.cpuTemperature, tenths);
                } else if (gpu) {
                    sensors.gpuTemperature = Math.max(sensors.gpuTemperature, tenths);
                } else if (outside) {
                    sensors.caseTemperature = tenths;
                } else {
                    sensors.batteryTemperature = tenths;
                }
            }
        }

        private static int toInt(String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException e) {
                return UNKNOWN;
            }
        }
    }

    private Sensors() {
    }

    /** Values of the last minute. */
    static final class History {
        static final int SIZE = 60;
        private final List<Integer> mValues = new ArrayList<>();

        void add(int value) {
            mValues.add(value);
            if (mValues.size() > SIZE) {
                mValues.remove(0);
            }
        }

        int size() {
            return mValues.size();
        }

        int get(int index) {
            return mValues.get(index);
        }
    }
}
