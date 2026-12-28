/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Sends the pictures of a camera to the PC, as JPEG. */
@SuppressWarnings("deprecation")
final class Webcam {

    private static final String TAG = "X605FUsbTools";
    private static final int QUALITY = 80;

    /** The array of the JPEG is used again without a copy. */
    private static final class Jpeg extends ByteArrayOutputStream {
        Jpeg() {
            super(256 * 1024);
        }

        /** The daemon wants the number of the webcam before the picture. */
        void start(int number) {
            reset();
            write(number);
        }

        byte[] getArray() {
            return buf;
        }
    }

    /** Between two sizes, a PC closes the webcam for a few milliseconds: the camera stays ours. */
    private static final int RELEASE_DELAY = 1000;
    private static final int RETRY_DELAY = 500;
    private static final int TRIES = 20;

    private final HandlerThread mThread = new HandlerThread("Webcam");
    private final Handler mHandler;
    private final Jpeg mJpeg = new Jpeg();
    private final UsbPort mPort;
    private final int mNumber;
    private final Display mDisplay;
    private final Runnable mOnLost;
    private final Camera.CameraInfo mInfo = new Camera.CameraInfo();
    private SurfaceTexture mTexture;
    private Camera mCamera;
    private int mQuality;
    /** The other camera: the tablet may not be able to use both at once. */
    private Webcam mOther;
    /** True while the pictures come. */
    private volatile boolean mRunning;
    /** The other camera has the place: try again when it stops. */
    private Runnable mLater;

    /** One for all the sizes that the PC asks: two of them would take the camera from each other. */
    Webcam(UsbPort port, int number, Display display, Runnable onLost) {
        mPort = port;
        mNumber = number;
        mDisplay = display;
        mOnLost = onLost;
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
    }

    void setOther(Webcam other) {
        mOther = other;
    }

    /** The PC opens the webcam, or closes it when all is 0. Only its last word counts. */
    void show(boolean front, int width, int height, int speed) {
        mHandler.removeCallbacksAndMessages(null);
        if (width == 0) {
            mHandler.post(() -> {
                mLater = null;
                pause();
                if (mOther != null) {
                    mOther.wake();
                }
            });
            mHandler.postDelayed(this::release, RELEASE_DELAY);
        } else {
            mHandler.post(() -> open(front, width, height, speed, TRIES));
        }
    }

    /** The other camera stopped. */
    private void wake() {
        mHandler.post(() -> {
            final Runnable later = mLater;
            mLater = null;
            if (later != null) {
                later.run();
            }
        });
    }

    private void open(boolean front, int width, int height, int speed, int tries) {
        final int facing = front ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
        mLater = null;
        try {
            pause();
            if (mCamera != null && mInfo.facing != facing) {
                release();
            }
            for (int id = 0; mCamera == null && id < Camera.getNumberOfCameras(); id++) {
                Camera.getCameraInfo(id, mInfo);
                if (mInfo.facing == facing) {
                    mCamera = Camera.open(id);
                }
            }
            if (mCamera != null) {
                // Another app took the camera, for example to unlock the tablet with the face
                mCamera.setErrorCallback((error, camera) -> {
                    Log.w(TAG, "webcam: error " + error);
                    retry(front, width, height, speed, TRIES);
                });
                start(mInfo, width, height, speed);
                return;
            }
            Log.w(TAG, "no camera");
        } catch (RuntimeException | IOException e) {
            Log.w(TAG, "webcam", e);
        }
        retry(front, width, height, speed, tries - 1);
    }

    private void retry(boolean front, int width, int height, int speed, int tries) {
        release();
        if (mOther != null && mOther.mRunning) {
            // The one that the PC opened last films. Without this, they would take the place from each other for ever
            Log.w(TAG, "webcam " + mNumber + ": the tablet films with the other camera");
            mLater = () -> open(front, width, height, speed, TRIES);
        } else if (tries == 0) {
            mOnLost.run();
        } else {
            mHandler.postDelayed(() -> open(front, width, height, speed, tries), RETRY_DELAY);
        }
    }

