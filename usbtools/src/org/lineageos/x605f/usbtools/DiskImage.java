/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.system.ErrnoException;
import android.system.Os;

import java.io.FileDescriptor;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** What a file looks like: a CD, a drive, or both. */
final class DiskImage {

    /** The kernel wants 300 blocks of 2048 bytes for a CD. */
    static final int MIN_SIZE = 300 * 2048;

    private static final byte[] ISO = "CD001".getBytes(StandardCharsets.US_ASCII);
    private static final int ISO_AT = 16 * 2048 + 1;

    final long size;
    final boolean iso;
    /**
     * An ISO without the start code of a drive, like the ones of Windows, only starts from a CD drive. The ones of
     * Linux have it: a USB drive works on more computers.
     */
    final boolean cd;

    private DiskImage(long size, boolean iso, boolean cd) {
        this.size = size;
        this.iso = iso;
        this.cd = cd;
    }

    static DiskImage read(FileDescriptor file) throws ErrnoException, InterruptedIOException {
        final byte[] signature = new byte[2];
        final byte[] name = new byte[ISO.length];
        Os.pread(file, signature, 0, signature.length, 510);
        Os.pread(file, name, 0, name.length, ISO_AT);
        return create(Os.fstat(file).st_size, signature, name);
    }

    static DiskImage create(long size, byte[] signature, byte[] name) {
        final boolean iso = Arrays.equals(name, ISO);
        final boolean drive = signature[0] == 0x55 && signature[1] == (byte) 0xaa;
        return new DiskImage(size, iso, iso && !drive);
    }
}
