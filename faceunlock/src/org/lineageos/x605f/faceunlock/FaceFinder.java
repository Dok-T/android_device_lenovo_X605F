/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

/**
 * Finds the face in the pictures of the camera, whatever the direction of the tablet: the lock screen can keep its
 * direction while the tablet turns. The model also finds faces that are upside down or on their side, with a lower
 * score and wrong marks: the best score of the four directions gives the right one.
 */
final class FaceFinder {

    private static final int UNKNOWN = -1;

    private int mRotation = UNKNOWN;

    /** Reads the next picture in the four directions again. */
    void forgetDirection() {
        mRotation = UNKNOWN;
    }

    /** Same result as FaceEngine.find(). */
    float[] find(FaceEngine engine, byte[] nv21, int width, int height) {
        if (mRotation != UNKNOWN) {
            final float[] face = engine.find(nv21, width, height, mRotation);
            if (face != null) {
                return face;
            }
        }
        float[] best = null;
        int rotation = UNKNOWN;
        for (int turn = 270; turn >= 0; turn -= 90) {
            final float[] face = engine.find(nv21, width, height, turn);
            if (face != null && (best == null || face[FaceEngine.SCORE] > best[FaceEngine.SCORE])) {
                best = face;
                rotation = turn;
            }
        }
        mRotation = rotation;
        // The engine measures the last face that it found
        return rotation > 0 ? engine.find(nv21, width, height, rotation) : best;
    }
}
