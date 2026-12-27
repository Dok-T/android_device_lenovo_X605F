/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.cdplayer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Plays the CD, also when the app is not on the screen. Everything here is on the main thread. */
public class PlayerService extends Service {

    private static final String ACTION_PLAY = "play";
    private static final String ACTION_PAUSE = "pause";
    private static final String ACTION_NEXT = "next";
    private static final String ACTION_PREVIOUS = "previous";
    private static final String ACTION_STOP = "stop";
    private static final String CHANNEL = "cd";
    /** "Previous" goes back to the start of the track after 3 seconds. */
    private static final int RESTART = 3 * Disc.SECTORS_PER_SECOND;

    interface Listener {
        void onPlayerChanged();
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static PlayerService sService;
    private static Listener sListener;
    private static boolean sError;
    private static Disc sNextDisc;
    private static int sNextSector;

    private final AudioManager.OnAudioFocusChangeListener mFocusListener = this::onFocus;
    private final BroadcastReceiver mNoisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // The headphones are gone
            pause();
        }
    };

    private AudioManager mAudio;
    private AudioFocusRequest mFocus;
    private MediaSession mSession;
    private PowerManager.WakeLock mWakeLock;
    private Disc mDisc;
    private Playback mPlayback;
    /** Where to go on after a pause. */
    private int mSector;
    private int mShownTrack = -1;
    private boolean mResume;

    /** Plays from a sector to the end of the disc. */
    static void play(Context context, Disc disc, int sector) {
        sError = false;
        sNextDisc = disc;
        sNextSector = sector;
        context.startForegroundService(new Intent(context, PlayerService.class).setAction(ACTION_PLAY));
    }

    static void setListener(Listener listener) {
        sListener = listener;
    }

    static PlayerService get() {
        return sService;
    }

    static boolean hasError() {
        return sError;
    }

    private static void changed() {
        if (sListener != null) {
            sListener.onPlayerChanged();
        }
    }

    boolean isPlaying() {
        return mPlayback != null;
    }

    /** The sector that is heard, or where it goes on after a pause. */
    int getSector() {
        return mPlayback == null ? mSector : mPlayback.getPosition();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sService = this;
        mAudio = getSystemService(AudioManager.class);
        mFocus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(mFocusListener, sMain)
                .build();
        mWakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "X605FCdPlayer:play");
        mWakeLock.setReferenceCounted(false);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));

        mSession = new MediaSession(this, "X605FCdPlayer");
        mSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                resume();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onSkipToNext() {
                next();
            }

            @Override
            public void onSkipToPrevious() {
                previous();
            }

            @Override
            public void onSeekTo(long position) {
                final int track = mDisc == null ? -1 : mDisc.getTrackAt(getSector());
                if (track >= 0) {
                    seek(mDisc.tracks[track][1] + (int) (position * Disc.SECTORS_PER_SECOND / 1000));
                }
            }

            @Override
            public void onStop() {
                end();
            }
        }, sMain);
        registerReceiver(mNoisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final String action = intent == null ? ACTION_STOP : intent.getAction();
        if (sNextDisc != null) {
            stopSound();
            mDisc = sNextDisc;
            mSector = sNextSector;
            mShownTrack = -1;
            sNextDisc = null;
        }
        // Android asks for the notification each time, even when the service stops at once
        startForeground(1, getNotification());
        if (mDisc == null || ACTION_STOP.equals(action)) {
            end();
        } else if (ACTION_PLAY.equals(action)) {
            resume();
        } else if (ACTION_PAUSE.equals(action)) {
            pause();
        } else if (ACTION_NEXT.equals(action)) {
            next();
        } else if (ACTION_PREVIOUS.equals(action)) {
            previous();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopSound();
        mAudio.abandonAudioFocusRequest(mFocus);
        mWakeLock.release();
        unregisterReceiver(mNoisyReceiver);
        mSession.release();
        sMain.removeCallbacks(mFollow);
        if (sService == this) {
            sService = null;
        }
        changed();
        super.onDestroy();
    }

    void resume() {
        if (mDisc == null || mPlayback != null) {
            return;
        }
        mResume = false;
        if (mAudio.requestAudioFocus(mFocus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            update();
            return;
        }
        startSound();
    }

    void pause() {
        mResume = false;
        stopSound();
        update();
    }

    void seek(int sector) {
        if (mDisc == null) {
            return;
        }
        final boolean playing = mPlayback != null;
        stopSound();
        mSector = sector;
        if (playing) {
            startSound();
        } else {
            update();
        }
    }

    void next() {
        final int track = mDisc == null ? -1 : mDisc.getTrackAt(getSector());
        if (track >= 0 && track < mDisc.tracks.length - 1) {
            seek(mDisc.tracks[track + 1][1]);
        }
    }

    void previous() {
        final int sector = getSector();
        final int track = mDisc == null ? -1 : mDisc.getTrackAt(sector);
        if (track >= 0) {
            final boolean restart = track == 0 || sector - mDisc.tracks[track][1] > RESTART;
            seek(mDisc.tracks[restart ? track : track - 1][1]);
        }
    }

    void end() {
        stopSound();
        mDisc = null;
        stopForeground(true);
        stopSelf();
        changed();
    }

    private void startSound() {
        final int track = mDisc.getTrackAt(mSector);
        if (track < 0) {
            end();
            return;
        }
        mWakeLock.acquire();
        mSession.setActive(true);
        final int count = mDisc.getRun(track) - (mSector - mDisc.tracks[track][1]);
        mPlayback = new Playback(mSector, count, (playback, error) -> sMain.post(() -> onEnded(playback, error)));
        mPlayback.start();
        update();
    }

    private void stopSound() {
        if (mPlayback != null) {
            mPlayback.end();
            mSector = mPlayback.getPosition();
            mPlayback = null;
        }
        mWakeLock.release();
    }

    private void onEnded(Playback playback, boolean error) {
        if (playback != mPlayback) {
            return;
        }
        final int track = mDisc.getTrackAt(playback.getPosition());
        stopSound();
        if (error) {
            sError = true;
            end();
        } else if (track >= 0 && track < mDisc.tracks.length - 1) {
            // Files between the tracks
            mSector = mDisc.tracks[track + 1][1];
            startSound();
        } else {
            end();
        }
    }

    private void onFocus(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                final boolean playing = mPlayback != null || mResume;
                pause();
                mResume = playing;
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (mResume) {
                    resume();
                }
                break;
            default:
                // Android itself lowers the sound for a notification
                break;
        }
    }

    /** The sound goes from one track to the next one by itself: tell it. */
    private final Runnable mFollow = this::follow;

    private void follow() {
        if (mPlayback != null && mDisc.getTrackAt(getSector()) != mShownTrack) {
            update();
        } else if (mPlayback != null) {
            sMain.postDelayed(mFollow, 500);
        }
    }

    private void update() {
        final int sector = getSector();
        mShownTrack = mDisc == null ? -1 : mDisc.getTrackAt(sector);
        if (mShownTrack >= 0) {
            final int[] track = mDisc.tracks[mShownTrack];
            mSession.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.track, track[0]))
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, getString(R.string.app_name))
                    .putLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER, track[0])
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, track[2] * 1000L / Disc.SECTORS_PER_SECOND)
                    .build());
            mSession.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
                            | PlaybackState.ACTION_STOP)
                    .setState(mPlayback != null ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            (sector - track[1]) * 1000L / Disc.SECTORS_PER_SECOND, mPlayback != null ? 1 : 0)
                    .build());
            getSystemService(NotificationManager.class).notify(1, getNotification());
        }
        sMain.removeCallbacks(mFollow);
        if (mPlayback != null) {
            sMain.postDelayed(mFollow, 500);
        }
        changed();
    }

    private Notification getNotification() {
        final boolean playing = mPlayback != null;
        final int track = mDisc == null ? -1 : mDisc.getTrackAt(getSector());
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_disc)
                .setContentTitle(track < 0 ? getString(R.string.app_name)
                        : getString(R.string.track, mDisc.tracks[track][0]))
                .setContentText(getString(R.string.app_name))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, PlayerActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(getAction(R.drawable.ic_previous, R.string.previous, ACTION_PREVIOUS))
                .addAction(playing ? getAction(R.drawable.ic_pause, R.string.pause, ACTION_PAUSE)
                        : getAction(R.drawable.ic_play, R.string.play, ACTION_PLAY))
                .addAction(getAction(R.drawable.ic_next, R.string.next, ACTION_NEXT))
                .addAction(getAction(R.drawable.ic_stop, R.string.stop, ACTION_STOP))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(mSession.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private Notification.Action getAction(int icon, int title, String action) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title),
                PendingIntent.getService(this, 0, new Intent(this, PlayerService.class).setAction(action),
                        PendingIntent.FLAG_IMMUTABLE))
                .build();
    }
}
