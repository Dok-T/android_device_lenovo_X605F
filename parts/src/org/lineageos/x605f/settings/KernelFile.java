/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Small files of /sys and /proc. */
final class KernelFile {

    private KernelFile() {
    }

    /** First line, or an empty text if the file is missing. */
    static String read(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            final String line = reader.readLine();
            return line == null ? "" : line.trim();
        } catch (IOException e) {
            return "";
        }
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

    static boolean write(String path, String value) {
        try (FileOutputStream stream = new FileOutputStream(path)) {
            stream.write(value.getBytes(StandardCharsets.US_ASCII));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
