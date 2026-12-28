/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.text.TextUtils;
import android.util.Log;
import android.view.WindowManager;

import java.io.FileDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Keeps the tablet a keyboard, a controller, a drive, a webcam... also when the app is not on the screen. */
public class UsbToolsService extends Service {

    static final int MODE_OFF = 0;
    static final int MODE_KEYBOARD = 1;
    static final int MODE_DRIVE = 2;
    static final int MODE_WEBCAM = 3;
    static final int MODE_TABLET = 4;
    static final int MODE_GAMES = 5;
    static final int MODE_GAMEPAD = 6;
    static final int MODE_GUITAR = 7;
    static final int MODE_MUSIC = 8;
    static final int MODE_EDITING = 9;
    static final int MODE_SOUND = 10;
    static final int MODE_SCREEN = 11;
    static final int[] TITLES = {R.string.off, R.string.keyboard, R.string.drive, R.string.webcam, R.string.tablet,
            R.string.games, R.string.gamepad, R.string.guitar, R.string.music, R.string.editing, R.string.sound,
            R.string.screen};
    /** The profiles of the modes with a screen of controls. */
    private static final String[] FAMILIES = {null, null, null, null, null, "games", "gamepad", "guitar", "music",
            "editing", null, null};

    static final String KEY_WRITABLE = "writable";
    static final String KEY_FRONT_CAMERA = "front_camera";
    static final String KEY_TWO_WEBCAMS = "two_webcams";
    static final String KEY_WEBCAM_SOUND = "webcam_sound";
    static final String KEY_XBOX = "xbox";
    /** What the PC sees beside the mode. */
    static final String KEY_WITH_WEBCAM = "with_webcam";
    static final String KEY_WITH_SOUND = "with_sound";
    static final String KEY_WITH_DRIVE = "with_drive";
    static final String KEY_WITH_SCREEN = "with_screen";
    /** The file for KEY_WITH_DRIVE, and its name. */
    static final String KEY_DRIVE_FILE = "drive_file";
    static final String KEY_DRIVE_NAME = "drive_name";

    static final String ACTION_MEDIA = "media";
    static final String EXTRA_KEY = "key";
    private static final String ACTION_STOP = "stop";
    private static final String ACTION_CAMERA = "camera";
    private static final String EXTRA_MODE = "mode";
    private static final String CHANNEL = "usb";
    private static final String TAG = "X605FUsbTools";

    /** For the screens of the app. Everything here is on the main thread. */
    interface Listener {
        void onUsbChanged();

        /** From the music software. */
        default void onMidi(byte[] data) {
        }
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static UsbToolsService sService;
    private static Listener sListener;
    private static int sError;

    private UsbPort mPort;
    private final Webcam[] mWebcams = new Webcam[2];
    /** How many of them the PC sees. */
    private int mCount;
    private boolean mHasDrive;
    private boolean mHasScreen;
    /** True once the PC can see something, so that what is missing is known. */
    private boolean mStarted;
    private Uri mFile;
    private String mPcAddress;
    /** What the PC asked last from the first one: width, height, pictures per second. */
    private int[] mAsked = new int[3];
    private volatile Sound mSound;
    private boolean mXbox;
    private PowerManager.WakeLock mWakeLock;
    /** Changes each time a mode ends. */
    private volatile int mStarts;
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

