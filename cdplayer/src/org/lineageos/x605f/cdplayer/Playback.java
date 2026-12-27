/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.cdplayer;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.LocalSocket;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;

/** Plays sectors of the disc from start to end, on its own thread. Pause and seek stop it and start another one. */
final class Playback extends Thread {

    /** Called on the thread of this class, when the sound ended by itself. */
    interface Listener {
        void onEnded(Playback playback, boolean error);
    }

    private static final String TAG = "X605FCdPlayer";
    private static final int RATE = 44100;
    /** One second: what the drive reads ahead waits in the socket of x605f_cdd. */
    private static final int BUFFER = RATE * 4;

    private final int mStart;
    private final int mCount;
    private final Listener mListener;
    private AudioTrack mTrack;
    private LocalSocket mSocket;
    private boolean mStopped;
    private int mPosition;

    Playback(int start, int count, Listener listener) {
        super("Playback");
        mStart = start;
        mCount = count;
        mListener = listener;
        mPosition = start;
    }

    /** The sector that is heard now. */
    synchronized int getPosition() {
        if (mTrack != null) {
            // The head goes back to 0 when the track stops: never go backwards
            mPosition = Math.max(mPosition, mStart + mTrack.getPlaybackHeadPosition() / Disc.FRAMES_PER_SECTOR);
        }
        return Math.min(mPosition, mStart + mCount - 1);
    }

    /** Silent when this returns. The listener is not called. */
    synchronized void end() {
        getPosition();
        mStopped = true;
        if (mTrack != null) {
            mTrack.pause();
            mTrack.flush();
        }
        close();
    }

    synchronized void setVolume(float volume) {
        if (mTrack != null) {
            mTrack.setVolume(volume);
        }
    }

    @Override
    public void run() {
        boolean error = false;
        try {
            play();
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Cannot play the disc", e);
            error = true;
        }
        final boolean ended;
        synchronized (this) {
            getPosition();
            if (mTrack != null) {
                mTrack.release();
                mTrack = null;
            }
            close();
            ended = !mStopped;
        }
        if (ended) {
            mListener.onEnded(this, error);
        }
    }

    private void play() throws IOException {
        final LocalSocket socket = Drive.play(mStart, mCount);
        final AudioTrack track;
        synchronized (this) {
            mSocket = socket;
            if (mStopped) {
                return;
            }
            track = mTrack = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(BUFFER)
                    .build();
            track.play();
        }

        final InputStream input = socket.getInputStream();
        final byte[] buffer = new byte[Disc.BYTES_PER_SECTOR * 8];
        long left = (long) mCount * Disc.BYTES_PER_SECTOR;
        while (left > 0) {
            // Whole frames only
            int size = 0;
            while (size < buffer.length && size < left) {
                final int read = input.read(buffer, size, (int) Math.min(buffer.length - size, left - size));
                if (read <= 0) {
                    throw new IOException("The drive stopped, " + left + " bytes before the end");
                }
                size += read;
            }
            if (track.write(buffer, 0, size) != size) {
                if (isStopped()) {
                    return;
                }
                throw new IOException("The sound stopped");
            }
            left -= size;
        }

        // The end is still in the buffer
        track.stop();
        final int frames = mCount * Disc.FRAMES_PER_SECTOR;
        int last = -1;
        int head;
        while (!isStopped() && (head = track.getPlaybackHeadPosition()) < frames && head != last) {
            last = head;
            getPosition();
            try {
                sleep(200);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private synchronized boolean isStopped() {
        return mStopped;
    }

    private void close() {
        if (mSocket != null) {
            try {
                // Wakes up the thread, which close() alone does not do
                mSocket.shutdownInput();
                mSocket.close();
            } catch (IOException e) {
                Log.d(TAG, "The socket was closed", e);
            }
            mSocket = null;
        }
    }
}
