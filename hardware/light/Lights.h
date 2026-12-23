/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <stdint.h>

#include <mutex>

#include "Leds.h"

namespace x605f {

/**
 * Backlight, and RGB LED with the choices of the tablet settings app (persist.x605f.led.*). It does not depend on the
 * interface that Android uses.
 */
class Lights {
  public:
    Lights();

    /** 0 or -errno. */
    int setBacklight(uint32_t color, bool lowPersistence);

    void setBattery(const Light& light) { mLeds.setBattery(light); }
    void setNotification(const Light& light) { mLeds.setNotification(light); }

  private:
    Leds mLeds;
    std::mutex mLock;
    bool mLowPersistence = false;
};

}  // namespace x605f
