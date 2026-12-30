/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Finds a face and measures it. The work is done in jni/. One thread only. */
final class FaceEngine implements AutoCloseable {

    // Content of the array of find(): size of the upright picture, box, light and score of the face
    static final int PICTURE_WIDTH = 0;
    static final int PICTURE_HEIGHT = 1;
    static final int X = 2;
    static final int Y = 3;
    static final int WIDTH = 4;
    static final int HEIGHT = 5;
    static final int LIGHT = 6;
    static final int SCORE = 7;
    /** Darker than this, a face is not clear enough. */
    static final float DARKEST = 45;

    private static final int THREADS = 4;

    static {
        System.loadLibrary("x605f_face");
    }

    private long mHandle;

    FaceEngine(Context context) throws IOException {
        mHandle = create(read(context, "detect.bin"), read(context, "recognize.bin"), read(context, "live27.bin"),
                read(context, "live40.bin"), THREADS);
        if (mHandle == 0) {
            throw new IOException("damaged model");
        }
    }

    private static byte[] read(Context context, String name) throws IOException {
        try (InputStream in = context.getAssets().open(name)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(in.available(), 1 << 16));
            final byte[] buffer = new byte[1 << 16];
            int count;
            while ((count = in.read(buffer)) > 0) {
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    /**
     * Looks for the largest face.
     *
     * @param rotation degrees, clockwise, that put the camera picture upright
     * @return null without a face
     */
    float[] find(byte[] nv21, int width, int height, int rotation) {
        return mHandle == 0 ? null : find(mHandle, nv21, width, height, rotation);
    }

    /** Measures the last face found. The product of two results is the likeness of the faces, up to 1. */
    float[] measure() {
        return mHandle == 0 ? null : measure(mHandle);
    }

    /** From 0 for a photo or a screen to 1 for a real face, for the last face found. */
    float live() {
        return mHandle == 0 ? -1 : live(mHandle);
    }

    @Override
    public void close() {
        if (mHandle != 0) {
            destroy(mHandle);
            mHandle = 0;
        }
    }

    private static native long create(byte[] detect, byte[] recognize, byte[] live27, byte[] live40, int threads);

    private static native void destroy(long handle);

    private static native float[] find(long handle, byte[] nv21, int width, int height, int rotation);

    private static native float[] measure(long handle);

    private static native float live(long handle);
}
