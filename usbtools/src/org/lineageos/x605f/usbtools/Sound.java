/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Process;
import android.util.Log;

/** The microphone and the speakers of the tablet for the PC, at 48 kHz: the PC and the tablet both like it. */
final class Sound {

    private static final String TAG = "X605FUsbTools";
    private static final int RATE = 48000;
    /** 10 ms of one channel. */
    private static final int PIECE = RATE / 100 * 2;
    static final int MICROPHONE = 1;
    static final int SPEAKERS = 2;

    private final UsbPort mPort;
    private AudioTrack mTrack;
    private volatile boolean mListening;
    private Thread mThread;
    private boolean mClosed;

    Sound(UsbPort port) {
        mPort = port;
    }

    /** What the PC uses now. The microphone is only on while a program on the PC listens. */
    synchronized void setUsed(int used) {
        if (mClosed) {
            return;
        }
        final boolean listen = (used & MICROPHONE) != 0;
        if (listen != mListening) {
            mListening = listen;
            if (listen) {
                final Thread old = mThread;
                mThread = new Thread(() -> record(old), "Microphone");
                mThread.start();
            }
        }
        if ((used & SPEAKERS) != 0 && mTrack == null) {
            final AudioTrack track = createTrack();
            if (track != null) {
                track.play();
                mTrack = track;
            }
        } else if ((used & SPEAKERS) == 0 && mTrack != null) {
            mTrack.pause();
            mTrack.flush();
            mTrack.release();
            mTrack = null;
        }
    }

    private static AudioTrack createTrack() {
        final AudioFormat format = new AudioFormat.Builder().setSampleRate(RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        final int least = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        try {
            return new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(format)
                    // 80 ms at least: the clocks of the PC and of the tablet are never quite the same
                    .setBufferSizeInBytes(Math.max(least, PIECE * 2 * 8))
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
        } catch (UnsupportedOperationException | IllegalArgumentException e) {
            Log.w(TAG, "speakers", e);
            return null;
        }
    }

    /** What the PC plays. What does not fit is lost: late sound would stay late for good. */
    synchronized void play(byte[] sound) {
        if (mTrack != null) {
            mTrack.write(sound, 0, sound.length & ~3, AudioTrack.WRITE_NON_BLOCKING);
        }
    }

    private void record(Thread old) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        try {
            // Never two at once
            if (old != null) {
                old.join();
            }
        } catch (InterruptedException e) {
            return;
        }
        if (!mListening) {
            return;
        }
        final int least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord record = null;
        AcousticEchoCanceler echo = null;
        try {
            // For a call: Android then removes the noise, and what comes out of the speakers
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(least, PIECE * 8));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "the microphone cannot be used");
                return;
            }
            if (AcousticEchoCanceler.isAvailable()) {
                echo = AcousticEchoCanceler.create(record.getAudioSessionId());
                if (echo != null) {
                    echo.setEnabled(true);
                }
            }
            record.startRecording();
            final byte[] sound = new byte[PIECE];
            while (mListening) {
                final int size = record.read(sound, 0, sound.length);
                if (size < 0) {
                    Log.w(TAG, "microphone: error " + size);
                    return;
                }
                mPort.sendSound(sound, size & ~1);
            }
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            Log.w(TAG, "microphone", e);
        } finally {
            if (echo != null) {
                echo.release();
            }
            if (record != null) {
                record.release();
            }
        }
    }

    synchronized void close() {
        setUsed(0);
        mClosed = true;
    }
}
