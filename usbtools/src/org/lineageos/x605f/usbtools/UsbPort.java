/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The connection to x605f_usbd, see daemon/x605f_usbd.c for the messages. The tablet stays a keyboard, a drive
 * or a webcam as long as it is open: Android gets its USB port back when it closes, even if the app crashes.
 */
final class UsbPort {

    /** Called on a thread of this class. */
    interface Listener {
        void onStarted();

        void onError(String message);

        void onPcConnected(boolean connected);

        void onLights(int lights);

        /** All 0 when the PC closes the webcam. */
        void onWebcam(int width, int height, int speed);

        void onClosed();
    }

    private static final String TAG = "X605FUsbTools";

    private final LocalSocket mSocket = new LocalSocket();
    private final OutputStream mOutput;
    private volatile boolean mClosed;

    UsbPort(Listener listener) throws IOException {
        mSocket.connect(new LocalSocketAddress("x605f_usbd", LocalSocketAddress.Namespace.RESERVED));
        mOutput = mSocket.getOutputStream();
        final DataInputStream input = new DataInputStream(mSocket.getInputStream());
        new Thread(() -> read(input, listener), "UsbPort").start();
    }

    private void read(DataInputStream input, Listener listener) {
        try {
            while (true) {
                final int type = input.readUnsignedByte();
                final byte[] data = new byte[input.readInt()];
                input.readFully(data);
                switch (type) {
                    case 'O':
                        listener.onStarted();
                        break;
                    case 'E':
                        listener.onError(new String(data, StandardCharsets.UTF_8));
                        break;
                    case 'S':
                        listener.onPcConnected(data[0] != 0);
                        break;
                    case 'L':
                        listener.onLights(data[0]);
                        break;
                    case 'R':
                        listener.onWebcam(get16(data, 0), get16(data, 2), get16(data, 4));
                        break;
                    default:
                        break;
                }
            }
        } catch (EOFException e) {
            // The daemon or this app closed it
        } catch (IOException e) {
            if (!mClosed) {
                Log.w(TAG, "USB daemon", e);
            }
        }
        if (!mClosed) {
            listener.onClosed();
        }
    }

    private static int get16(byte[] data, int at) {
        return (data[at] & 0xff) << 8 | (data[at + 1] & 0xff);
    }

    void startKeyboard() {
        send('H', new byte[0], 0, null);
    }

    /** The daemon keeps its own copy of the file. */
    void startDrive(FileDescriptor file, boolean cd, boolean writable) {
        send('D', new byte[] {(byte) (cd ? 1 : 0), (byte) (writable ? 1 : 0)}, 2, file);
    }

    void startWebcam() {
        send('V', new byte[0], 0, null);
    }

    void sendKeys(byte[] report) {
        send('K', report, report.length, null);
    }

    void sendMouse(int buttons, int x, int y, int wheel) {
        send('M', new byte[] {(byte) buttons, (byte) x, (byte) y, (byte) wheel}, 4, null);
    }

    void sendPicture(byte[] jpeg, int length) {
        send('F', jpeg, length, null);
    }

    private synchronized void send(char type, byte[] data, int length, FileDescriptor file) {
        final byte[] head = {(byte) type, (byte) (length >> 24), (byte) (length >> 16), (byte) (length >> 8),
                (byte) length};
        try {
            if (file != null) {
                mSocket.setFileDescriptorsForSend(new FileDescriptor[] {file});
            }
            mOutput.write(head);
            if (file != null) {
                mSocket.setFileDescriptorsForSend(null);
            }
            mOutput.write(data, 0, length);
        } catch (IOException e) {
            if (!mClosed) {
                Log.w(TAG, "USB daemon", e);
            }
        }
    }

    void close() {
        mClosed = true;
        try {
            // Wakes up the thread that reads
            mSocket.shutdownInput();
            mSocket.shutdownOutput();
        } catch (IOException e) {
            // Already closed on the other side
        }
        try {
            mSocket.close();
        } catch (IOException e) {
            Log.w(TAG, "USB daemon", e);
        }
    }
}
