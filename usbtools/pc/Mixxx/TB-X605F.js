// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

var TBX605F = {};

TBX605F.init = function() {};

TBX605F.shutdown = function() {};

// One step of the wheel is 1 or 127. While the track plays the wheel bends its speed, or else it looks for a place
TBX605F.jog = function(channel, control, value, status, group) {
    engine.setValue(group, "jog", value < 64 ? value : value - 128);
};