    /** The same, for a button outside of the app. */
    static PendingIntent getStartIntent(Context context, int mode) {
        return PendingIntent.getForegroundService(context, 0, new Intent(context, UsbToolsService.class)
                .putExtra(EXTRA_MODE, mode), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent getStopIntent(Context context) {
        return PendingIntent.getForegroundService(context, 0, new Intent(context, UsbToolsService.class)
                .setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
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

    /** The family of the profiles of a mode, or null when it has no screen of controls. */
    static String getFamily(int mode) {
        return FAMILIES[mode];
    }

    /** The port when the tablet is a screen of controls, or null. */
    static UsbPort getSurface() {
        return getFamily(getMode()) == null ? null : sService.mPort;
    }

    /** True when the PC sees a controller for Xbox. */
    static boolean isXbox() {
        return sService != null && sService.mXbox;
    }

    /** One when the USB port cannot do two webcams, for example with an older kernel. */
    static int getWebcams() {
        return sService == null ? 0 : sService.mCount;
    }

    /** The PC has the microphone and the speakers of the tablet, and its media keys. */
    static boolean hasSound() {
        return sService != null && sService.mSound != null;
    }

    static boolean hasScreen() {
        return sService != null && sService.mHasScreen;
    }

    /** Of the PC, on the network of the cable. Null before it takes one. */
    static String getPcAddress() {
        return sService == null ? null : sService.mPcAddress;
    }

    /** Of the drive when it is the mode, to start it again. */
    static Uri getFile() {
        return sService == null ? null : sService.mFile;
    }

    private static boolean isOn(Context context, String key, boolean byDefault) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(key, byDefault);
    }

    static boolean wantsWebcams(Context context, int mode) {
        return mode == MODE_WEBCAM || isOn(context, KEY_WITH_WEBCAM, false);
    }

    static boolean wantsSound(Context context, int mode) {
        return mode == MODE_SOUND || isOn(context, KEY_WITH_SOUND, false)
                || (wantsWebcams(context, mode) && isOn(context, KEY_WEBCAM_SOUND, true));
    }

    private static boolean wantsDrive(Context context, int mode) {
        return mode == MODE_DRIVE || isOn(context, KEY_WITH_DRIVE, false);
    }

    private static boolean wantsScreen(Context context, int mode) {
        return mode == MODE_SCREEN || isOn(context, KEY_WITH_SCREEN, false);
    }

    /** The mode and what comes beside it. */
    static String getTitle(Context context) {
        return sService == null ? context.getString(R.string.off) : sService.getTitle();
    }

    private String getTitle() {
        final List<String> names = new ArrayList<>();
        names.add(getString(TITLES[mMode]));
        if (mMode != MODE_WEBCAM && mCount > 0) {
            names.add(getString(R.string.webcam));
        }
        if (mMode != MODE_SOUND && mMode != MODE_WEBCAM && mStarted && mSound != null) {
            names.add(getString(R.string.sound));
        }
        if (mMode != MODE_DRIVE && mHasDrive) {
            names.add(getString(R.string.drive));
        }
        if (mMode != MODE_SCREEN && mHasScreen) {
            names.add(getString(R.string.screen));
        }
        return TextUtils.join(" + ", names);
    }

    /** What did not start, for the user, or an empty text. */
    static String getMissing(Context context) {
        final List<String> names = new ArrayList<>();
        if (sService != null && sService.mStarted) {
            final int mode = sService.mMode;
            if (wantsWebcams(context, mode) && sService.mCount == 0) {
                names.add(context.getString(R.string.webcam));
            }
            if (wantsSound(context, mode) && sService.mSound == null) {
                names.add(context.getString(R.string.sound));
            }
            if (wantsDrive(context, mode) && !sService.mHasDrive) {
                names.add(context.getString(R.string.drive));
            }
            if (wantsScreen(context, mode) && !sService.mHasScreen) {
                names.add(context.getString(R.string.screen));
            }
        }
        return TextUtils.join(", ", names);
    }

    static boolean isFrontCamera(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_FRONT_CAMERA, true);
    }

    /** The other camera films. The PC keeps the same webcam open: it only sees another picture. */
    static void switchCamera(Context context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putBoolean(KEY_FRONT_CAMERA, !isFrontCamera(context)).apply();
        if (sService != null && sService.mCount == 1 && sService.mAsked[0] > 0) {
            sService.show(0, sService.mAsked);
        }
        changed();
    }

    private void show(int number, int[] asked) {
        final boolean front = mCount > 1 ? number == 0 : isFrontCamera(this);
        mWebcams[number].show(front, asked[0], asked[1], asked[2]);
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

    /** Android 15 gives the camera and the microphone only to a service that says so, and only with their permissions. */
    private int getForegroundType(int mode) {
        int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        if (wantsWebcams(this, mode)
                && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        }
        if (wantsSound(this, mode)
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        }
        return type;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CAMERA.equals(intent.getAction()) && mMode != MODE_OFF) {
            switchCamera(this);
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_MEDIA.equals(intent.getAction()) && mMode != MODE_OFF) {
            if (mSound != null) {
                mPort.sendMedia(intent.getIntExtra(EXTRA_KEY, 0));
            }
            return START_NOT_STICKY;
        }
        // Android asks for the notification each time, even when the service stops at once
        final int mode = intent == null ? MODE_OFF : intent.getIntExtra(EXTRA_MODE, MODE_OFF);
        if (mode == MODE_OFF) {
            startForeground(1, getNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            end(0);
            return START_NOT_STICKY;
        }
        close();
        mMode = mode;
        startForeground(1, getNotification(), getForegroundType(mode));
        try {
            mPort = new UsbPort(new PortListener());
        } catch (IOException e) {
            Log.w(TAG, "USB daemon", e);
            end(R.string.error_start);
            return START_NOT_STICKY;
        }
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        final boolean sound = wantsSound(this, mode);
        if (sound) {
            mSound = new Sound(mPort);
        }
        if (mode == MODE_DRIVE) {
            mFile = intent.getData();
        }
        sendBeside(mode, sound);
        if (isKeyboard(mode) || mode == MODE_GAMES) {
            mPort.startKeyboard(mode == MODE_TABLET);
        } else if (mode == MODE_GAMEPAD || mode == MODE_GUITAR) {
            mPort.startController(mode == MODE_GUITAR, preferences.getBoolean(KEY_XBOX, true));
        } else if (mode == MODE_MUSIC || mode == MODE_EDITING) {
            mPort.startMidi();
        } else if (mode == MODE_WEBCAM || mode == MODE_SOUND) {
            mPort.startWebcam(!wantsWebcams(this, mode) ? 0 : preferences.getBoolean(KEY_TWO_WEBCAMS, true) ? 2 : 1,
                    sound);
        } else if (mode == MODE_SCREEN) {
            mPort.startScreen();
        } else if (!openDrive(mFile, mPort::startDrive)) {
            end(R.string.error_file);
            return START_NOT_STICKY;
        }
        mWakeLock.acquire();
        changed();
        MediaWidget.update(this);
        return START_NOT_STICKY;
    }

    /** Nothing to say for a mode alone: what the daemon does by itself. */
    private void sendBeside(int mode, boolean sound) {
        int what = 0;
        // startWebcam() says both itself
        if (mode != MODE_WEBCAM && mode != MODE_SOUND) {
            if (wantsWebcams(this, mode)) {
                what |= UsbPort.WEBCAMS | (isOn(this, KEY_TWO_WEBCAMS, true) ? 0 : UsbPort.ONE_WEBCAM);
            }
            if (sound) {
                what |= UsbPort.SOUND;
            }
        }
        if (wantsScreen(this, mode) && mode != MODE_SCREEN) {
            what |= UsbPort.SCREEN;
        }
        if (Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) != 0) {
            what |= UsbPort.KEEP_ADB;
        }
        final int others = what;
        final String file = PreferenceManager.getDefaultSharedPreferences(this).getString(KEY_DRIVE_FILE, null);
        final boolean drive = mode != MODE_DRIVE && isOn(this, KEY_WITH_DRIVE, false) && file != null
                && openDrive(Uri.parse(file), (open, cd, writable) -> mPort.sendBeside(others | UsbPort.DRIVE
                        | (cd ? UsbPort.CD : 0) | (writable ? UsbPort.WRITABLE : 0), open));
        if (!drive && others != 0) {
            mPort.sendBeside(others, null);
        }
    }

    private interface DriveUser {
        void use(FileDescriptor file, boolean cd, boolean writable);
    }

    /** The file is only open during the call. */
    private boolean openDrive(Uri uri, DriveUser user) {
        final boolean wanted = isOn(this, KEY_WRITABLE, false);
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
                    user.use(writable.getFileDescriptor(), false, true);
                    return true;
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "the file cannot be written, the PC can only read it", e);
                }
            }
            user.use(file.getFileDescriptor(), image.cd, false);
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
        public void onStarted(int webcams, boolean sound, boolean drive, boolean screen) {
            post(() -> {
                mStarted = true;
                mCount = webcams;
                mHasDrive = drive;
                mHasScreen = screen;
                if (!sound && mSound != null) {
                    mSound.close();
                    mSound = null;
                }
                getSystemService(NotificationManager.class).notify(1, getNotification());
                MediaWidget.update(UsbToolsService.this);
            });
        }

