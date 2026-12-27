/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.util.Log;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** Looks for the owner's face with the front camera during a few seconds. */
final class FaceCheck implements FrontCamera.Listener {

    enum Result { OWNER, OTHER_FACE, PHOTO, NOBODY }

    interface Listener {
        /** Called once, on the thread of the camera, unless stop() comes first. */
        void onResult(FaceCheck check, Result result);
    }

    private static final String TAG = "X605FFace";
    private static final long TIMEOUT = 8000;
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
    private final FaceFinder mFinder = new FaceFinder();

    private FutureTask<FaceEngine> mEngine;
    private SurfaceTexture mTexture;
    private FrontCamera mCamera;
    private boolean mStopped;
    private int mKnown;
    private int mPhotos;
    private int mOthers;
    private float mReal;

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
        // The camera and the models take about the same time: both at once
        mEngine = new FutureTask<>(() -> new FaceEngine(mContext));
        new Thread(mEngine, "face-models").start();
        mHandler.postDelayed(mTimeout, TIMEOUT);
        mTexture = new SurfaceTexture(0);
        try {
            mCamera = FrontCamera.open(mTexture, 0, this);
        } catch (IOException e) {
            Log.w(TAG, "face check", e);
            finish(Result.NOBODY);
        }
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
            Log.e(TAG, "models", e);
            finish(Result.NOBODY);
            return;
        }
        final float[] face = mFinder.find(engine, nv21, width, height);
        if (face == null) {
            mKnown = 0;
            return;
        }
        final float longest = Math.max(face[FaceEngine.PICTURE_WIDTH], face[FaceEngine.PICTURE_HEIGHT]);
        final float[] features = face[FaceEngine.WIDTH] < SMALLEST * longest ? null : engine.measure();
        if (features == null) {
            mKnown = 0;
            return;
        }
        if (FaceData.compare(mOwner, features) < FaceData.SAME_FACE) {
            mOthers++;
            mKnown = 0;
            mFinder.forgetDirection();
            return;
        }
        mReal = mKnown == 0 ? 0 : mReal;
        if (mRefusePhotos) {
            mReal += Math.max(engine.live(), 0);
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

    private void onTimeout() {
        finish(mPhotos > 0 ? Result.PHOTO : mOthers > 0 ? Result.OTHER_FACE : Result.NOBODY);
    }

    private void finish(Result result) {
        if (!mStopped) {
            close();
            mListener.onResult(this, result);
        }
    }

    private void close() {
        if (mStopped) {
            return;
        }
        mStopped = true;
        mHandler.removeCallbacks(mTimeout);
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
                Log.e(TAG, "models", e);
            }
        }
    }
}
