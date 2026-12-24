/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;

import java.io.IOException;
import java.util.List;

/** The front camera with small pictures. The callbacks come on the thread that opens it: it needs a looper. */
@SuppressWarnings("deprecation")
final class FrontCamera {

    interface Listener {
        /** The array is used again for a later picture. */
        void onPicture(byte[] nv21, int width, int height);

        /** Another app took the camera, or it failed. */
        void onCameraLost();
    }

    private static final int WIDTH = 640;
    private static final int HEIGHT = 480;

    private final Camera mCamera;
    private final int mOrientation;
    private final Camera.Size mSize;

    private FrontCamera(Camera camera, int orientation) {
        mCamera = camera;
        mOrientation = orientation;
        mSize = chooseSize(camera.getParameters().getSupportedPreviewSizes());
    }

    /**
     * @param texture where to show the pictures, never null
     * @param degrees rotation of the screen, for the pictures in the texture only
     */
    static FrontCamera open(SurfaceTexture texture, int degrees, Listener listener) throws IOException {
        final Camera.CameraInfo info = new Camera.CameraInfo();
        for (int id = 0; id < Camera.getNumberOfCameras(); id++) {
            Camera.getCameraInfo(id, info);
            if (info.facing != Camera.CameraInfo.CAMERA_FACING_FRONT) {
                continue;
            }
            Camera camera = null;
            try {
                camera = Camera.open(id);
                final FrontCamera front = new FrontCamera(camera, info.orientation);
                front.start(texture, degrees, listener);
                return front;
            } catch (RuntimeException | IOException e) {
                if (camera != null) {
                    camera.release();
                }
                throw new IOException("front camera", e);
            }
        }
        throw new IOException("no front camera");
    }

    private static Camera.Size chooseSize(List<Camera.Size> sizes) {
        Camera.Size best = null;
        int distance = Integer.MAX_VALUE;
        for (Camera.Size size : sizes) {
            final int d = Math.abs(size.width - WIDTH) + Math.abs(size.height - HEIGHT);
            if (d < distance) {
                distance = d;
                best = size;
            }
        }
        return best;
    }

    private void start(SurfaceTexture texture, int degrees, Listener listener) throws IOException {
        final Camera.Parameters parameters = mCamera.getParameters();
        parameters.setPreviewSize(mSize.width, mSize.height);
        parameters.setPreviewFormat(ImageFormat.NV21);
        // The slowest minimum speed gives the clearest pictures in a dark room
        int[] speed = null;
        for (int[] range : parameters.getSupportedPreviewFpsRange()) {
            if (range[1] <= 30000 && (speed == null || range[1] > speed[1]
                    || (range[1] == speed[1] && range[0] < speed[0]))) {
                speed = range;
            }
        }
        if (speed != null) {
            parameters.setPreviewFpsRange(speed[0], speed[1]);
        }
        mCamera.setParameters(parameters);
        mCamera.setDisplayOrientation((360 - getRotation(degrees)) % 360);
        mCamera.setPreviewTexture(texture);
        mCamera.setErrorCallback((error, camera) -> listener.onCameraLost());
        final int length = mSize.width * mSize.height * 3 / 2;
        for (int i = 0; i < 2; i++) {
            mCamera.addCallbackBuffer(new byte[length]);
        }
        mCamera.setPreviewCallbackWithBuffer((data, camera) -> {
            if (data != null) {
                listener.onPicture(data, mSize.width, mSize.height);
                camera.addCallbackBuffer(data);
            }
        });
        mCamera.startPreview();
    }

    int getWidth() {
        return mSize.width;
    }

    int getHeight() {
        return mSize.height;
    }

    /** Degrees, clockwise, that put a picture upright on a screen turned by the given degrees. */
    int getRotation(int degrees) {
        return (mOrientation + degrees) % 360;
    }

    void close() {
        mCamera.setPreviewCallbackWithBuffer(null);
        mCamera.setErrorCallback(null);
        mCamera.stopPreview();
        mCamera.release();
    }
}
