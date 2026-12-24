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

#define LOG_TAG "android.hardware.light-service.x605f"

#include <aidl/android/hardware/light/BnLights.h>
#include <android/binder_manager.h>
#include <android/binder_process.h>
#include <log/log.h>

#include "Lights.h"

using ::aidl::android::hardware::light::BnLights;
using ::aidl::android::hardware::light::BrightnessMode;
using ::aidl::android::hardware::light::FlashMode;
using ::aidl::android::hardware::light::HwLight;
using ::aidl::android::hardware::light::HwLightState;
using ::aidl::android::hardware::light::LightType;
using ::ndk::ScopedAStatus;

namespace {

constexpr LightType kTypes[] = {LightType::BACKLIGHT, LightType::BATTERY, LightType::NOTIFICATIONS,
                                LightType::ATTENTION};

x605f::Light toLight(const HwLightState& state) {
    x605f::Light light;
    light.color = state.color & 0xffffff;
    if (state.flashMode == FlashMode::TIMED) {
        light.onMs = state.flashOnMs;
        light.offMs = state.flashOffMs;
    }
    return light;
}

class LightService : public BnLights {
  public:
    ScopedAStatus getLights(std::vector<HwLight>* lights) override {
        for (LightType type : kTypes) {
            HwLight light;
            light.id = static_cast<int>(type);
            light.ordinal = 0;
            light.type = type;
            lights->push_back(light);
        }
        return ScopedAStatus::ok();
    }

    ScopedAStatus setLightState(int id, const HwLightState& state) override {
        switch (static_cast<LightType>(id)) {
            case LightType::BACKLIGHT:
                return mLights.setBacklight(state.color, state.brightnessMode == BrightnessMode::LOW_PERSISTENCE)
                               ? ScopedAStatus::fromExceptionCode(EX_ILLEGAL_STATE)
                               : ScopedAStatus::ok();
            case LightType::BATTERY:
                mLights.setBattery(toLight(state));
                return ScopedAStatus::ok();
            case LightType::NOTIFICATIONS:
                mLights.setNotification(toLight(state));
                return ScopedAStatus::ok();
            case LightType::ATTENTION:
                return ScopedAStatus::ok();
            default:
                return ScopedAStatus::fromExceptionCode(EX_UNSUPPORTED_OPERATION);
        }
    }

  private:
    x605f::Lights mLights;
};

}  // namespace

int main() {
    ABinderProcess_setThreadPoolMaxThreadCount(0);
    const std::shared_ptr<LightService> service = ndk::SharedRefBase::make<LightService>();
    const std::string instance = std::string(LightService::descriptor) + "/default";
    if (AServiceManager_addService(service->asBinder().get(), instance.c_str()) != STATUS_OK) {
        ALOGE("Cannot register the light service");
        return 1;
    }
    ABinderProcess_joinThreadPool();
    return 1;
}
