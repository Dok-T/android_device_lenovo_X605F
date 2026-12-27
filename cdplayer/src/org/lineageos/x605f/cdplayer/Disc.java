/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.cdplayer;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.Arrays;

/** What is in the drive, and the tracks of an audio CD. A sector is 1/75 second of sound. */
final class Disc {

    static final char NO_DRIVE = 'N';
    static final char NO_DISC = 'D';
    static final char STARTING = 'W';
    static final char FILES = 'F';
    static final char AUDIO = 'A';

    static final int SECTORS_PER_SECOND = 75;
    static final int FRAMES_PER_SECTOR = 588;
    static final int BYTES_PER_SECTOR = FRAMES_PER_SECTOR * 4;

    final char state;
    /** One row for each track with sound: number, first sector, sectors. */
    final int[][] tracks;

    Disc(char state, int[][] tracks) {
        this.state = state;
        this.tracks = tracks;
    }

    /** Reads the answer of x605f_cdd, see daemon/x605f_cdd.c. */
    static Disc read(BufferedReader reader) throws IOException {
        final String state = reader.readLine();
        if (state == null || state.isEmpty()) {
            throw new IOException("no answer");
        }
        final int[][] tracks = new int[99][];
        int count = 0;
        String line;
        while ((line = reader.readLine()) != null && count < tracks.length) {
            final String[] parts = line.split(" ");
            // The tracks with files make only noise
            if (parts.length == 4 && "1".equals(parts[3])) {
                tracks[count++] = new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                        Integer.parseInt(parts[2])};
            }
        }
        return new Disc(state.charAt(0), Arrays.copyOf(tracks, count));
    }

    /** Sectors to read from the start of this track without a break: the tracks that follow it on the disc too. */
    int getRun(int track) {
        int end = tracks[track][1] + tracks[track][2];
        for (int i = track + 1; i < tracks.length && tracks[i][1] == end; i++) {
            end += tracks[i][2];
        }
        return end - tracks[track][1];
    }

    /** The track of a sector, or -1. */
    int getTrackAt(int sector) {
        for (int i = 0; i < tracks.length; i++) {
            if (sector >= tracks[i][1] && sector < tracks[i][1] + tracks[i][2]) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Disc && ((Disc) other).state == state
                && Arrays.deepEquals(((Disc) other).tracks, tracks);
    }

    @Override
    public int hashCode() {
        return state + 31 * Arrays.deepHashCode(tracks);
    }
}
