/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * Gestures of the FocalTech FT8201 while the screen is off. LineageOS chooses the action of each gesture.
 *
 * The driver has one switch for all the gestures, and it also turns on the double tap to wake. This service owns the
 * switch: it is on for a gesture of LineageOS or for the double tap of the tablet settings app
 * (persist.x605f.gesture).
 */

#define LOG_TAG "vendor.lineage.touch@1.0-service.x605f"

#include <errno.h>
#include <fcntl.h>
#include <hidl/HidlTransportSupport.h>
#include <log/log.h>
#include <string.h>
#include <sys/system_properties.h>
#include <unistd.h>
#include <vendor/lineage/touch/1.0/ITouchscreenGesture.h>

#include <mutex>
#include <set>
#include <thread>
#include <vector>

using ::android::sp;
using ::android::hardware::configureRpcThreadpool;
using ::android::hardware::joinRpcThreadpool;
using ::android::hardware::Return;
using ::android::hardware::Void;
using ::vendor::lineage::touch::V1_0::Gesture;
using ::vendor::lineage::touch::V1_0::ITouchscreenGesture;

namespace {

constexpr char kSwitch[] = "/sys/bus/i2c/devices/3-0038/fts_gesture_mode";
constexpr char kDoubleTapProperty[] = "persist.x605f.gesture";

// Key codes of focaltech_gesture.c. LineageOS translates these names.
struct KnownGesture {
    const char* name;
    int32_t keycode;
};
constexpr KnownGesture kGestures[] = {
        {"One finger left swipe", 0x280}, {"One finger right swipe", 0x281},
        {"One finger up swipe", 0x282},   {"One finger down swipe", 0x283},
        {"Letter E", 0x290},              {"Letter C", 0x291},
        {"Letter W", 0x292},              {"Letter M", 0x293},
        {"Letter O", 0x294},              {"Letter S", 0x295},
        {"Letter V", 0x296},              {"Letter Z", 0x297},
        {"Letter L", 0x298},
};
constexpr int32_t kGestureCount = sizeof(kGestures) / sizeof(kGestures[0]);

class TouchscreenGesture : public ITouchscreenGesture {
  public:
    Return<void> getSupportedGestures(getSupportedGestures_cb callback) override {
        std::vector<Gesture> gestures;
        if (access(kSwitch, F_OK) == 0) {
            for (int32_t id = 0; id < kGestureCount; id++) {
                gestures.push_back({id, kGestures[id].name, kGestures[id].keycode});
            }
        }
        callback(gestures);
        return Void();
    }

    Return<bool> setGestureEnabled(const Gesture& gesture, bool enabled) override {
        if (gesture.id < 0 || gesture.id >= kGestureCount) return false;
        std::lock_guard<std::mutex> lock(mLock);
        if (enabled) {
            mEnabled.insert(gesture.id);
        } else {
            mEnabled.erase(gesture.id);
        }
        return updateLocked();
    }

    /** Follow the double tap switch of the tablet settings app. */
    void watchDoubleTap() {
        uint32_t serial = 0;
        while (true) {
            char value[PROP_VALUE_MAX] = "";
            __system_property_get(kDoubleTapProperty, value);
            {
                std::lock_guard<std::mutex> lock(mLock);
                mDoubleTap = strcmp(value, "1") == 0;
                updateLocked();
            }
            // Returns at once if a property changed since the previous call
            if (!__system_property_wait(nullptr, serial, &serial, nullptr)) sleep(1);
        }
    }

  private:
    bool updateLocked() {
        const int state = mDoubleTap || !mEnabled.empty() ? 1 : 0;
        if (state == mState) return true;
        const int fd = open(kSwitch, O_WRONLY | O_CLOEXEC);
        const bool done = fd >= 0 && write(fd, state ? "1" : "0", 1) == 1;
        if (done) {
            mState = state;
        } else if (errno != ENOENT) {
            ALOGE("%s: %s", kSwitch, strerror(errno));
        }
        if (fd >= 0) close(fd);
        return done;
    }

    std::mutex mLock;
    std::set<int32_t> mEnabled;
    bool mDoubleTap = false;
    int mState = -1;
};

}  // namespace

int main() {
    const sp<TouchscreenGesture> service = new TouchscreenGesture();
    std::thread(&TouchscreenGesture::watchDoubleTap, service.get()).detach();

    configureRpcThreadpool(1, true /* callerWillJoin */);
    if (service->registerAsService() != android::OK) {
        ALOGE("Cannot register the touch service");
        return 1;
    }
    joinRpcThreadpool();
    return 1;
}
