/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The keys of a PC keyboard. A keyboard sends the place of a key, never its letter: the layout only changes the
 * labels, and it must be the one chosen on the PC.
 */
final class Keys {

    static final int CTRL = 0xe0;
    static final int SHIFT = 0xe1;
    static final int ALT = 0xe2;
    static final int WIN = 0xe3;
    static final int RIGHT_SHIFT = 0xe5;
    static final int ALT_GR = 0xe6;
    static final int CAPS_LOCK = 0x39;
    static final int TAB = 0x2b;
    static final int D = 0x07;
    static final int RIGHT = 0x4f;
    static final int LEFT = 0x50;
    static final int CTRL_BIT = 1;
    static final int WIN_BIT = 8;

    static final String[] LAYOUTS = {"us", "gb", "fr", "de", "es"};
    static final String[] LAYOUT_NAMES = {"QWERTY (US)", "QWERTY (UK)", "AZERTY (FR)", "QWERTZ (DE)", "QWERTY (ES)"};

    /** A key: its number in the USB tables, its width and its label (key alone, with shift, with Alt Gr). */
    static final class Key {
        final int code;
        final float width;
        final String label;

        Key(int code, float width, String label) {
            this.code = code;
            this.width = width;
            this.label = label;
        }

        boolean isModifier() {
            return code >= CTRL;
        }

        /** Letters and signs, the other labels are words. */
        boolean isCharacter() {
            return (code >= 0x04 && code <= 0x27) || (code >= 0x2d && code <= 0x38) || code == 0x64;
        }
    }

    // Places of the four rows of characters, from the left. 0x64 is the key next to the left shift.
    private static final int[] ROW_1 = {0x35, 0x1e, 0x1f, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x2d, 0x2e};
    private static final int[] ROW_2 = {0x14, 0x1a, 0x08, 0x15, 0x17, 0x1c, 0x18, 0x0c, 0x12, 0x13, 0x2f, 0x30, 0x31};
    private static final int[] ROW_3 = {0x04, 0x16, 0x07, 0x09, 0x0a, 0x0b, 0x0d, 0x0e, 0x0f, 0x33, 0x34};
    private static final int[] ROW_4 = {0x64, 0x1d, 0x1b, 0x06, 0x19, 0x05, 0x11, 0x10, 0x36, 0x37, 0x38};

    private static final String[][] LABELS = {
        {
            "`~ 1! 2@ 3# 4$ 5% 6^ 7& 8* 9( 0) -_ =+",
            "Q W E R T Y U I O P [{ ]} \\|",
            "A S D F G H J K L ;: '\"",
            "\\| Z X C V B N M ,< .> /?",
        }, {
            "`¬ 1! 2\" 3£ 4$€ 5% 6^ 7& 8* 9( 0) -_ =+",
            "Q W E R T Y U I O P [{ ]} #~",
            "A S D F G H J K L ;: '@",
            "\\| Z X C V B N M ,< .> /?",
        }, {
            "² &1 é2~ \"3# '4{ (5[ -6| è7` _8\\ ç9^ à0@ )°] =+}",
            "A Z E€ R T Y U I O P ^¨ $£¤ *µ",
            "Q S D F G H J K L M ù%",
            "<> W X C V B N ,? ;. :/ !§",
        }, {
            "^° 1! 2\"² 3§³ 4$ 5% 6& 7/{ 8([ 9)] 0=} ß?\\ ´`",
            "Q@ W E€ R T Z U I O P Ü +*~ #'",
            "A S D F G H J K L Ö Ä",
            "<>| Y X C V B N Mµ ,; .: -_",
        }, {
            "ºª\\ 1!| 2\"@ 3·# 4$~ 5% 6&¬ 7/ 8( 9) 0= '? ¡¿",
            "Q W E€ R T Y U I O P `^[ +*] çÇ}",
            "A S D F G H J K L Ñ ´¨{",
            "<> Z X C V B N M ,; .: -_",
        },
    };

