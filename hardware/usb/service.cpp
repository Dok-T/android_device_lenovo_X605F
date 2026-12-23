/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * Settings offers file transfer, PTP, MIDI and tethering only for a port in the
 * device data role, and without a USB HAL there is no port at all.
 *
 * The AOSP service reads /sys/class/dual_role_usb, which the 4.19 kernel does not
 * have. Report one fixed port instead: a USB device that takes power. Host mode
 * needs nothing from here, the kernel switches by itself, and Settings also
 * closes the menu while no computer is connected.
 */

#define LOG_TAG "android.hardware.usb@1.0-service.x605f"

#include <android/hardware/usb/1.0/IUsb.h>
#include <hidl/HidlTransportSupport.h>
#include <log/log.h>

#include <mutex>

using ::android::sp;
using ::android::hardware::configureRpcThreadpool;
using ::android::hardware::hidl_string;
using ::android::hardware::hidl_vec;
using ::android::hardware::joinRpcThreadpool;
using ::android::hardware::Return;
using ::android::hardware::Void;
using ::android::hardware::usb::V1_0::IUsb;
using ::android::hardware::usb::V1_0::IUsbCallback;
using ::android::hardware::usb::V1_0::PortDataRole;
using ::android::hardware::usb::V1_0::PortMode;
using ::android::hardware::usb::V1_0::PortPowerRole;
using ::android::hardware::usb::V1_0::PortRole;
using ::android::hardware::usb::V1_0::PortStatus;
using ::android::hardware::usb::V1_0::Status;

class Usb : public IUsb {
  public:
    Return<void> switchRole(const hidl_string& portName, const PortRole& role) override {
        sp<IUsbCallback> callback = getCallback();
        if (callback != nullptr) {
            Return<void> ret = callback->notifyRoleSwitchStatus(portName, role, Status::ERROR);
            if (!ret.isOk()) ALOGE("notifyRoleSwitchStatus: %s", ret.description().c_str());
        }
        return Void();
    }

    Return<void> setCallback(const sp<IUsbCallback>& callback) override {
        std::lock_guard<std::mutex> lock(mLock);
        mCallback = callback;
        return Void();
    }

    Return<void> queryPortStatus() override {
        sp<IUsbCallback> callback = getCallback();
        if (callback == nullptr) return Void();

        hidl_vec<PortStatus> ports;
        ports.resize(1);
        ports[0].portName = "usb0";
        ports[0].currentDataRole = PortDataRole::DEVICE;
        ports[0].currentPowerRole = PortPowerRole::SINK;
        ports[0].currentMode = PortMode::UFP;
        ports[0].canChangeMode = false;
        ports[0].canChangeDataRole = false;
        ports[0].canChangePowerRole = false;
        ports[0].supportedModes = PortMode::UFP;

        Return<void> ret = callback->notifyPortStatusChange(ports, Status::SUCCESS);
        if (!ret.isOk()) ALOGE("notifyPortStatusChange: %s", ret.description().c_str());
        return Void();
    }

  private:
    sp<IUsbCallback> getCallback() {
        std::lock_guard<std::mutex> lock(mLock);
        return mCallback;
    }

    std::mutex mLock;
    sp<IUsbCallback> mCallback;
};

int main() {
    configureRpcThreadpool(1, true /* callerWillJoin */);
    sp<IUsb> service = new Usb();
    if (service->registerAsService() != ::android::OK) {
        ALOGE("Could not register the USB HAL");
        return 1;
    }
    joinRpcThreadpool();
    return 1;
}
