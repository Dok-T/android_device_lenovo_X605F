/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Small files of /sys and /proc. */
final class KernelFile {

    private KernelFile() {
    }

    static boolean exists(String path) {
        return new File(path).exists();
    }

    /** First line, or an empty text if the file is missing. */
    static String read(String path) {
        final List<String> lines = readLines(path, 1);
        return lines.isEmpty() ? "" : lines.get(0).trim();
    }

    /** The first lines, or an empty list if the file is missing. */
    static List<String> readLines(String path, int max) {
        final List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line;
            while (lines.size() < max && (line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (IOException e) {
            // A sensor can refuse a reading: keep what came before
        }
        return lines;
    }

    static long readNumber(String path) {
        try {
            return Long.parseLong(read(path));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String[] readWords(String path) {
        final String line = read(path);
        return line.isEmpty() ? new String[0] : line.split("\\s+");
    }

    /** Names in a folder, or an empty array. */
    static String[] list(String path) {
        final String[] names = new File(path).list();
        return names == null ? new String[0] : names;
    }

    static boolean write(String path, String value) {
        try (FileOutputStream stream = new FileOutputStream(path)) {
            stream.write(value.getBytes(StandardCharsets.US_ASCII));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
