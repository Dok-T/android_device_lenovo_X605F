/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.preference.PreferenceManager;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.WindowManager;

import java.io.IOException;

/** Keeps the tablet a keyboard, a drive or a webcam, also when the app is not on the screen. */
public class UsbToolsService extends Service {

    static final int MODE_OFF = 0;
    static final int MODE_KEYBOARD = 1;
    static final int MODE_DRIVE = 2;
    static final int MODE_WEBCAM = 3;
    static final int MODE_TABLET = 4;

    static final String KEY_WRITABLE = "writable";
    static final String KEY_FRONT_CAMERA = "front_camera";

    private static final String ACTION_STOP = "stop";
    private static final String EXTRA_MODE = "mode";
    private static final String CHANNEL = "usb";
    private static final String TAG = "X605FUsbTools";

    /** For the screens of the app. Everything here is on the main thread. */
    interface Listener {
        void onUsbChanged();
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static UsbToolsService sService;
    private static Listener sListener;
    private static int sError;

    private UsbPort mPort;
    private Webcam mWebcam;
    private PowerManager.WakeLock mWakeLock;
    /** Changes each time a mode ends. */
    private int mStarts;
    private int mMode;
    private int mLights;
    private boolean mPrecise;
    private boolean mConnected;

    static void start(Context context, int mode, Uri file) {
        sError = 0;
        context.startForegroundService(new Intent(context, UsbToolsService.class)
                .putExtra(EXTRA_MODE, mode)
                .setData(file)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
    }

    static void stop() {
        if (sService != null) {
            sService.end(0);
        }
    }

    static void setListener(Listener listener) {
        sListener = listener;
    }

    static int getMode() {
        return sService == null ? MODE_OFF : sService.mMode;
    }

    static boolean isPcConnected() {
        return sService != null && sService.mConnected;
    }

    static int getLights() {
        return sService == null ? 0 : sService.mLights;
    }

    static boolean isTouchpadPrecise() {
        return sService != null && sService.mPrecise;
    }

    /** Text of the last error, or 0. */
    static int getError() {
        return sError;
    }

    /** With a keyboard on the screen. */
    static boolean isKeyboard(int mode) {
        return mode == MODE_KEYBOARD || mode == MODE_TABLET;
    }

    /** The port when the tablet is a keyboard, or null. */
    static UsbPort getKeyboard() {
        return isKeyboard(getMode()) ? sService.mPort : null;
    }

    private static void changed() {
        if (sListener != null) {
            sListener.onUsbChanged();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sService = this;
        mWakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "X605FUsbTools:pc");
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Android asks for the notification each time, even when the service stops at once
        final int mode = intent == null ? MODE_OFF : intent.getIntExtra(EXTRA_MODE, MODE_OFF);
        if (mode == MODE_OFF) {
            startForeground(1, getNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            end(0);
            return START_NOT_STICKY;
        }
        close();
        mMode = mode;
        startForeground(1, getNotification(), mode == MODE_WEBCAM
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE | ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                : ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        try {
            mPort = new UsbPort(new PortListener());
        } catch (IOException e) {
            Log.w(TAG, "USB daemon", e);
            end(R.string.error_start);
            return START_NOT_STICKY;
        }
        if (isKeyboard(mode)) {
            mPort.startKeyboard(mode == MODE_TABLET);
        } else if (mode == MODE_WEBCAM) {
            mPort.startWebcam();
        } else if (!startDrive(intent.getData())) {
            end(R.string.error_file);
            return START_NOT_STICKY;
        }
        mWakeLock.acquire();
        changed();
        return START_NOT_STICKY;
    }

    private boolean startDrive(Uri uri) {
        final boolean wanted = PreferenceManager.getDefaultSharedPreferences(this).getBoolean(KEY_WRITABLE, false);
        try (ParcelFileDescriptor file = getContentResolver().openFileDescriptor(uri, "r")) {
            if (!OsConstants.S_ISREG(Os.fstat(file.getFileDescriptor()).st_mode)) {
                return false;
            }
            final DiskImage image = DiskImage.read(file.getFileDescriptor());
            if (image.size < DiskImage.MIN_SIZE) {
                return false;
            }
            if (wanted && !image.iso) {
                try (ParcelFileDescriptor writable = getContentResolver().openFileDescriptor(uri, "rw")) {
                    mPort.startDrive(writable.getFileDescriptor(), false, true);
                    return true;
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "the file cannot be written, the PC can only read it", e);
                }
            }
            mPort.startDrive(file.getFileDescriptor(), image.cd, false);
            return true;
        } catch (IOException | ErrnoException | RuntimeException e) {
            Log.w(TAG, "drive", e);
            return false;
        }
    }

    private final class PortListener implements UsbPort.Listener {
        /** The port of a mode that ended has nothing more to say. */
        private final int mStart = mStarts;

        private void post(Runnable action) {
            sMain.post(() -> {
                if (mStart == mStarts) {
                    action.run();
                    changed();
                }
            });
        }

        @Override
        public void onStarted() {
        }

        @Override
        public void onError(String message) {
            Log.w(TAG, "USB daemon: " + message);
            post(() -> end(R.string.error_start));
        }

        @Override
        public void onPcConnected(boolean connected) {
            post(() -> {
                mConnected = connected;
                getSystemService(NotificationManager.class).notify(1, getNotification());
            });
        }

        @Override
        public void onLights(int lights) {
            post(() -> mLights = lights);
        }

        @Override
        public void onTouchpad(boolean precise) {
            post(() -> mPrecise = precise);
        }

        @Override
        public void onWebcam(int width, int height, int speed) {
            post(() -> {
                if (mWebcam == null) {
                    mWebcam = new Webcam(mPort, getSystemService(WindowManager.class).getDefaultDisplay(),
                            () -> post(() -> end(R.string.error_camera)));
                }
                mWebcam.show(PreferenceManager.getDefaultSharedPreferences(UsbToolsService.this)
                        .getBoolean(KEY_FRONT_CAMERA, true), width, height, speed);
            });
        }

        @Override
        public void onClosed() {
            post(() -> end(R.string.error_start));
        }
    }

    private Notification getNotification() {
        final int[] titles = {R.string.app_name, R.string.keyboard, R.string.drive, R.string.webcam, R.string.tablet};
        final PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, UsbToolsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        final PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, UsbToolsService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_usb)
                .setContentTitle(getString(titles[mMode]))
                .setContentText(getString(mConnected ? R.string.connected : R.string.waiting))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
    }

    private void close() {
        mStarts++;
        if (mWebcam != null) {
            mWebcam.close();
            mWebcam = null;
        }
        if (mPort != null) {
            mPort.close();
            mPort = null;
        }
        if (mWakeLock.isHeld()) {
            mWakeLock.release();
        }
        mMode = MODE_OFF;
        mConnected = false;
        mLights = 0;
        mPrecise = false;
    }

    private void end(int error) {
        sError = error;
        close();
        stopForeground(true);
        stopSelf();
        changed();
    }

    @Override
    public void onDestroy() {
        close();
        if (sService == this) {
            sService = null;
        }
        changed();
        super.onDestroy();
    }
}
