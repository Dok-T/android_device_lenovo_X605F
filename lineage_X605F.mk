#
# Copyright (C) 2017 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#

# First starts of this version: ADB is open without a question on the screen and SELinux only reports. Never for daily
# use. tools/ci/split/part.sh sets it for the builds that ask for it.
X605F_BRINGUP := false
ifeq ($(X605F_BRINGUP),true)
WITH_ADB_INSECURE := true
endif

# Inherit from those products. Most specific first.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/product_launched_with_o_mr1.mk)

# Inherit some common LineageOS stuff.
$(call inherit-product, vendor/lineage/config/common_full_tablet_wifionly.mk)

# Inherit device configuration
$(call inherit-product, device/lenovo/X605F/device.mk)

# Device identifier. This must come after all inclusions
PRODUCT_NAME := lineage_X605F
PRODUCT_DEVICE := X605F
PRODUCT_BRAND := Lenovo
PRODUCT_MODEL := Lenovo TB-X605F
PRODUCT_MANUFACTURER := LENOVO

PRODUCT_GMS_CLIENTID_BASE := android-lenovo

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="tab5_m10_row_wifi-user 9 PKQ1.190319.001 TB-X605F_U release-keys" \
    BuildFingerprint=Lenovo/LenovoTB-X605F/X605F:9/PKQ1.190319.001/S210126_191029_ROW:user/release-keys
