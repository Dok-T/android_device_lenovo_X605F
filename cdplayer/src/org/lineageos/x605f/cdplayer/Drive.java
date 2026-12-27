/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.cdplayer;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** The questions to x605f_cdd, see daemon/x605f_cdd.c. All of them can wait for the drive: not on the main thread. */
final class Drive {

    static final char EJECTED = 'O';
    static final char BUSY = 'B';

    private Drive() {
    }

    static Disc getDisc() throws IOException {
        try (LocalSocket socket = ask("T")) {
            return Disc.read(new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)));
        }
    }

    /** Returns EJECTED, BUSY when Android uses the files of the disc, or something else after an error. */
    static char eject() throws IOException {
        try (LocalSocket socket = ask("E")) {
            return (char) socket.getInputStream().read();
        }
    }

    /** The sound comes from the input stream of the socket: 44100 Hz, stereo, 16 bits. */
    static LocalSocket play(int sector, int count) throws IOException {
        return ask("P " + sector + " " + count);
    }

    private static LocalSocket ask(String question) throws IOException {
        final LocalSocket socket = new LocalSocket();
        try {
            socket.connect(new LocalSocketAddress("x605f_cdd", LocalSocketAddress.Namespace.RESERVED));
            socket.getOutputStream().write((question + "\n").getBytes(StandardCharsets.US_ASCII));
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }
}
