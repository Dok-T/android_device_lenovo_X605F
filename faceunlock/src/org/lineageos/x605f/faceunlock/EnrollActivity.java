/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.faceunlock;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.face.FaceManager;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Log;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Takes the measures of the owner's face. Settings opens it (config_face_enroll), after the code. */
public class EnrollActivity extends Activity implements TextureView.SurfaceTextureListener {

    private static final String TAG = "X605FFace";
    /** Time between two samples, to get different views. */
    private static final long PAUSE = 500;
    /** Limits of the size of the face, as a share of the shortest side of the picture. */
    private static final float SMALLEST = 0.25f;
    private static final float LARGEST = 0.85f;
    private static final float DARKEST = 45;
    /** Samples from the front before the hint to turn the head. */
    private static final int FROM_THE_FRONT = 4;
    /** Below this mean, the photo check would refuse the owner too often with this camera. */
    private static final float PHOTO_CHECK_WORKS = 0.7f;
    /** Refused faces in a row that show that the first samples were wrong. */
    private static final int START_AGAIN = 5;

    // Names and values of the biometric pages of Settings
    private static final String EXTRA_TOKEN = "hw_auth_token";
    private static final String EXTRA_FINISHED_ENROLL_FACE = "finished_enrolling_face";
    private static final int RESULT_FINISHED = RESULT_FIRST_USER;

