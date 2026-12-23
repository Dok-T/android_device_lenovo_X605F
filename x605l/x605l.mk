# SPDX-License-Identifier: Apache-2.0
# TB-X605L, the 4G model. The ROM is the same as on the Wi-Fi TB-X605F: init/init_x605f.cpp recognizes the model at
# boot, and sets ro.boot.product.hardware.sku to "lte" on this one. The files below are only read with that SKU.
# Owners report mobile data and SMS, but no voice calls, on this model: there is no dialer.
X605L_PATH := device/lenovo/X605F/x605l

PRODUCT_COPY_FILES += \
    $(X605L_PATH)/manifest_lte.xml:$(TARGET_COPY_OUT_VENDOR)/odm/etc/vintf/manifest_lte.xml \
    frameworks/native/data/etc/android.hardware.telephony.gsm.xml:$(TARGET_COPY_OUT_VENDOR)/odm/etc/permissions/sku_lte/android.hardware.telephony.gsm.xml

# SMS capable, on this model only
PRODUCT_PACKAGES += \
    X605LFrameworkOverlay

# The tablet settings app disables messaging on the Wi-Fi model
PRODUCT_PACKAGES += \
    CarrierConfig \
    CarrierDefaultApp \
    messaging

# Needed by the Lenovo radio service (vendor/bin/hw/qcrild)
PRODUCT_PACKAGES += \
    android.hardware.radio@1.2 \
    android.hardware.radio.config@1.0 \
    android.hardware.secure_element@1.0
