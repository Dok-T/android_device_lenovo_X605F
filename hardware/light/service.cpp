/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * The Qualcomm light library blinks through /sys/class/leds/<colour>/blink. Only the red LED of the TB-X605F has
 * that file with the 4.19 kernel, and the library switches the other LEDs off instead. This service blinks every LED
 * by itself. It also plays the effects of the tablet settings app (persist.x605f.led.*), so that a single process
 * writes to the LEDs. The backlight works like in the Qualcomm library.
 */

#define LOG_TAG "android.hardware.light@2.0-service.x605f"

#include <android/hardware/light/2.0/ILight.h>
#include <hidl/HidlTransportSupport.h>
#include <log/log.h>
#include <stdlib.h>
#include <string.h>
#include <sys/system_properties.h>
#include <unistd.h>

#include <mutex>
#include <string>
#include <thread>

#include "Leds.h"

using ::android::sp;
using ::android::hardware::configureRpcThreadpool;
using ::android::hardware::hidl_vec;
using ::android::hardware::joinRpcThreadpool;
using ::android::hardware::Return;
using ::android::hardware::Void;
using ::android::hardware::light::V2_0::Brightness;
using ::android::hardware::light::V2_0::Flash;
using ::android::hardware::light::V2_0::ILight;
using ::android::hardware::light::V2_0::LightState;
using ::android::hardware::light::V2_0::Status;
using ::android::hardware::light::V2_0::Type;

namespace {

constexpr char kLedFolder[] = "/sys/class/leds";
constexpr char kPowerFolder[] = "/sys/power";
constexpr char kLcdFile[] = "/sys/class/leds/lcd-backlight/brightness";
constexpr char kLcdFile2[] = "/sys/class/backlight/panel0-backlight/brightness";
constexpr char kPersistenceFile[] = "/sys/class/graphics/fb0/msm_fb_persist_mode";
constexpr int kLowPersistenceBrightness = 0x80;

x605f::Light toLight(const LightState& state) {
    x605f::Light light;
    light.color = state.color & 0xffffff;
    if (state.flashMode == Flash::TIMED) {
        light.onMs = state.flashOnMs;
        light.offMs = state.flashOffMs;
    }
    return light;
}

std::string getProperty(const char* name) {
    char value[PROP_VALUE_MAX] = "";
    __system_property_get(name, value);
    return value;
}

x605f::Choice readChoice() {
    x605f::Choice choice;
    choice.mode = getProperty("persist.x605f.led.mode");
    choice.color = x605f::parseColor(getProperty("persist.x605f.led.color"), choice.color);
    choice.color2 = x605f::parseColor(getProperty("persist.x605f.led.color2"), choice.color2);
    const int period = atoi(getProperty("persist.x605f.led.period").c_str());
    if (period > 0) choice.periodMs = period;
    return choice;
}

/** Follow the choices of the tablet settings app. */
void watchChoice(x605f::Leds* leds) {
    uint32_t serial = 0;
    while (true) {
        leds->setChoice(readChoice());
        // Returns at once if a property changed since the previous call
        if (!__system_property_wait(nullptr, serial, &serial, nullptr)) sleep(1);
    }
}

class LightService : public ILight {
  public:
    explicit LightService(x605f::Leds* leds) : mLeds(leds) {}

    Return<Status> setLight(Type type, const LightState& state) override {
        switch (type) {
            case Type::BACKLIGHT:
                return setBacklight(state);
            case Type::BATTERY:
                mLeds->setBattery(toLight(state));
                return Status::SUCCESS;
            case Type::NOTIFICATIONS:
                mLeds->setNotification(toLight(state));
                return Status::SUCCESS;
            case Type::ATTENTION:
                return Status::SUCCESS;
            default:
                return Status::LIGHT_NOT_SUPPORTED;
        }
    }

    Return<void> getSupportedTypes(getSupportedTypes_cb callback) override {
        const hidl_vec<Type> types = {Type::BACKLIGHT, Type::BATTERY, Type::NOTIFICATIONS, Type::ATTENTION};
        callback(types);
        return Void();
    }

  private:
    Status setBacklight(const LightState& state) {
        const int red = (state.color >> 16) & 0xff;
        const int green = (state.color >> 8) & 0xff;
        const int blue = state.color & 0xff;
        int brightness = (77 * red + 150 * green + 29 * blue) >> 8;

        std::lock_guard<std::mutex> lock(mLock);
        const bool lowPersistence = state.brightnessMode == Brightness::LOW_PERSISTENCE;
        if (lowPersistence != mLowPersistence) {
            const int error = x605f::writeFile(kPersistenceFile, lowPersistence ? "1" : "0");
            if (error) ALOGE("%s: %s", kPersistenceFile, strerror(-error));
            mLowPersistence = lowPersistence;
        }
        if (lowPersistence) brightness = kLowPersistenceBrightness;

        const char* const file = access(kLcdFile, F_OK) == 0 ? kLcdFile : kLcdFile2;
        const int error = x605f::writeFile(file, std::to_string(brightness));
        if (error) {
            ALOGE("%s: %s", file, strerror(-error));
            return Status::UNKNOWN;
        }
        return Status::SUCCESS;
    }

    x605f::Leds* const mLeds;
    std::mutex mLock;
    bool mLowPersistence = false;
};

}  // namespace

int main() {
    static x605f::Leds leds(kLedFolder, kPowerFolder);
    std::thread(watchChoice, &leds).detach();

    configureRpcThreadpool(1, true /* callerWillJoin */);
    const sp<ILight> service = new LightService(&leds);
    if (service->registerAsService() != android::OK) {
        ALOGE("Cannot register the light service");
        return 1;
    }
    joinRpcThreadpool();
    return 1;
}
