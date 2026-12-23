/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import java.util.List;

/** Quick settings tile: each tap goes to the next profile. */
public class ProfileTile extends TileService {

    @Override
    public void onStartListening() {
        show();
    }

    @Override
    public void onClick() {
        final Profile active = Profile.getActive(this);
        final List<Profile> profiles = Profile.getAll(this);
        int next = 0;
        for (int i = 0; active != null && i < profiles.size(); i++) {
            if (profiles.get(i).getId().equals(active.getId())) {
                next = (i + 1) % profiles.size();
            }
        }
        profiles.get(next).apply(this);
        show();
    }

    private void show() {
        final Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        final Profile active = Profile.getActive(this);
        tile.setLabel(Profile.getActiveTitle(this));
        tile.setState(active != null && active.getId().equals(Profile.BALANCED.getId())
                ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        tile.updateTile();
    }
}
