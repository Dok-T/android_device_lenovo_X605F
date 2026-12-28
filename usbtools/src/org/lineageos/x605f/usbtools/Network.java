/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import java.io.Closeable;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/**
 * A program that is reached over Wi-Fi. It connects again by itself when the link breaks. All what it says arrives on
 * the main thread, so the subclasses need no locks.
 */
abstract class Network extends Remote {

    private static final String TAG = "UsbToolsNetwork";
    private static final int RETRY_MS = 3000;

    interface Work {
        void run() throws IOException;
    }

    final String mHost;
    final int mPort;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mOnChanged;
    private HandlerThread mSender;
    private Handler mSend;
    private volatile Thread mReader;
    private volatile boolean mStarted;
    private Closeable mLink;
    private boolean mConnected;
    private String mError;

    Network(String host, int port, Runnable onChanged) {
        mHost = host;
        mPort = port;
        mOnChanged = onChanged;
    }

    /** Opens the link and reads from it until it breaks. Not on the main thread. */
    abstract void read() throws IOException;

    @Override
    void start() {
        if (mStarted || mHost.isEmpty()) {
            return;
        }
        mStarted = true;
        mError = null;
        mSender = new HandlerThread("NetworkSend");
        mSender.start();
        mSend = new Handler(mSender.getLooper());
        mReader = new Thread("NetworkRead") {
            @Override
            public void run() {
                while (mStarted && mReader == this) {
                    try {
                        read();
                    } catch (IOException e) {
                        Log.i(TAG, "link: " + e);
                    }
                    onMain(() -> setConnected(false));
                    try {
                        sleep(RETRY_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        };
        mReader.start();
    }

    @Override
    void stop() {
        if (!mStarted) {
            return;
        }
        mStarted = false;
        final Closeable link;
        synchronized (this) {
            mReader.interrupt();
            mReader = null;
            link = mLink;
        }
        // What was sent before, a button that goes up for example, still goes out
        mSend.post(() -> close(link));
        mSender.quitSafely();
        mConnected = false;
    }

    /** The one that {@link #stop} closes: only that ends a read. */
    final void setLink(Closeable link) throws IOException {
        synchronized (this) {
            if (Thread.currentThread() == mReader) {
                mLink = link;
                return;
            }
        }
        link.close();
        throw new IOException("stopped");
    }

    private static void close(Closeable link) {
        if (link != null) {
            try {
                link.close();
            } catch (IOException e) {
                Log.i(TAG, "close: " + e);
            }
        }
    }

    final void onMain(Runnable action) {
        mMain.post(() -> {
            if (mStarted) {
                action.run();
            }
        });
    }

    final void onSender(Work work) {
        if (mStarted) {
            mSend.post(() -> {
                try {
                    work.run();
                } catch (IOException e) {
                    Log.i(TAG, "send: " + e);
                }
            });
        }
    }

    final void changed() {
        mOnChanged.run();
    }

    final void setConnected(boolean connected) {
        if (mConnected != connected) {
            mConnected = connected;
            changed();
        }
    }

    final boolean isConnected() {
        return mConnected;
    }

    /** Why it cannot work until the user changes something, or null. */
    final String getError() {
        return mError;
    }

    final void setError(String error) {
        mError = error;
        changed();
    }

    /** The address of the tablet, that some programs ask for. */
    static String getOwnAddress() {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            Log.w(TAG, "address", e);
        }
        return "";
    }
}
