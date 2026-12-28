/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.util.ArrayList;
import java.util.List;

/**
 * A screen of controls. As a text: {@code [family/id;protocol;name]}, then one control on each line.
 * The protocol is how the software answers: {@code midi}, {@code apc} or {@code script} (see Echo), {@code mcu} or
 * {@code hui} for a mixing console (see Daw), {@code obs}, {@code osc:port:first message}, or nothing.
 */
final class Profile {

    static final String MCU = "mcu";
    static final String HUI = "hui";
    static final String MIDI = "midi";
    static final String APC = "apc";
    static final String SCRIPT = "script";
    static final String OBS = "obs";
    static final String OSC = "osc";

    final String family;
    final String id;
    final String protocol;
    final String name;
    final List<Control> controls = new ArrayList<>();

    Profile(String family, String id, String protocol, String name) {
        this.family = family;
        this.id = id;
        this.protocol = protocol;
        this.name = name;
    }

    /** All the profiles of a text. A line that cannot be read is left out. */
    static List<Profile> parse(String text) {
        final List<Profile> profiles = new ArrayList<>();
        Profile profile = null;
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                final String[] part = line.substring(1, line.length() - 1).split(";", 3);
                final int slash = part[0].indexOf('/');
                if (slash < 0) {
                    // Not the controls of the profile before
                    profile = null;
                    continue;
                }
                profile = new Profile(part[0].substring(0, slash), part[0].substring(slash + 1),
                        part.length > 1 ? part[1] : "", part.length > 2 ? part[2] : part[0]);
                profiles.add(profile);
            } else if (profile != null) {
                try {
                    profile.controls.add(Control.parse(line));
                } catch (IllegalArgumentException e) {
                    // The others still work
                }
            }
        }
        return profiles;
    }

    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("[" + family + "/" + id + ";" + protocol + ";"
                + name.replace('\n', ' ').replace(']', ')') + "]\n");
        for (Control control : controls) {
            text.append(control).append('\n');
        }
        return text.toString();
    }

    Profile copy(String newId, String newName) {
        final Profile copy = new Profile(family, newId, protocol, newName);
        for (Control control : controls) {
            copy.controls.add(Control.parse(control.toString()));
        }
        return copy;
    }

    boolean hasType(String type) {
        for (Control control : controls) {
            if (control.type.equals(type)) {
                return true;
            }
        }
        return false;
    }
}
