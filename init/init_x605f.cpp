/*
   Copyright (c) 2015, The Linux Foundation. All rights reserved.
   Copyright (C) 2016 The CyanogenMod Project.
   Copyright (C) 2017-2018 The LineageOS Project.

   Redistribution and use in source and binary forms, with or without
   modification, are permitted provided that the following conditions are
   met:
    * Redistributions of source code must retain the above copyright
      notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
      copyright notice, this list of conditions and the following
      disclaimer in the documentation and/or other materials provided
      with the distribution.
    * Neither the name of The Linux Foundation nor the names of its
      contributors may be used to endorse or promote products derived
      from this software without specific prior written permission.

   THIS SOFTWARE IS PROVIDED "AS IS" AND ANY EXPRESS OR IMPLIED
   WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
   MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NON-INFRINGEMENT
   ARE DISCLAIMED.  IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS
   BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
   CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
   SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR
   BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
   WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
   OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN
   IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

#include <android-base/properties.h>

#define _REALLY_INCLUDE_SYS__SYSTEM_PROPERTIES_H_
#include <sys/_system_properties.h>

#include <string>

#include "vendor_init.h"

namespace {

// The parts of the image that have their own copy of the ro.product.* properties
constexpr const char* kSources[] = {"", "bootimage.", "odm.", "product.", "system.", "system_ext.", "vendor."};

void setProperty(const std::string& name, const std::string& value) {
    prop_info* info = const_cast<prop_info*>(__system_property_find(name.c_str()));
    if (info != nullptr) {
        __system_property_update(info, value.c_str(), value.length());
    } else {
        __system_property_add(name.c_str(), name.length(), value.c_str(), value.length());
    }
}

void setProductProperty(const std::string& name, const std::string& value) {
    for (const char* source : kSources) setProperty(std::string("ro.product.") + source + name, value);
}

}  // namespace

// One ROM for the Wi-Fi TB-X605F and the 4G TB-X605L. LK writes androidboot.baseband from the chip: "msm" for the
// SDM450 of the TB-X605L, "apq" for the SDA450 of the TB-X605F, which has no mobile network. The properties of the
// build are those of the TB-X605F.
void vendor_load_properties() {
    if (android::base::GetProperty("ro.boot.baseband", "") == "msm") {
        // The package manager and vintf then read the files that x605l/ installs for this SKU
        setProperty("ro.boot.product.hardware.sku", "lte");
        // No Lenovo fingerprint of the TB-X605L is known: the one of the TB-X605F stays
        setProductProperty("device", "X605L");
        setProductProperty("model", "Lenovo TB-X605L");
        setProductProperty("name", "LenovoTB-X605L");
        setProperty("ro.build.product", "X605L");
    } else {
        setProperty("ro.radio.noril", "yes");
    }
}