    private FaceData mData;
    private RingView mRing;
    private TextureView mPreview;
    private TextView mTitle;
    private TextView mHint;
    private Button mDone;
    private HandlerThread mThread;
    private Handler mWorker;
    private Session mSession;
    private final CancellationSignal mCancel = new CancellationSignal();
    private boolean mAdded;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The light of the screen helps the camera
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
        getWindow().setAttributes(attributes);
        setContentView(R.layout.enroll);
        mData = new FaceData(this);
        mRing = findViewById(R.id.ring);
        mPreview = findViewById(R.id.preview);
        mTitle = findViewById(R.id.title);
        mHint = findViewById(R.id.hint);
        mDone = findViewById(R.id.done);
        mDone.setOnClickListener(view -> finish());
        mThread = new HandlerThread("enroll");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        // The face of another user, such as a work profile, would go to the wrong place
        if (getIntent().getByteArrayExtra(EXTRA_TOKEN) == null
                || getIntent().getIntExtra(Intent.EXTRA_USER_ID, UserHandle.myUserId()) != UserHandle.myUserId()) {
            Log.e(TAG, "enroll: no token, or another user");
            finish();
            return;
        }
        mPreview.setSurfaceTextureListener(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopSession();
        if (!isChangingConfigurations()) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        stopSession();
        if (!mAdded) {
            mCancel.cancel();
        }
        mThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        if (mSession == null && mDone.getVisibility() != View.VISIBLE) {
            mSession = new Session(texture, getWindowManager().getDefaultDisplay().getRotation() * 90);
            mWorker.post(mSession::open);
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        stopSession();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

    private void stopSession() {
        if (mSession != null) {
            mWorker.post(mSession::close);
            mSession = null;
        }
    }

    /** The preview is a square: cut the picture instead of changing its shape. */
    private void fitPreview(int width, int height, int rotation) {
        final float ratio = rotation % 180 == 0 ? (float) width / height : (float) height / width;
        final Matrix matrix = new Matrix();
        matrix.setScale(Math.max(ratio, 1), Math.max(1 / ratio, 1), mPreview.getWidth() / 2f, mPreview.getHeight() / 2f);
        mPreview.setTransform(matrix);
    }

    private void showHint(int text) {
        final CharSequence hint = getText(text);
        if (!hint.equals(mHint.getText().toString())) {
            mHint.setText(hint);
        }
    }

    private void showEnd(int title, int hint) {
        stopSession();
        mTitle.setText(title);
        if (hint == 0) {
            mHint.setText(null);
        } else {
            mHint.setText(hint);
        }
        mDone.setVisibility(View.VISIBLE);
        mDone.requestFocus();
    }

    /** Android keeps the list of the faces: without its agreement, the measures are not used. */
    private void save(List<float[]> samples, float real) {
        stopSession();
        final boolean works = real >= PHOTO_CHECK_WORKS;
        try {
            mData.save(samples, works);
        } catch (IOException e) {
            Log.e(TAG, "save", e);
            showEnd(R.string.enroll_failed, 0);
            return;
        }
        final byte[] token = getIntent().getByteArrayExtra(EXTRA_TOKEN);
        getSystemService(FaceManager.class).enroll(UserHandle.myUserId(), token, mCancel,
                new FaceManager.EnrollmentCallback() {
            @Override
            public void onEnrollmentError(int code, CharSequence message) {
                Log.e(TAG, "enroll: " + code + " " + message);
                mData.delete();
                showEnd(R.string.enroll_failed, 0);
            }

            @Override
            public void onEnrollmentProgress(int remaining) {
                mAdded = true;
                setResult(RESULT_FINISHED, new Intent().putExtra(EXTRA_FINISHED_ENROLL_FACE, true));
                mRing.setProgress(1);
                showEnd(R.string.enroll_done, works ? 0 : R.string.enroll_photos_off);
            }
        }, new int[0]);
    }

    /** Runs on the thread of the camera. */
    private final class Session implements FrontCamera.Listener {

        private final SurfaceTexture mTexture;
        private final int mDegrees;
        private final List<float[]> mLook = new ArrayList<>();
        private final FaceFinder mFinder = new FaceFinder();
        private FrontCamera mCamera;
        private FaceEngine mEngine;
        private boolean mClosed;
        private long mLast;
        private float mReal;
        private int mStrangers;

        Session(SurfaceTexture texture, int degrees) {
            mTexture = texture;
            mDegrees = degrees;
        }

        /** Does something on the screen, unless the session is over. */
        private void show(Runnable action) {
            runOnUiThread(() -> {
                if (mSession == this) {
                    action.run();
                }
            });
        }

        void open() {
            try {
                mEngine = new FaceEngine(EnrollActivity.this);
                mCamera = FrontCamera.open(mTexture, mDegrees, this);
            } catch (IOException e) {
                Log.e(TAG, "enroll", e);
                show(() -> showEnd(R.string.enroll_failed, 0));
                return;
            }
            final int rotation = mCamera.getRotation(mDegrees);
            final int width = mCamera.getWidth();
            final int height = mCamera.getHeight();
            show(() -> fitPreview(width, height, rotation));
        }

        @Override
        public void onCameraLost() {
            show(() -> showEnd(R.string.enroll_failed, 0));
        }

        @Override
        public void onPicture(byte[] nv21, int width, int height) {
            if (mClosed || mLook.size() >= FaceData.SAMPLES || SystemClock.uptimeMillis() - mLast < PAUSE) {
                return;
            }
            // A wrong direction would spoil the sample
            mFinder.forgetDirection();
            final int hint = take(mFinder.find(mEngine, nv21, width, height));
            show(() -> showHint(hint));
            if (mLook.size() < FaceData.SAMPLES) {
                final float progress = (float) mLook.size() / FaceData.SAMPLES;
                show(() -> mRing.setProgress(progress));
            } else {
                final float real = mReal / FaceData.SAMPLES;
                Log.i(TAG, "enrolled, photo check " + real);
                show(() -> save(mLook, real));
            }
        }

        /** Uses the face or says what is wrong with it. */
        private int take(float[] face) {
            if (face == null) {
                return R.string.hint_look;
            }
            final float width = face[FaceEngine.PICTURE_WIDTH];
            final float height = face[FaceEngine.PICTURE_HEIGHT];
            final float size = face[FaceEngine.WIDTH] / Math.min(width, height);
            if (size < SMALLEST) {
                return R.string.hint_closer;
            }
            if (size > LARGEST) {
                return R.string.hint_farther;
            }
            final float x = face[FaceEngine.X] + face[FaceEngine.WIDTH] / 2 - width / 2;
            final float y = face[FaceEngine.Y] + face[FaceEngine.HEIGHT] / 2 - height / 2;
            if (Math.hypot(x, y) > Math.min(width, height) * 0.3f) {
                return R.string.hint_center;
            }
            if (face[FaceEngine.LIGHT] < DARKEST) {
                return R.string.hint_light;
            }
            final float[] features = mEngine.measure();
            if (features == null) {
                return R.string.hint_look;
            }
            if (!mLook.isEmpty() && FaceData.compare(mLook, features) < FaceData.SAME_FACE) {
                if (++mStrangers >= START_AGAIN) {
                    mStrangers = 0;
                    mReal = 0;
                    mLook.clear();
                }
                return R.string.hint_other_face;
            }
            mStrangers = 0;
            mReal += Math.max(mEngine.live(), 0);
            mLook.add(features);
            mLast = SystemClock.uptimeMillis();
            return mLook.size() < FROM_THE_FRONT ? R.string.hint_look : R.string.hint_turn;
        }

        void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            if (mCamera != null) {
                mCamera.close();
            }
            if (mEngine != null) {
                mEngine.close();
            }
        }
    }
}