    private void start(Camera.CameraInfo info, int width, int height, int speed) throws IOException {
        final Camera.Parameters parameters = mCamera.getParameters();
        parameters.setPreviewSize(width, height);
        parameters.setPreviewFormat(ImageFormat.NV21);
        // The fastest speed that the PC can take, and as slow as the camera wants in a dark room
        int[] best = null;
        for (int[] range : parameters.getSupportedPreviewFpsRange()) {
            if (range[1] <= speed * 1000 && (best == null || range[1] > best[1]
                    || (range[1] == best[1] && range[0] < best[0]))) {
                best = range;
            }
        }
        if (best != null) {
            parameters.setPreviewFpsRange(best[0], best[1]);
        }
        if (parameters.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
            parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
        }
        mCamera.setParameters(parameters);
        mQuality = QUALITY;
        mTexture = new SurfaceTexture(0);
        mCamera.setPreviewTexture(mTexture);
        for (int i = 0; i < 3; i++) {
            mCamera.addCallbackBuffer(new byte[width * height * 3 / 2]);
        }
        final long interval = 1000000000L / speed * 9 / 10;
        final long[] last = {0};
        mCamera.setPreviewCallbackWithBuffer((data, camera) -> {
            final long now = System.nanoTime();
            if (data == null) {
                return;
            }
            if (now - last[0] >= interval) {
                last[0] = now;
                send(data, width, height, info);
            }
            camera.addCallbackBuffer(data);
        });
        mCamera.startPreview();
        mRunning = true;
    }

    private void send(byte[] data, int width, int height, Camera.CameraInfo info) {
        if (isUpsideDown(info)) {
            turn(data, width * height);
        }
        final Rect all = new Rect(0, 0, width, height);
        mJpeg.start(mNumber);
        new YuvImage(data, ImageFormat.NV21, width, height, null).compressToJpeg(all, mQuality, mJpeg);
        // The daemon tells the PC that a picture never has more than one byte for each point
        if (mJpeg.size() - 1 > width * height) {
            mQuality = Math.max(mQuality - 10, 10);
            return;
        }
        mPort.sendPicture(mJpeg.getArray(), mJpeg.size());
    }

    /** The pictures of the camera are upright in one of the two landscape positions of the tablet. */
    private boolean isUpsideDown(Camera.CameraInfo info) {
        final int degrees;
        switch (mDisplay.getRotation()) {
            case Surface.ROTATION_90:
                degrees = 90;
                break;
            case Surface.ROTATION_180:
                degrees = 180;
                break;
            case Surface.ROTATION_270:
                degrees = 270;
                break;
            default:
                degrees = 0;
                break;
        }
        final int turn = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? info.orientation + degrees : info.orientation - degrees + 360;
        return turn % 360 == 180;
    }

    /** Turns an NV21 picture by 180 degrees. */
    static void turn(byte[] data, int points) {
        for (int i = 0, j = points - 1; i < j; i++, j--) {
            final byte b = data[i];
            data[i] = data[j];
            data[j] = b;
        }
        for (int i = points, j = points * 3 / 2 - 2; i < j; i += 2, j -= 2) {
            final byte v = data[i];
            final byte u = data[i + 1];
            data[i] = data[j];
            data[i + 1] = data[j + 1];
            data[j] = v;
            data[j + 1] = u;
        }
    }

    private void pause() {
        mRunning = false;
        if (mCamera != null) {
            mCamera.setPreviewCallbackWithBuffer(null);
            mCamera.stopPreview();
        }
        if (mTexture != null) {
            mTexture.release();
            mTexture = null;
        }
    }

    private void release() {
        if (mCamera != null) {
            mCamera.setErrorCallback(null);
            pause();
            mCamera.release();
            mCamera = null;
        }
    }

    void close() {
        mHandler.removeCallbacksAndMessages(null);
        mHandler.post(this::release);
        mThread.quitSafely();
    }
}