        @Override
        public void onPcAddress(String address) {
            post(() -> mPcAddress = address);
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
                MediaWidget.update(UsbToolsService.this);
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
        public void onWebcam(int number, int width, int height, int speed) {
            post(() -> {
                if (mWebcams[0] == null) {
                    for (int i = 0; i < mWebcams.length; i++) {
                        mWebcams[i] = new Webcam(mPort, i, getSystemService(WindowManager.class).getDefaultDisplay(),
                                () -> post(() -> end(R.string.error_camera)));
                    }
                    mWebcams[0].setOther(mWebcams[1]);
                    mWebcams[1].setOther(mWebcams[0]);
                }
                final int[] asked = {width, height, speed};
                if (number == 0) {
                    mAsked = asked;
                }
                show(number, asked);
            });
        }

        @Override
        public void onSoundUsed(int used) {
            post(() -> {
                if (mSound != null) {
                    mSound.setUsed(used);
                }
            });
        }

        /** Not on the main thread: a hundred times each second. */
        @Override
        public void onSound(byte[] data) {
            final Sound sound = mSound;
            if (sound != null && mStart == mStarts) {
                sound.play(data);
            }
        }

        @Override
        public void onController(boolean xbox) {
            post(() -> mXbox = xbox);
        }

        @Override
        public void onRumble(int heavy, int light) {
            sMain.post(() -> {
                final Vibrator vibrator = getSystemService(Vibrator.class);
                final int strength = Math.max(heavy, light);
                if (mStart != mStarts || strength == 0) {
                    vibrator.cancel();
                } else {
                    // The game says when it stops, but it may crash
                    vibrator.vibrate(VibrationEffect.createOneShot(5000, strength));
                }
            });
        }

        @Override
        public void onMidi(byte[] data) {
            sMain.post(() -> {
                if (mStart == mStarts && sListener != null) {
                    sListener.onMidi(data);
                }
            });
        }

        @Override
        public void onClosed() {
            post(() -> end(R.string.error_start));
        }
    }

