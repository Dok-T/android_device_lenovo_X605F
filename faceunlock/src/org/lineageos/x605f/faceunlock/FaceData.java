/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Measures of the owner's face, never a picture, and the choices of the user. Readable after the first unlock only. */
final class FaceData {

    static final String KEY_FACE_CHANGED = "face_changed";
    static final String KEY_OPEN_DIRECTLY = "open_directly";
    static final String KEY_REFUSE_PHOTOS = "refuse_photos";

    /**
     * Two faces are the same above this likeness. OpenCV advises 0.363 for this model. On the 300 pairs of the public
     * test photos of DeepFace, two persons never went over 0.35 and the same person never under 0.52.
     */
    static final float SAME_FACE = 0.45f;

    /** Measures taken for each look, for example with and without glasses. */
    static final int SAMPLES = 10;

    private static final String TAG = "X605FFace";
    private static final int VERSION = 1;
    private static final int FEATURES = 128;
    private static final int MAX_LOOKS = 3;

    private final AtomicFile mFile;
    private final SharedPreferences mPreferences;

    FaceData(Context context) {
        mFile = new AtomicFile(new File(context.getFilesDir(), "face"));
        mPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    SharedPreferences getPreferences() {
        return mPreferences;
    }

    boolean isEnrolled() {
        return !load().isEmpty();
    }

    boolean isOpenDirectly() {
        return mPreferences.getBoolean(KEY_OPEN_DIRECTLY, true);
    }

    boolean isRefusePhotos() {
        return mPreferences.getBoolean(KEY_REFUSE_PHOTOS, true);
    }

    List<float[]> load() {
        final List<float[]> samples = new ArrayList<>();
        if (!mFile.getBaseFile().exists()) {
            return samples;
        }
        try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(mFile.readFully()))) {
            if (in.readInt() != VERSION) {
                return samples;
            }
            final int count = in.readInt();
            for (int i = 0; i < count && i < SAMPLES * MAX_LOOKS; i++) {
                final float[] sample = new float[FEATURES];
                for (int j = 0; j < FEATURES; j++) {
                    sample[j] = in.readFloat();
                }
                samples.add(sample);
            }
        } catch (IOException e) {
            Log.e(TAG, "face data", e);
            samples.clear();
        }
        return samples;
    }

    /** Adds a look. Over the maximum, the oldest look but the first one goes. */
    void add(List<float[]> look) throws IOException {
        final List<float[]> samples = load();
        while (samples.size() + look.size() > SAMPLES * MAX_LOOKS) {
            samples.remove(Math.min(SAMPLES, samples.size() - 1));
        }
        samples.addAll(look);
        final FileOutputStream stream = mFile.startWrite();
        try {
            final DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(stream));
            out.writeInt(VERSION);
            out.writeInt(samples.size());
            for (float[] sample : samples) {
                for (float value : sample) {
                    out.writeFloat(value);
                }
            }
            out.flush();
            mFile.finishWrite(stream);
        } catch (IOException e) {
            mFile.failWrite(stream);
            throw e;
        }
        reportChange();
    }

    void delete() {
        mFile.delete();
        reportChange();
    }

    private void reportChange() {
        mPreferences.edit().putLong(KEY_FACE_CHANGED, System.currentTimeMillis()).apply();
    }

    /** Likeness with the closest sample. */
    static float compare(List<float[]> samples, float[] face) {
        float best = -1;
        for (float[] sample : samples) {
            float sum = 0;
            for (int i = 0; i < FEATURES; i++) {
                sum += sample[i] * face[i];
            }
            best = Math.max(best, sum);
        }
        return best;
    }
}