    private Keys() {
    }

    /** Most people have a PC in the language of the tablet. */
    static String getDefaultLayout(Locale locale) {
        switch (locale.getLanguage()) {
            case "fr":
                return locale.getCountry().equals("CA") || locale.getCountry().equals("CH") ? "us" : "fr";
            case "de":
                return "de";
            case "es":
                return "es";
            case "en":
                return locale.getCountry().equals("GB") || locale.getCountry().equals("IE") ? "gb" : "us";
            default:
                return "us";
        }
    }

    /** The key of a letter: it changes its place with the layout. */
    static int find(String layout, char letter) {
        for (List<Key> row : getRows(layout)) {
            for (Key key : row) {
                if (key.isCharacter() && key.label.charAt(0) == letter) {
                    return key.code;
                }
            }
        }
        throw new IllegalArgumentException(layout + " " + letter);
    }

    private static void addCharacters(List<Key> row, int[] codes, String labels) {
        final String[] label = labels.split(" ");
        for (int i = 0; i < codes.length; i++) {
            row.add(new Key(codes[i], 1, label[i]));
        }
    }

    /** Each row is 16 wide. */
    static List<List<Key>> getRows(String layout) {
        int index = 0;
        for (int i = 0; i < LAYOUTS.length; i++) {
            if (LAYOUTS[i].equals(layout)) {
                index = i;
            }
        }
        final String[] labels = LABELS[index];
        final List<List<Key>> rows = new ArrayList<>();
        List<Key> row = new ArrayList<>();
        row.add(new Key(0x29, 1, "Esc"));
        for (int i = 0; i < 12; i++) {
            row.add(new Key(0x3a + i, 1, "F" + (i + 1)));
        }
        row.add(new Key(0x46, 1, "Print"));
        row.add(new Key(0x49, 1, "Ins"));
        row.add(new Key(0x4c, 1, "Del"));
        rows.add(row);

        row = new ArrayList<>();
        addCharacters(row, ROW_1, labels[0]);
        row.add(new Key(0x2a, 2, "⌫"));
        row.add(new Key(0x4a, 1, "Home"));
        rows.add(row);

        row = new ArrayList<>();
        row.add(new Key(0x2b, 1.5f, "Tab"));
        addCharacters(row, ROW_2, labels[1]);
        row.set(13, new Key(0x31, 1.5f, row.get(13).label));
        rows.add(row);

        row = new ArrayList<>();
        row.add(new Key(CAPS_LOCK, 1.75f, "Caps"));
        addCharacters(row, ROW_3, labels[2]);
        row.add(new Key(0x28, 2.25f, "↵"));
        row.add(new Key(0x4b, 1, "PgUp"));
        rows.add(row);

        row = new ArrayList<>();
        row.add(new Key(SHIFT, 1.5f, "Shift"));
        addCharacters(row, ROW_4, labels[3]);
        row.add(new Key(RIGHT_SHIFT, 1.5f, "Shift"));
        row.add(new Key(0x52, 1, "↑"));
        row.add(new Key(0x4e, 1, "PgDn"));
        rows.add(row);

        row = new ArrayList<>();
        row.add(new Key(CTRL, 1.5f, "Ctrl"));
        row.add(new Key(WIN, 1.25f, "Win"));
        row.add(new Key(ALT, 1.25f, "Alt"));
        row.add(new Key(0x2c, 5.5f, ""));
        row.add(new Key(ALT_GR, 1.25f, "Alt Gr"));
        row.add(new Key(0x65, 1.25f, "Menu"));
        row.add(new Key(0x4d, 1, "End"));
        row.add(new Key(0x50, 1, "←"));
        row.add(new Key(0x51, 1, "↓"));
        row.add(new Key(0x4f, 1, "→"));
        rows.add(row);
        return rows;
    }
}
