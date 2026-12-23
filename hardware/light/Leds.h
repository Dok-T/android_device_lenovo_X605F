/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <stdint.h>

#include <chrono>
#include <condition_variable>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace x605f {

/** Part of an effect: a colour (0xRRGGBB) and its duration. */
struct Step {
    uint32_t color;
    int ms;

    bool operator==(const Step& other) const { return color == other.color && ms == other.ms; }
};

using Pattern = std::vector<Step>;

/** Light asked by Android. It only blinks when both durations are set. */
struct Light {
    uint32_t color = 0;
    int onMs = 0;
    int offMs = 0;
};

/** Choice of the tablet settings app. */
struct Choice {
    std::string mode;
    uint32_t color = 0xffffff;
    uint32_t color2 = 0;
    int periodMs = 2000;
};

/** What the LED does. The charging light has priority over the notification light. */
Pattern makePattern(const Choice& choice, const Light& battery, const Light& notification);

/** RRGGBB, or the default value. */
uint32_t parseColor(const std::string& text, uint32_t defaultColor);

/** Owner of the red, green and blue LEDs. */
class Leds {
  public:
    Leds(const std::string& ledFolder, const std::string& powerFolder);
    ~Leds();

    void setBattery(const Light& light);
    void setNotification(const Light& light);
    void setChoice(const Choice& choice);

  private:
    void updateLocked();
    void run();
    void show(uint32_t color);
    void stayAwake(int ms);
    void allowSleep();

    const std::string mLedFolder;
    const std::string mPowerFolder;

    std::mutex mLock;
    std::condition_variable mChanged;
    Choice mChoice;
    Light mBattery;
    Light mNotification;
    Pattern mPattern;
    bool mNewPattern = false;
    bool mStop = false;

    // Only for the thread
    int mLevels[3] = {-1, -1, -1};
    bool mAwake = false;
    std::thread mThread;
};

/** Write a value to a kernel file. 0 or -errno. */
int writeFile(const std::string& path, const std::string& value);

}  // namespace x605f
