/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Leds.h"

#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <unistd.h>

#include <algorithm>

namespace x605f {

namespace {

constexpr uint32_t kRgb = 0xffffff;
constexpr int kMinStepMs = 50;

// The red LED belongs to the charger and is only on or off
constexpr int kRedThreshold = 64;

const char* const kNames[3] = {"red", "green", "blue"};

constexpr char kWakeLock[] = "x605f_led";
constexpr int kWakeLockMarginMs = 200;

uint32_t scale(uint32_t color, int numerator, int denominator) {
    uint32_t result = 0;
    for (int shift = 0; shift <= 16; shift += 8) {
        const uint32_t channel = (color >> shift) & 0xff;
        result |= (channel * numerator / denominator) << shift;
    }
    return result;
}

Pattern fromLight(const Light& light) {
    const uint32_t color = light.color & kRgb;
    if (color == 0 || light.onMs <= 0 || light.offMs <= 0) return {{color, 0}};
    return {{color, std::max(light.onMs, kMinStepMs)}, {0, std::max(light.offMs, kMinStepMs)}};
}

}  // namespace

Pattern makePattern(const Choice& choice, const Light& battery, const Light& notification) {
    const int period = std::min(std::max(choice.periodMs, 400), 20000);
    if (choice.mode == "off") return {{0, 0}};
    if (choice.mode == "on") return {{choice.color, 0}};
    if (choice.mode == "blink") return {{choice.color, period / 2}, {0, period / 2}};
    if (choice.mode == "alternate") {
        return {{choice.color, period / 2}, {choice.color2, period / 2}};
    }
    if (choice.mode == "breathe") {
        // Green and blue have four levels
        Pattern pattern;
        for (int level : {1, 2, 3, 4, 3, 2, 1, 0}) {
            pattern.push_back({scale(choice.color, level, 4), period / 8});
        }
        return pattern;
    }
    if (choice.mode == "rainbow") {
        Pattern pattern;
        for (uint32_t color : {0xff0000, 0xffff00, 0x00ff00, 0x00ffff, 0x0000ff, 0xff00ff}) {
            pattern.push_back({color, period / 2});
        }
        return pattern;
    }
    return fromLight((battery.color & kRgb) ? battery : notification);
}

uint32_t parseColor(const std::string& text, uint32_t defaultColor) {
    if (text.size() != 6 || text.find_first_not_of("0123456789abcdefABCDEF") != std::string::npos) {
        return defaultColor;
    }
    return strtoul(text.c_str(), nullptr, 16);
}

int writeFile(const std::string& path, const std::string& value) {
    const int fd = open(path.c_str(), O_WRONLY | O_CLOEXEC);
    if (fd < 0) return -errno;
    const ssize_t written = write(fd, value.c_str(), value.size());
    const int error = written < 0 ? -errno : 0;
    close(fd);
    return error;
}

Leds::Leds(const std::string& ledFolder, const std::string& powerFolder)
    : mLedFolder(ledFolder), mPowerFolder(powerFolder) {
    mPattern = {{0, 0}};
    mNewPattern = true;
    mThread = std::thread(&Leds::run, this);
}

Leds::~Leds() {
    {
        std::lock_guard<std::mutex> lock(mLock);
        mStop = true;
    }
    mChanged.notify_all();
    mThread.join();
}

void Leds::setBattery(const Light& light) {
    std::lock_guard<std::mutex> lock(mLock);
    mBattery = light;
    updateLocked();
}

void Leds::setNotification(const Light& light) {
    std::lock_guard<std::mutex> lock(mLock);
    mNotification = light;
    updateLocked();
}

void Leds::setChoice(const Choice& choice) {
    std::lock_guard<std::mutex> lock(mLock);
    mChoice = choice;
    updateLocked();
}

void Leds::updateLocked() {
    Pattern pattern = makePattern(mChoice, mBattery, mNotification);
    // Android repeats its requests: do not restart the same effect
    if (pattern == mPattern) return;
    mPattern = pattern;
    mNewPattern = true;
    mChanged.notify_all();
}

void Leds::run() {
    std::unique_lock<std::mutex> lock(mLock);
    size_t index = 0;
    while (!mStop) {
        if (mNewPattern) {
            mNewPattern = false;
            index = 0;
        }
        const Step step = mPattern[index % mPattern.size()];
        const bool fixed = mPattern.size() == 1;
        index++;

        lock.unlock();
        // This thread stops while the tablet sleeps. Only let it sleep during a lit step: the LED then stays lit
        // instead of hiding a notification.
        const bool dark = step.color == 0 && !fixed;
        if (dark) stayAwake(step.ms);
        show(step.color);
        if (!dark) allowSleep();
        lock.lock();

        const auto changed = [this] { return mNewPattern || mStop; };
        if (fixed) {
            mChanged.wait(lock, changed);
        } else {
            mChanged.wait_for(lock, std::chrono::milliseconds(step.ms), changed);
        }
    }
    lock.unlock();
    allowSleep();
}

void Leds::show(uint32_t color) {
    int levels[3] = {static_cast<int>((color >> 16) & 0xff), static_cast<int>((color >> 8) & 0xff),
                     static_cast<int>(color & 0xff)};
    levels[0] = levels[0] >= kRedThreshold ? 255 : 0;
    for (int i = 0; i < 3; i++) {
        if (levels[i] == mLevels[i]) continue;
        const int error =
                writeFile(mLedFolder + "/" + kNames[i] + "/brightness", std::to_string(levels[i]));
        // Try again at the next step, except for a LED that this kernel does not have
        mLevels[i] = (error == 0 || error == -ENOENT) ? levels[i] : -1;
    }
}

void Leds::stayAwake(int ms) {
    // With a time limit: nothing is left behind if this service stops
    const int64_t ns = static_cast<int64_t>(ms + kWakeLockMarginMs) * 1000000;
    mAwake = writeFile(mPowerFolder + "/wake_lock",
                       std::string(kWakeLock) + " " + std::to_string(ns)) == 0;
}

void Leds::allowSleep() {
    if (!mAwake) return;
    writeFile(mPowerFolder + "/wake_unlock", kWakeLock);
    mAwake = false;
}

}  // namespace x605f
