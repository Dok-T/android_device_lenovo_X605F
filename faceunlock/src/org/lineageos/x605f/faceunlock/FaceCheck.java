/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Slog;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Looks for the owner's face with the front camera during a few seconds. */
final class FaceCheck implements FrontCamera.Listener {

    enum Result { OWNER, OTHER_FACE, PHOTO, NOBODY }

    /** What the user can know while the camera looks. */
    enum Hint { LOOKING, DARK, FAR, NO_FACE }

    /** Called on the thread of the camera. */
    interface Listener {
        /** At the start, then once more if the check lasts. */
        void onHint(Hint hint);

        /** Called once, unless stop() comes first. */
        void onResult(FaceCheck check, Result result);
    }

    private static final String TAG = "X605FFace";
    private static final long TIMEOUT = 8000;
    /** The lock screen takes a message away after about four seconds. */
    private static final long SECOND_HINT = 4000;
    /** Pictures in a row that must show the owner. */
    private static final int NEEDED = 2;
    private static final float REAL_FACE = 0.5f;
    /** Tries that looked like a photo: more of them would let one pass by luck. */
    private static final int MAX_PHOTOS = 5;
    /** Smallest face, as a share of the longest side of the picture: about one metre away. */
    private static final float SMALLEST = 0.09f;

    private final Context mContext;
    private final Handler mHandler;
    private final List<float[]> mOwner;
    private final boolean mRefusePhotos;
    private final Listener mListener;
    private final Runnable mTimeout = this::onTimeout;
    private final Runnable mSecondHint = this::onSecondHint;
    private final FaceFinder mFinder = new FaceFinder();

    private FutureTask<FaceEngine> mEngine;
    private SurfaceTexture mTexture;
    private FrontCamera mCamera;
    private boolean mStopped;
    private boolean mFar;
    private int mKnown;
    private int mPhotos;
    private int mOthers;
    private float mReal;
    /** For the system log, to know why an owner is refused: the main log keeps two minutes only. */
    private long mStart;
    private int mPictures;
    private int mFaces;
    private float mLikeness = -1;
    private float mLastReal = -1;
    private int mLight;

    /** @param handler thread for the camera and the engine */
    FaceCheck(Context context, Handler handler, FaceData data, Listener listener) {
        mContext = context;
        mHandler = handler;
        mOwner = data.load();
        mRefusePhotos = data.isRefusePhotos();
        mListener = listener;
    }

    void start() {
        mHandler.post(this::open);
    }

    void stop() {
        mHandler.post(this::close);
    }

    private void open() {
        if (mStopped) {
            return;
        }
        mStart = SystemClock.elapsedRealtime();
        // The camera and the models take about the same time: both at once
        mEngine = new FutureTask<>(() -> new FaceEngine(mContext));
        new Thread(mEngine, "face-models").start();
        mHandler.postDelayed(mTimeout, TIMEOUT);
        mTexture = new SurfaceTexture(0);
        try {
            mCamera = FrontCamera.open(mTexture, 0, this);
        } catch (IOException e) {
            Slog.w(TAG, "face check", e);
            finish(Result.NOBODY);
            return;
        }
        mListener.onHint(Hint.LOOKING);
        mHandler.postDelayed(mSecondHint, SECOND_HINT);
    }

    @Override
    public void onCameraLost() {
        finish(Result.NOBODY);
    }

    @Override
    public void onPicture(byte[] nv21, int width, int height) {
        if (mStopped) {
            return;
        }
        final FaceEngine engine;
        try {
            engine = mEngine.get();
        } catch (InterruptedException | ExecutionException e) {
            Slog.e(TAG, "models", e);
            finish(Result.NOBODY);
            return;
        }
        mPictures++;
        mLight = light(nv21, width * height);
        final float[] face = mFinder.find(engine, nv21, width, height);
        if (face == null) {
            mKnown = 0;
            return;
        }
        final float longest = Math.max(face[FaceEngine.PICTURE_WIDTH], face[FaceEngine.PICTURE_HEIGHT]);
        mFar = face[FaceEngine.WIDTH] < SMALLEST * longest;
        final float[] features = mFar ? null : engine.measure();
        if (features == null) {
            mKnown = 0;
            return;
        }
        mFaces++;
        final float likeness = FaceData.compare(mOwner, features);
        mLikeness = Math.max(mLikeness, likeness);
        if (likeness < FaceData.SAME_FACE) {
            mOthers++;
            mKnown = 0;
            mFinder.forgetDirection();
            return;
        }
        mReal = mKnown == 0 ? 0 : mReal;
        if (mRefusePhotos) {
            mLastReal = Math.max(engine.live(), 0);
            mReal += mLastReal;
        }
        if (++mKnown < NEEDED) {
            return;
        }
        if (!mRefusePhotos || mReal / mKnown >= REAL_FACE) {
            finish(Result.OWNER);
        } else if (++mPhotos < MAX_PHOTOS) {
            mKnown = 0;
        } else {
            finish(Result.PHOTO);
        }
    }

    /** Average light of the picture, 0 to 255: tells a dark room from a camera that shows nobody. */
    private static int light(byte[] nv21, int pixels) {
        final int step = 61;
        long sum = 0;
        for (int i = 0; i < pixels; i += step) {
            sum += nv21[i] & 0xff;
        }
        return (int) (sum * step / pixels);
    }

    private void onSecondHint() {
        if (mPictures == 0 || mFaces > 0) {
            mListener.onHint(Hint.LOOKING);
        } else if (mFar) {
            mListener.onHint(Hint.FAR);
        } else {
            mListener.onHint(mLight < FaceEngine.DARKEST ? Hint.DARK : Hint.NO_FACE);
        }
    }

    private void onTimeout() {
        finish(mPhotos > 0 ? Result.PHOTO : mOthers > 0 ? Result.OTHER_FACE : Result.NOBODY);
    }

    private void finish(Result result) {
        if (!mStopped) {
            close();
            Slog.i(TAG, String.format(Locale.ROOT,
                    "%s after %d ms: %d pictures, %d faces, likeness %.2f of %.2f, real %.2f, light %d",
                    result, SystemClock.elapsedRealtime() - mStart, mPictures, mFaces, mLikeness, FaceData.SAME_FACE,
                    mLastReal, mLight));
            mListener.onResult(this, result);
        }
    }

    private void close() {
        if (mStopped) {
            return;
        }
        mStopped = true;
        mHandler.removeCallbacks(mTimeout);
        mHandler.removeCallbacks(mSecondHint);
        if (mCamera != null) {
            mCamera.close();
        }
        if (mTexture != null) {
            mTexture.release();
        }
        if (mEngine != null) {
            try {
                mEngine.get().close();
            } catch (InterruptedException | ExecutionException e) {
                Slog.e(TAG, "models", e);
            }
        }
    }
}
