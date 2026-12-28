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
 * The connection to x605f_usbd, see daemon/x605f_usbd.c for the messages. The tablet stays a keyboard, a drive,
 * a webcam... as long as it is open: Android gets its USB port back when it closes, even if the app crashes.
 */
final class UsbPort {

    /** Called on a thread of this class. */
    interface Listener {
        /**
         * With this number of webcams: two, one if the port cannot do more, or 0 for the other modes.
         *
         * @param sound whether the PC got a microphone and speakers
         */
        void onStarted(int webcams, boolean sound);

        void onError(String message);

        void onPcConnected(boolean connected);

        void onLights(int lights);

        /** True when the PC wants the fingers, false when it only knows a mouse. */
        void onTouchpad(boolean precise);

        /** The front (0) or the back (1). All 0 when the PC closes this webcam. */
        void onWebcam(int number, int width, int height, int speed);

        /** Bits of Sound: what the PC uses now. */
        void onSoundUsed(int used);

        void onSound(byte[] sound);

        /** True for a controller for Xbox, false for a common one. */
        void onController(boolean xbox);

        void onRumble(int heavy, int light);

        void onMidi(byte[] data);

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
                        listener.onStarted(data[0], data[1] != 0);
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
                    case 'T':
                        listener.onTouchpad(data[0] != 0);
                        break;
                    case 'R':
                        listener.onWebcam(data[0], get16(data, 1), get16(data, 3), get16(data, 5));
                        break;
                    case 'Q':
                        listener.onSoundUsed(data[0]);
                        break;
                    case 'A':
                        listener.onSound(data);
                        break;
                    case 'X':
                        listener.onController(data[0] != 0);
                        break;
                    case 'U':
                        listener.onRumble(data[0] & 0xff, data[1] & 0xff);
                        break;
                    case 'I':
                        listener.onMidi(data);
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

    /** The keyboard comes with a touchpad and a mouse, or with the pen of a graphics tablet. */
    void startKeyboard(boolean tablet) {
        send(tablet ? 'B' : 'H', new byte[0], 0, null);
    }

    /** The daemon keeps its own copy of the file. */
    void startDrive(FileDescriptor file, boolean cd, boolean writable) {
        send('D', new byte[] {(byte) (cd ? 1 : 0), (byte) (writable ? 1 : 0)}, 2, file);
    }

    /** One webcam, both cameras as two webcams, or 0 for the sound alone. */
    void startWebcam(int webcams, boolean sound) {
        send('V', new byte[] {(byte) ((webcams > 0 ? 1 : 0) | (sound ? 2 : 0) | (webcams == 1 ? 4 : 0))}, 1, null);
    }

    void startController(boolean guitar, boolean xbox) {
        send('J', new byte[] {(byte) (guitar ? 7 : 1), (byte) (xbox ? 1 : 0)}, 2, null);
    }

    /** With a keyboard and a mouse. */
    void startMidi() {
        send('Y', new byte[0], 0, null);
    }

    void sendPad(byte[] state) {
        send('X', state, state.length, null);
    }

    void sendMidi(byte[] data) {
        send('I', data, data.length, null);
    }

    void sendSound(byte[] sound, int length) {
        send('A', sound, length, null);
    }

    /** Only with the sound alone. */
    void sendMedia(int key) {
        send('C', new byte[] {(byte) key, (byte) (key >> 8)}, 2, null);
    }

    void sendKeys(byte[] report) {
        send('K', report, report.length, null);
    }

    void sendMouse(int buttons, int x, int y, int wheel, int sideways) {
        send('M', new byte[] {(byte) buttons, (byte) x, (byte) y, (byte) wheel, (byte) sideways}, 5, null);
    }

    void sendFingers(byte[] fingers) {
        send('P', fingers, fingers.length, null);
    }

    void sendPen(int state, int x, int y, int pressure) {
        send('G', new byte[] {(byte) state, (byte) x, (byte) (x >> 8), (byte) y, (byte) (y >> 8), (byte) pressure,
                (byte) (pressure >> 8)}, 7, null);
    }

    /** The first byte is the number of the webcam. */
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
