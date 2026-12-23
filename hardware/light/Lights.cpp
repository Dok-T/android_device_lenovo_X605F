/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Lights.h"

#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>

#include <string>
#include <thread>

namespace x605f {

namespace {

constexpr char kTag[] = "x605f.lights";
constexpr char kLedFolder[] = "/sys/class/leds";
constexpr char kPowerFolder[] = "/sys/power";
constexpr char kLcdFile[] = "/sys/class/leds/lcd-backlight/brightness";
constexpr char kLcdFile2[] = "/sys/class/backlight/panel0-backlight/brightness";
constexpr char kPersistenceFile[] = "/sys/class/graphics/fb0/msm_fb_persist_mode";
constexpr int kLowPersistenceBrightness = 0x80;
constexpr int kPreviewSeconds = 60;

std::string getProperty(const char* name) {
    char value[PROP_VALUE_MAX] = "";
    __system_property_get(name, value);
    return value;
}

Choice readChoice() {
    Choice choice;
    choice.mode = getProperty("persist.x605f.led.mode");
    choice.color = parseColor(getProperty("persist.x605f.led.color"), choice.color);
    choice.color2 = parseColor(getProperty("persist.x605f.led.color2"), choice.color2);
    const int period = atoi(getProperty("persist.x605f.led.period").c_str());
    if (period > 0) choice.periodMs = period;
    const int brightness = atoi(getProperty("persist.x605f.led.brightness").c_str());
    if (brightness > 0 && brightness <= 100) choice.brightness = brightness;
    choice.priority = getProperty("persist.x605f.led.priority");
    choice.awake = getProperty("persist.x605f.led.awake") == "1";
    return choice;
}

/** Follow the choices of the tablet settings app. */
void watchChoice(Leds* leds) {
    uint32_t serial = 0;
    std::string preview;
    time_t previewEnd = 0;
    while (true) {
        timespec now;
        clock_gettime(CLOCK_MONOTONIC, &now);
        Choice choice = readChoice();
        const std::string text = getProperty("sys.x605f.led.preview");
        if (text != preview) {
            preview = text;
            previewEnd = now.tv_sec + kPreviewSeconds;
        }
        choice.hasPreview = now.tv_sec < previewEnd && parseLight(preview, &choice.preview);
        leds->setChoice(choice);

        // Returns at once if a property changed since the previous call. The app may stop without ending its preview.
        const timespec limit = {previewEnd - now.tv_sec, 0};
        const uint32_t oldSerial = serial;
        if (!__system_property_wait(nullptr, oldSerial, &serial, choice.hasPreview ? &limit : nullptr) &&
            !choice.hasPreview) {
            sleep(1);
        }
    }
}

}  // namespace

Lights::Lights() : mLeds(kLedFolder, kPowerFolder) {
    std::thread(watchChoice, &mLeds).detach();
}

int Lights::setBacklight(uint32_t color, bool lowPersistence) {
    const int red = (color >> 16) & 0xff;
    const int green = (color >> 8) & 0xff;
    const int blue = color & 0xff;
    int brightness = (77 * red + 150 * green + 29 * blue) >> 8;

    std::lock_guard<std::mutex> lock(mLock);
    if (lowPersistence != mLowPersistence) {
        const int error = writeFile(kPersistenceFile, lowPersistence ? "1" : "0");
        if (error) {
            __android_log_print(ANDROID_LOG_ERROR, kTag, "%s: %s", kPersistenceFile, strerror(-error));
        }
        mLowPersistence = lowPersistence;
    }
    if (lowPersistence) brightness = kLowPersistenceBrightness;

    const char* const file = access(kLcdFile, F_OK) == 0 ? kLcdFile : kLcdFile2;
    const int error = writeFile(file, std::to_string(brightness));
    if (error) __android_log_print(ANDROID_LOG_ERROR, kTag, "%s: %s", file, strerror(-error));
    return error;
}

}  // namespace x605f
