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

#include "Lights.h"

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

x605f::Light toLight(const LightState& state) {
    x605f::Light light;
    light.color = state.color & 0xffffff;
    if (state.flashMode == Flash::TIMED) {
        light.onMs = state.flashOnMs;
        light.offMs = state.flashOffMs;
    }
    return light;
}

class LightService : public ILight {
  public:
    Return<Status> setLight(Type type, const LightState& state) override {
        switch (type) {
            case Type::BACKLIGHT:
                return mLights.setBacklight(state.color, state.brightnessMode == Brightness::LOW_PERSISTENCE)
                               ? Status::UNKNOWN
                               : Status::SUCCESS;
            case Type::BATTERY:
                mLights.setBattery(toLight(state));
                return Status::SUCCESS;
            case Type::NOTIFICATIONS:
                mLights.setNotification(toLight(state));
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
    x605f::Lights mLights;
};

}  // namespace

int main() {
    configureRpcThreadpool(1, true /* callerWillJoin */);
    const sp<ILight> service = new LightService();
    if (service->registerAsService() != android::OK) {
        ALOGE("Cannot register the light service");
        return 1;
    }
    joinRpcThreadpool();
    return 1;
}
