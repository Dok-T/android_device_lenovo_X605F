/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Open Sound Control over UDP: REAPER, Ardour, Resolume, QLab, TouchDesigner... The action is the address itself,
 * {@code osc:/track/1/volume}. After an equals sign comes a fixed value, {@code osc:/action=40044}; without one a
 * button sends 1 and then 0. What the program sends back to the same address lights the button or moves the fader.
 */
final class Osc extends Network {

    /** Where the program sends its answers. */
    static final int OWN_PORT = 9000;
    private static final String PREFIX = "osc:";
    private static final int SILENCE_MS = 5000;
    /** Bundles in a bundle. The programs send one, or two. */
    private static final int MAX_DEPTH = 8;

    /** The first messages tell the program what we want to know. */
    private final String[] mFirst;
    private final Map<String, Float> mValues = new HashMap<>();
    private final Map<String, String> mTexts = new HashMap<>();
    private volatile InetAddress mAddress;
    private volatile DatagramSocket mSocket;

    Osc(String host, int port, String[] first, Runnable onChanged) {
        super(host, port, onChanged);
        mFirst = first;
    }

    private static String getPath(String action) {
        final int equals = action.indexOf('=');
        return action.substring(PREFIX.length(), equals < 0 ? action.length() : equals);
    }

    @Override
    boolean knows(String action) {
        return action.startsWith(PREFIX + "/") && action.indexOf('|') < 0;
    }

    @Override
    void press(String action, boolean down) {
        final int equals = action.indexOf('=');
        if (equals < 0) {
            mValues.computeIfPresent(getPath(action), (path, old) -> down ? 1f : 0f);
            send(getPath(action), down ? 1f : 0f);
        } else if (down) {
            send(getPath(action), parse(action.substring(equals + 1)));
        }
    }

    private static Object parse(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            try {
                return Float.valueOf(value);
            } catch (NumberFormatException other) {
                return value;
            }
        }
    }

    @Override
    void move(String action, float value) {
        mValues.put(getPath(action), value);
        send(getPath(action), value);
    }

    @Override
    void turn(String action, int steps) {
        send(getPath(action), (float) steps);
    }

    @Override
    int getLight(String action) {
        final Float value = mValues.get(getPath(action));
        return value == null ? UNKNOWN : value > 0 ? ON : OFF;
    }

    @Override
    float getValue(String action) {
        final Float value = mValues.get(getPath(action));
        return value == null ? UNKNOWN : Math.max(0, Math.min(1, value));
    }

    @Override
    float getMeter(String action) {
        // The names of REAPER and of Ardour
        final Float value = mValues.get(getPath(action).replace("/volume", "/vu").replace("/fader", "/meter"));
        return value == null ? 0 : Math.max(0, Math.min(1, value));
    }

    @Override
    String getText(String action) {
        return mTexts.get(getPath(action));
    }

    // The messages: address, types, values, each a multiple of four bytes

    static byte[] write(String path, Object value) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writeText(out, path);
            if (value instanceof Integer) {
                writeText(out, ",i");
                out.writeInt((Integer) value);
            } else if (value instanceof Float) {
                writeText(out, ",f");
                out.writeFloat((Float) value);
            } else {
                writeText(out, ",s");
                writeText(out, (String) value);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return bytes.toByteArray();
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.write(bytes);
        // One zero at least
        out.write(new byte[4 - bytes.length % 4]);
    }

    private static String readText(DataInputStream in) throws IOException {
        final ByteArrayOutputStream text = new ByteArrayOutputStream();
        final byte[] four = new byte[4];
        do {
            in.readFully(four);
            for (byte value : four) {
                if (value != 0) {
                    text.write(value);
                }
            }
        } while (four[3] != 0);
        return new String(text.toByteArray(), StandardCharsets.UTF_8);
    }

    void onPacket(byte[] data, int from, int size) throws IOException {
        onPacket(data, from, size, 0);
    }

    /** Only the first number and the first text of a message count. */
    private void onPacket(byte[] data, int from, int size, int depth) throws IOException {
        final DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, from, size));
        final String path = readText(in);
        if (path.equals("#bundle")) {
            if (depth == MAX_DEPTH) {
                return;
            }
            for (int at = from + 16; at + 4 <= from + size;) {
                final int length = (data[at] & 0xff) << 24 | (data[at + 1] & 0xff) << 16 | (data[at + 2] & 0xff) << 8
                        | data[at + 3] & 0xff;
                if (length <= 0 || length > from + size - at - 4) {
                    return;
                }
                onPacket(data, at + 4, length, depth + 1);
                at += 4 + length;
            }
            return;
        }
        final String types = readText(in);
        Float number = null;
        String text = null;
        for (int i = 1; i < types.length(); i++) {
            Float value = null;
            switch (types.charAt(i)) {
                case 'i':
                    value = (float) in.readInt();
                    break;
                case 'f':
                    value = in.readFloat();
                    break;
                case 'h':
                case 't':
                    value = (float) in.readLong();
                    break;
                case 'd':
                    value = (float) in.readDouble();
                    break;
                case 'T':
                    value = 1f;
                    break;
                case 'F':
                    value = 0f;
                    break;
                case 's':
                    final String word = readText(in);
                    text = text == null ? word : text;
                    break;
                default:
                    // A type of unknown length: the rest cannot be read
                    i = types.length();
                    break;
            }
            number = number == null ? value : number;
        }
        final Float newNumber = number;
        final String newText = text;
        onMain(() -> {
            if (newNumber != null) {
                mValues.put(path, newNumber);
            }
            if (newText != null) {
                mTexts.put(path, newText);
            }
            setConnected(true);
            changed();
        });
    }

    private void send(String path, Object value) {
        onSender(() -> {
            final DatagramSocket socket = mSocket;
            if (socket != null) {
                final byte[] data = write(path, value);
                socket.send(new DatagramPacket(data, data.length, mAddress, mPort));
            }
        });
    }

    private void sendFirst() {
        for (String message : mFirst) {
            final int equals = message.indexOf('=');
            send(equals < 0 ? message : message.substring(0, equals),
                    equals < 0 ? Integer.valueOf(1) : parse(message.substring(equals + 1)));
        }
    }

    @Override
    void read() throws IOException {
        try (DatagramSocket socket = new DatagramSocket(null)) {
            setLink(socket);
            // The link of the page before may still be on its way out
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(OWN_PORT));
            mAddress = InetAddress.getByName(mHost);
            mSocket = socket;
            socket.setSoTimeout(SILENCE_MS);
            sendFirst();
            boolean silent = false;
            final byte[] data = new byte[65536];
            final DatagramPacket packet = new DatagramPacket(data, data.length);
            while (true) {
                packet.setLength(data.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    // UDP does not say whether the program is there: ask again, and it answers or not
                    if (mFirst.length > 0) {
                        if (silent) {
                            onMain(() -> setConnected(false));
                        }
                        silent = true;
                        sendFirst();
                    }
                    continue;
                }
                // REAPER answers from another port than the one where it listens
                if (!packet.getAddress().equals(mAddress)) {
                    continue;
                }
                silent = false;
                try {
                    onPacket(data, 0, packet.getLength());
                } catch (IOException e) {
                    // Shorter than it says: the next one may be right
                }
            }
        } finally {
            mSocket = null;
        }
    }
}
