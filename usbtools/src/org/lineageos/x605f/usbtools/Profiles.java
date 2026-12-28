/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The profiles of res/raw/profiles.txt, then the ones of the user. A changed one takes the place of the original. */
final class Profiles {

    private static final String KEY_CUSTOM = "profiles";
    private static final String KEY_CURRENT = "profile_";
    /** The id of a profile that the user made. */
    static final String CUSTOM = "custom";

    private final Context mContext;
    private final SharedPreferences mPreferences;
    private final List<Profile> mBuiltIn;
    private final List<Profile> mCustom;

    Profiles(Context context) {
        mContext = context;
        mPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        mBuiltIn = Profile.parse(translate(read()));
        mCustom = Profile.parse(mPreferences.getString(KEY_CUSTOM, ""));
    }

    private String read() {
        try (InputStream input = mContext.getResources().openRawResource(R.raw.profiles)) {
            final ByteArrayOutputStream text = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            for (int size = input.read(buffer); size > 0; size = input.read(buffer)) {
                text.write(buffer, 0, size);
            }
            return new String(text.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code @undo} is the string "profile_undo". */
    private String translate(String text) {
        final StringBuilder result = new StringBuilder();
        int from = 0;
        for (int at = text.indexOf('@'); at >= 0; at = text.indexOf('@', from)) {
            int end = at + 1;
            while (end < text.length() && (text.charAt(end) == '_' || Character.isLetterOrDigit(text.charAt(end)))) {
                end++;
            }
            final int id = mContext.getResources().getIdentifier("profile_" + text.substring(at + 1, end), "string",
                    mContext.getPackageName());
            result.append(text, from, at).append(id == 0 ? text.substring(at + 1, end) : mContext.getString(id));
            from = end;
        }
        return result.append(text.substring(from)).toString();
    }

    private static Profile find(List<Profile> profiles, String family, String id) {
        for (Profile profile : profiles) {
            if (profile.family.equals(family) && profile.id.equals(id)) {
                return profile;
            }
        }
        return null;
    }

    List<Profile> get(String family) {
        final List<Profile> result = new ArrayList<>();
        for (Profile profile : mBuiltIn) {
            if (profile.family.equals(family)) {
                final Profile changed = find(mCustom, family, profile.id);
                result.add(changed == null ? profile : changed);
            }
        }
        for (Profile profile : mCustom) {
            if (profile.family.equals(family) && find(mBuiltIn, family, profile.id) == null) {
                result.add(profile);
            }
        }
        return result;
    }

    /** The one that the user had the last time, or the first one. */
    Profile getCurrent(String family) {
        final List<Profile> profiles = get(family);
        final Profile current = find(profiles, family, mPreferences.getString(KEY_CURRENT + family, ""));
        return current == null ? profiles.get(0) : current;
    }

    void setCurrent(Profile profile) {
        mPreferences.edit().putString(KEY_CURRENT + profile.family, profile.id).apply();
    }

    boolean isBuiltIn(Profile profile) {
        return find(mBuiltIn, profile.family, profile.id) != null;
    }

    boolean isChanged(Profile profile) {
        return find(mCustom, profile.family, profile.id) != null;
    }

    void save(Profile profile) {
        final Profile old = find(mCustom, profile.family, profile.id);
        if (old == null) {
            mCustom.add(profile);
        } else {
            mCustom.set(mCustom.indexOf(old), profile);
        }
        write();
    }

    /** Deletes a profile of the user, or gives back the original. */
    void remove(Profile profile) {
        mCustom.remove(find(mCustom, profile.family, profile.id));
        write();
    }

    /** A profile of the user, from another one. */
    Profile create(Profile from, String name) {
        int number = 1;
        while (find(mCustom, from.family, CUSTOM + number) != null) {
            number++;
        }
        final Profile profile = from.copy(CUSTOM + number, name);
        save(profile);
        return profile;
    }

    private void write() {
        final StringBuilder text = new StringBuilder();
        for (Profile profile : mCustom) {
            text.append(profile);
        }
        mPreferences.edit().putString(KEY_CUSTOM, text.toString()).apply();
    }
}
