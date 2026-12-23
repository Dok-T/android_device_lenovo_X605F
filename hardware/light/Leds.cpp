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

// Same values as Light.java
constexpr int kSpecialEffect = 0x40000000;
constexpr int kEffectShift = 24;
constexpr int kEffectMask = 0x3f;
constexpr int kBreathe = 1;
constexpr int kAlternate = 2;
constexpr int kRainbow = 3;

// Time of a steady light when the charging and the notification lights take turns
constexpr int kTurnMs = 2000;

// The green and blue LEDs have four currents. The red one belongs to the charger, which can only switch it on or off.
// Our kernel dims it by switching it quickly, other kernels do not.
constexpr int kLevels = 4;

const char* const kNames[3] = {"red", "green", "blue"};

constexpr char kWakeLock[] = "x605f_led";
constexpr int kWakeLockMarginMs = 200;

Pattern blink(uint32_t color, uint32_t color2, int onMs, int offMs) {
    return {{color, std::max(onMs, kMinStepMs)}, {color2, std::max(offMs, kMinStepMs)}};
}

Pattern breathe(uint32_t color, int periodMs, bool redDims) {
    Pattern pattern;
    for (int level : {1, 2, 3, 4, 3, 2, 1, 0}) {
        uint32_t dimmed = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            // A red LED without levels only shines during the brighter half
            const bool red = shift == 16 && !redDims;
            const uint32_t channel = (color >> shift) & 0xff;
            dimmed |= (red ? (level >= 2 ? channel : 0) : channel * level / kLevels) << shift;
        }
        pattern.push_back({dimmed, std::max(periodMs / 8, kMinStepMs)});
    }
    return pattern;
}

Pattern rainbow(int periodMs) {
    Pattern pattern;
    for (uint32_t color : {0xff0000, 0xff7f00, 0xffff00, 0x7fff00, 0x00ff00, 0x00ff7f, 0x00ffff, 0x007fff, 0x0000ff,
                           0x7f00ff, 0xff00ff, 0xff007f}) {
        pattern.push_back({color, std::max(periodMs / 4, kMinStepMs)});
    }
    return pattern;
}

int limitPeriod(int periodMs) {
    return std::min(std::max(periodMs, 400), 20000);
}

Pattern fromLight(const Light& light, bool redDims) {
    const uint32_t color = light.color & kRgb;
    if (light.offMs & kSpecialEffect && light.onMs > 0) {
        const uint32_t color2 = light.offMs & kRgb;
        const int period = limitPeriod(light.onMs);
        switch ((light.offMs >> kEffectShift) & kEffectMask) {
            case kBreathe:
                return breathe(color, period, redDims);
            case kAlternate:
                return blink(color, color2, period / 2, period / 2);
            case kRainbow:
                return rainbow(period);
        }
    }
    if (color == 0 || light.onMs <= 0 || light.offMs <= 0) return {{color, 0}};
    return blink(color, 0, light.onMs, light.offMs);
}

}  // namespace

Pattern makePattern(const Choice& choice, const Light& battery, const Light& notification, bool redDims) {
    if (choice.hasPreview) return fromLight(choice.preview, redDims);
    const int period = limitPeriod(choice.periodMs);
    if (choice.mode == "off") return {{0, 0}};
    if (choice.mode == "on") return {{choice.color, 0}};
    if (choice.mode == "blink") return blink(choice.color, 0, period / 2, period / 2);
    if (choice.mode == "alternate") return blink(choice.color, choice.color2, period / 2, period / 2);
    if (choice.mode == "breathe") return breathe(choice.color, period, redDims);
    if (choice.mode == "rainbow") return rainbow(period);

    const bool charging = battery.color & kRgb;
    const bool notified = notification.color & kRgb;
    if (charging && notified && choice.priority == "both") {
        Pattern pattern;
        for (const Light& light : {battery, notification}) {
            for (Step step : fromLight(light, redDims)) {
                if (step.ms == 0) step.ms = kTurnMs;
                pattern.push_back(step);
            }
        }
        return pattern;
    }
    if (charging && notified) return fromLight(choice.priority == "notification" ? notification : battery, redDims);
    return fromLight(charging ? battery : notification, redDims);
}

uint32_t parseColor(const std::string& text, uint32_t defaultColor) {
    if (text.size() != 6 || text.find_first_not_of("0123456789abcdefABCDEF") != std::string::npos) {
        return defaultColor;
    }
    return strtoul(text.c_str(), nullptr, 16);
}

bool parseLight(const std::string& text, Light* light) {
    char* end;
    if (text.size() < 10 || text[6] != ';') return false;
    if (text.find_first_not_of("0123456789abcdefABCDEF") != 6) return false;
    light->color = strtoul(text.c_str(), nullptr, 16);
    light->onMs = strtol(text.c_str() + 7, &end, 10);
    if (*end != ';') return false;
    light->offMs = strtol(end + 1, &end, 10);
    return *end == 0;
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
    : mLedFolder(ledFolder),
      mPowerFolder(powerFolder),
      mRedDims(access((ledFolder + "/red/dim_levels").c_str(), F_OK) == 0) {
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
    // The running effect reads the brightness at each step, a steady light needs a new start
    if (choice.brightness != mChoice.brightness) {
        mNewPattern = true;
        mChanged.notify_all();
    }
    mChoice = choice;
    updateLocked();
}

void Leds::updateLocked() {
    Pattern pattern = makePattern(mChoice, mBattery, mNotification, mRedDims);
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
        const bool awake = mChoice.awake;
        const int brightness = mChoice.brightness;
        index++;

        lock.unlock();
        // This thread stops while the tablet sleeps. Only let it sleep during a lit step: the LED then stays lit
        // instead of hiding a notification. The user can also ask for the whole effect.
        const bool stay = !fixed && (awake || step.color == 0);
        if (stay) stayAwake(step.ms);
        show(step.color, brightness);
        if (!stay) allowSleep();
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

void Leds::show(uint32_t color, int brightness) {
    const int red = (color >> 16) & 0xff;
    const int others[2] = {static_cast<int>((color >> 8) & 0xff), static_cast<int>(color & 0xff)};
    int levels[3];
    if (mRedDims) {
        levels[0] = red == 0 ? 0 : std::max(red * brightness / 100, 1);
    } else {
        // A little red in a bright green is not worth a LED that is fully on
        levels[0] = red > 0 && red * kLevels >= std::max(others[0], others[1]) ? 255 : 0;
    }
    for (int i = 0; i < 2; i++) {
        const int level = (others[i] * brightness * kLevels + 255 * 50) / (255 * 100);
        // The kernel rounds down
        levels[i + 1] = others[i] == 0 ? 0 : std::min(255, 64 * std::min(kLevels, std::max(level, 1)));
    }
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