    private Notification getNotification() {
        final PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, UsbToolsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        final Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_usb)
                .setContentTitle(mMode == MODE_OFF ? getString(R.string.app_name) : getTitle())
                .setContentText(getString(mConnected ? R.string.connected : R.string.waiting))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false);
        final boolean camera = mCount == 1;
        if (mSound != null) {
            // The template of a music player shows the icons, five at most
            builder.setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
                    .addAction(getMediaAction(R.drawable.ic_previous, R.string.media_previous, MediaKeys.PREVIOUS))
                    .addAction(getMediaAction(R.drawable.ic_play_pause, R.string.media_play, MediaKeys.PLAY_PAUSE))
                    .addAction(getMediaAction(R.drawable.ic_next, R.string.media_next, MediaKeys.NEXT));
            if (!camera) {
                builder.addAction(getMediaAction(R.drawable.ic_mute, R.string.media_mute, MediaKeys.MUTE));
            }
        }
        builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_power),
                getString(R.string.stop), getStopIntent(this)).build());
        if (camera) {
            // To change it without leaving the screen of another app
            final PendingIntent other = PendingIntent.getService(this, 0,
                    new Intent(this, UsbToolsService.class).setAction(ACTION_CAMERA), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            builder.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_camera), getString(R.string.switch_camera), other).build());
        }
        return builder.build();
    }

    private Notification.Action getMediaAction(int icon, int title, int key) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title),
                MediaKeys.getIntent(this, key)).build();
    }

    private void close() {
        mStarts++;
        for (int i = 0; i < mWebcams.length; i++) {
            if (mWebcams[i] != null) {
                mWebcams[i].close();
                mWebcams[i] = null;
            }
        }
        if (mSound != null) {
            mSound.close();
            mSound = null;
        }
        if (mMode == MODE_GAMEPAD || mMode == MODE_GUITAR) {
            getSystemService(Vibrator.class).cancel();
        }
        if (mPort != null) {
            mPort.close();
            mPort = null;
        }
        if (mWakeLock.isHeld()) {
            mWakeLock.release();
        }
        mMode = MODE_OFF;
        mAsked = new int[3];
        mConnected = false;
        mLights = 0;
        mPrecise = false;
        mXbox = false;
        mCount = 0;
        mStarted = mHasDrive = mHasScreen = false;
        mPcAddress = null;
        mFile = null;
    }

    private void end(int error) {
        sError = error;
        close();
        stopForeground(true);
        stopSelf();
        changed();
        MediaWidget.update(this);
    }

    @Override
    public void onDestroy() {
        close();
        if (sService == this) {
            sService = null;
        }
        changed();
        MediaWidget.update(this);
        super.onDestroy();
    }
}
