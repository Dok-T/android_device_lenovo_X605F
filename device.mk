#
# Copyright (C) 2017-2018 The LineageOS Project
#
# SPDX-License-Identifier: Apache-2.0
#
# Android 15. The choice of the services follows device/xiaomi/mithorium-common (lineage-22.2), which runs the same
# Qualcomm sources with a 4.19 kernel on the close MSM8937.

LOCAL_PATH := device/lenovo/X605F

# Lenovo and Qualcomm files. They are not in the public builds: without them the tree is analysed and compiled, and the
# result does not start on the tablet.
$(call inherit-product-if-exists, vendor/lenovo/X605F/X605F-vendor.mk)

# Common definitions for Qualcomm
$(call inherit-product, hardware/qcom-caf/common/common.mk)

# Storage without sdcardfs, which the 4.19 kernel does not need
$(call inherit-product, $(SRC_TARGET_DIR)/product/emulated_storage.mk)

PRODUCT_SOONG_NAMESPACES += \
    $(LOCAL_PATH) \
    hardware/google/interfaces \
    hardware/google/pixel \
    vendor/qcom/opensource/usb/etc

# Boot animation: the tablet starts in landscape, see ro.bootanim in system.prop
TARGET_SCREEN_HEIGHT := 1200
TARGET_SCREEN_WIDTH := 1920
TARGET_BOOTANIMATION_HALF_RES := true

# Device characteristics
PRODUCT_CHARACTERISTICS := tablet
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := hdpi

# Overlays
DEVICE_PACKAGE_OVERLAYS += \
    $(LOCAL_PATH)/overlay \
    $(LOCAL_PATH)/overlay-lineage

PRODUCT_ENFORCE_RRO_TARGETS := *

# Garbage collector: CONFIG_USERFAULTFD is in the kernel
PRODUCT_ENABLE_UFFD_GC := true
PRODUCT_SET_DEBUGFS_RESTRICTIONS := true
PRODUCT_SYSTEM_SERVER_COMPILER_FILTER := speed-profile

# Android 15 only checks the applications of the image ("verify") and compiles them on the tablet after days of use.
# The eight Cortex-A53 cores are slow at it: compile the ones with a screen during the build. SystemUI and the home
# screen already are.
PRODUCT_DEXPREOPT_SPEED_APPS += \
    Aperture \
    Camelot \
    Contacts \
    DeskClock \
    DocumentsUI \
    Etar \
    ExactCalculator \
    FMRadio \
    Glimpse \
    IntentResolver \
    Jelly \
    LatinIME \
    LineageParts \
    PackageInstaller \
    Recorder \
    Settings \
    SettingsIntelligence \
    ThemePicker \
    Twelve \
    Updater \
    X605FCdPlayer \
    X605FFaceUnlock \
    X605FSettings \
    X605FUsbTools

# Init
$(call soong_config_set,libinit,vendor_init_lib,//$(LOCAL_PATH):libinit_x605f)

PRODUCT_PACKAGES += \
    fstab.qcom \
    fstab.qcom.ramdisk \
    init.class_main.sh \
    init.qcom.early_boot.sh \
    init.qcom.post_boot.sh \
    init.qcom.rc \
    init.qcom.sensors.sh \
    init.qcom.sh \
    init.qcom.usb.rc \
    init.qcom.usb.sh \
    init.qti.dcvs.sh \
    init.qti.qseecomd.sh \
    init.recovery.qcom.rc \
    init.target.rc \
    init.x605f.persist.sh \
    init.x605f.rc \
    ueventd.qcom.rc

# Mount points
PRODUCT_PACKAGES += \
    vendor_dsp_mountpoint \
    vendor_firmware_mnt_mountpoint

# File system in the ramdisk
PRODUCT_PACKAGES += \
    e2fsck_ramdisk \
    resize2fs_ramdisk \
    tune2fs_ramdisk

# Features. handheld_core_hardware has the basic ones, as in 16.0 and 17.1. Without it Android 15 does not start the
# backup service (Seedvault crashes) and offers no PIN, pattern or password
PRODUCT_COPY_FILES += $(foreach f, \
    android.hardware.audio.low_latency \
    android.hardware.bluetooth \
    android.hardware.bluetooth_le \
    android.hardware.camera.autofocus \
    android.hardware.camera.front \
    android.hardware.location.gps \
    android.hardware.opengles.aep \
    android.hardware.sensor.accelerometer \
    android.hardware.sensor.stepcounter \
    android.hardware.sensor.stepdetector \
    android.hardware.touchscreen.multitouch.jazzhand \
    android.hardware.usb.accessory \
    android.hardware.usb.host \
    android.hardware.vulkan.compute-0 \
    android.hardware.vulkan.level-0 \
    android.hardware.vulkan.version-1_1 \
    android.hardware.wifi.direct \
    android.hardware.wifi \
    android.software.ipsec_tunnels \
    android.software.midi \
    android.software.print \
    handheld_core_hardware, \
    frameworks/native/data/etc/$(f).xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/$(f).xml)

# Audio
PRODUCT_PACKAGES += \
    android.hardware.audio.effect@7.0-impl \
    android.hardware.audio.service \
    android.hardware.audio@7.0-impl \
    android.hardware.bluetooth.audio-impl \
    android.hardware.soundtrigger@2.1-impl \
    audio.bluetooth.default \
    audio.primary.msm8953 \
    audio.r_submix.default \
    audio.usb.default \
    liba2dpoffload \
    libaudio-resampler \
    libaudiopreprocessing \
    libaudioroute \
    libbatterylistener \
    libcomprcapture \
    libexthwplugin \
    libhdmiedid \
    libhfp \
    libqcompostprocbundle \
    libqcomvisualizer \
    libqcomvoiceprocessing \
    libsndmonitor \
    libspkrprot \
    libtinycompress \
    libvolumelistener

PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*,$(LOCAL_PATH)/configs/audio/,$(TARGET_COPY_OUT_VENDOR)/etc) \
    frameworks/av/services/audiopolicy/config/a2dp_in_audio_policy_configuration_7_0.xml:$(TARGET_COPY_OUT_VENDOR)/etc/a2dp_in_audio_policy_configuration_7_0.xml \
    frameworks/av/services/audiopolicy/config/bluetooth_audio_policy_configuration_7_0.xml:$(TARGET_COPY_OUT_VENDOR)/etc/bluetooth_audio_policy_configuration_7_0.xml \
    frameworks/av/services/audiopolicy/config/default_volume_tables.xml:$(TARGET_COPY_OUT_VENDOR)/etc/default_volume_tables.xml \
    frameworks/av/services/audiopolicy/config/r_submix_audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/r_submix_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/usb_audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/usb_audio_policy_configuration.xml

# Audio CDs of USB drives: player and daemon
PRODUCT_PACKAGES += \
    X605FCdPlayer

# Bluetooth: the service is a Lenovo file
PRODUCT_PACKAGES += \
    android.hardware.bluetooth@1.0.vendor \
    vendor.qti.hardware.bluetooth_audio@2.0.vendor

# Camera: the driver and mm-qcamera-daemon are Lenovo files, 32 bits
PRODUCT_PACKAGES += \
    android.frameworks.sensorservice@1.0.vendor \
    android.hardware.camera.provider-service_32.lineage \
    libstdc++_vendor \
    vendor.qti.hardware.camera.device@1.0.vendor

# Configstore
PRODUCT_PACKAGES += \
    disable_configstore

# Display
PRODUCT_PACKAGES += \
    android.frameworks.displayservice@1.0.vendor \
    android.hardware.graphics.allocator@2.0-impl \
    android.hardware.graphics.allocator@2.0-service \
    android.hardware.graphics.composer@2.1-service \
    android.hardware.graphics.mapper@2.0-impl-2.1 \
    gralloc.msm8953 \
    hwcomposer.qcom \
    libdisplayconfig \
    libgralloc.qti \
    libqdMetaData \
    libtinyxml \
    vendor.display.config@1.11.vendor \
    vendor.display.config@2.0.vendor \
    vendor.qti.hardware.memtrack-service

# DRM
PRODUCT_PACKAGES += \
    android.hardware.drm-service.clearkey \
    android.hardware.drm@1.4.vendor

# Face unlock with the front camera. The application is the face sensor of Android
PRODUCT_PACKAGES += \
    X605FFaceUnlock

PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.biometrics.face.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.biometrics.face.xml

# FM radio
PRODUCT_PACKAGES += \
    FMRadio \
    libfmjni

$(call soong_config_set_bool,libfmjni,no_fm_firmware,true)
$(call soong_config_set,libfmjni,vendor,qcom)

# Gatekeeper and Keymaster: the services are Lenovo files, which use the TrustZone. The ones of Android would answer to
# the same names.
PRODUCT_PACKAGES += \
    android.hardware.gatekeeper@1.0.vendor \
    android.hardware.keymaster@3.0.vendor

# GPS: the service is a Lenovo file
PRODUCT_PACKAGES += \
    android.hardware.gnss@1.0.vendor \
    android.hardware.gnss@1.1.vendor \
    libcurl.vendor \
    libsqlite.vendor

PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*,$(LOCAL_PATH)/configs/gps/,$(TARGET_COPY_OUT_VENDOR)/etc)

# Health
PRODUCT_PACKAGES += \
    android.hardware.health-service.qti \
    android.hardware.health-service.qti_recovery

# Charge limit, in the battery page of LineageOS
PRODUCT_PACKAGES += \
    vendor.lineage.health-service.default

$(call soong_config_set,lineage_health,charging_control_charging_path,/sys/class/power_supply/battery/battery_charging_enabled)

# HIDL
PRODUCT_PACKAGES += \
    android.hidl.base@1.0 \
    android.hidl.base@1.0.vendor \
    android.hidl.manager@1.0 \
    libhidltransport \
    libhidltransport.vendor \
    libhwbinder \
    libhwbinder.vendor

# Input
PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*.kl,$(LOCAL_PATH)/configs/keylayouts/,$(TARGET_COPY_OUT_VENDOR)/usr/keylayout) \
    $(LOCAL_PATH)/configs/excluded-input-devices.xml:$(TARGET_COPY_OUT_VENDOR)/etc/excluded-input-devices.xml

# IPC router, interrupts
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/sec_config:$(TARGET_COPY_OUT_VENDOR)/etc/sec_config \
    $(call find-copy-subdir-files,*.conf,$(LOCAL_PATH)/configs/irqbalance/,$(TARGET_COPY_OUT_VENDOR)/etc)

# Developer verification of Google: an empty application takes the name of its service
PRODUCT_PACKAGES += \
    X605FVerifierPlaceholder

# KernelSU Next manager, installed at the first start
PRODUCT_PACKAGES += \
    x605f-ksu-next

# Applications compiled after each start
PRODUCT_PACKAGES += \
    x605f-dexopt

# Light: backlight and RGB LED
PRODUCT_PACKAGES += \
    android.hardware.light-service.x605f

# Media
PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*.xml,$(LOCAL_PATH)/configs/media/,$(TARGET_COPY_OUT_VENDOR)/etc) \
    frameworks/av/media/libstagefright/data/media_codecs_google_audio.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_audio.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_c2.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_c2.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_c2_audio.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_c2_audio.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_c2_video.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_c2_video.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_telephony.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_telephony.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_video.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_video.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_video_le.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_video_le.xml

PRODUCT_PACKAGES += \
    libOmxCore \
    libOmxVdec \
    libOmxVenc \
    libavservices_minijail.vendor \
    libc2dcolorconvert \
    libmm-omxcore \
    libstagefrighthw

# System calls of the Lenovo video decoder that Android does not allow by default
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/seccomp_policy/mediacodec.policy:$(TARGET_COPY_OUT_VENDOR)/etc/seccomp_policy/mediacodec.policy

# Network
PRODUCT_PACKAGES += \
    android.system.net.netd@1.1.vendor \
    libjson \
    libnetutils.vendor \
    librmnetctl \
    libxml2

# Power
PRODUCT_PACKAGES += \
    android.hardware.power-service-qti \
    android.hardware.power@1.2.vendor

PRODUCT_COPY_FILES += \
    system/core/libprocessgroup/profiles/cgroups_28.json:$(TARGET_COPY_OUT_VENDOR)/etc/cgroups.json \
    system/core/libprocessgroup/profiles/task_profiles_28.json:$(TARGET_COPY_OUT_VENDOR)/etc/task_profiles.json

# Sensors
PRODUCT_PACKAGES += \
    android.hardware.sensors@1.0-impl \
    android.hardware.sensors@1.0-service \
    libpower.vendor \
    libsensorndkbridge

PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*.conf,$(LOCAL_PATH)/configs/sensors/,$(TARGET_COPY_OUT_VENDOR)/etc/sensors)

# Temperatures for Android. The service only reads them: the kernel and thermal-engine slow the chip down. It does not
# use the thresholds of the kernel, that belong to thermal-engine
PRODUCT_PACKAGES += \
    android.hardware.thermal-service.pixel

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/thermal_info_config.json:$(TARGET_COPY_OUT_VENDOR)/etc/thermal_info_config.json

# Libraries of Android 9 that the Lenovo files look for: Widevine and the modem settings use protobuf,
# dpmd uses the UTF-16 functions of libcutils
PRODUCT_PACKAGES += \
    libcutils_shim \
    libprotobuf-cpp-full-vendorcompat \
    libprotobuf-cpp-lite-vendorcompat

# Radio of the TB-X605L. The same files are in the image of the TB-X605F, where nothing starts them.
PRODUCT_PACKAGES += \
    android.hardware.radio@1.2.vendor \
    android.hardware.radio.config@1.0.vendor \
    android.hardware.radio.deprecated@1.0.vendor \
    android.hardware.secure_element@1.0.vendor \
    libssl.vendor

# Settings of the tablet
PRODUCT_PACKAGES += \
    X605FSettings

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/default-permissions-x605f.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/default-permissions/default-permissions-x605f.xml

# Touchscreen gestures of LineageOS
PRODUCT_PACKAGES += \
    vendor.lineage.touch-service.x605f

# USB
PRODUCT_PACKAGES += \
    android.hardware.usb.gadget-service.qti \
    android.hardware.usb@1.3-service.basic \
    usb_compositions.conf

# The tablet as a keyboard, a drive or a webcam for a PC
PRODUCT_PACKAGES += \
    X605FUsbTools

# Vibrator
PRODUCT_PACKAGES += \
    vendor.qti.hardware.vibrator.service

# ViPER4Android
PRODUCT_PACKAGES += \
    ViPER4Android

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/viper/audio_effects.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_effects.xml \
    $(LOCAL_PATH)/viper/privapp-permissions-viper4android.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-viper4android.xml

# Permissions of the Qualcomm applications
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/hidl-manager-old-name.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/hidl-manager-old-name.xml \
    $(LOCAL_PATH)/configs/privapp-permissions-qti.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-qti.xml \
    $(LOCAL_PATH)/configs/qti_whitelist.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/sysconfig/qti_whitelist.xml

# Wi-Fi
PRODUCT_PACKAGES += \
    android.hardware.wifi-service \
    hostapd \
    libcld80211 \
    libwcnss_qmi \
    libwifi-hal-ctrl \
    libwpa_client \
    wcnss_service.x605f \
    wificond \
    wpa_supplicant \
    wpa_supplicant.conf

PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*.conf,$(LOCAL_PATH)/configs/wifi/,$(TARGET_COPY_OUT_VENDOR)/etc/wifi) \
    $(call find-copy-subdir-files,*.ini,$(LOCAL_PATH)/configs/wifi/,$(TARGET_COPY_OUT_VENDOR)/etc/wifi)

PRODUCT_PACKAGES += \
    firmware_WCNSS_qcom_cfg.ini_symlink

# Calibration, the files of LineageOS 16.0 and 17.1 (tools/restore-prebuilts.sh). The usual link to the persist partition
# is not used: nothing shows that Lenovo put the file there. Only with the vendor tree: a trial build stays without it.
ifneq ($(wildcard vendor/lenovo/X605F/X605F-vendor.mk),)
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/wifi/WCNSS_qcom_wlan_nv.bin:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin \
    $(LOCAL_PATH)/configs/wifi/WCNSS_wlan_dictionary.dat:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_wlan_dictionary.dat
endif

PRODUCT_PACKAGES += \
    WifiOverlayX605F

# Firmware of USB Wi-Fi adapters. The drivers are in the kernel
PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*,$(LOCAL_PATH)/prebuilt/usb-wifi-firmware,$(TARGET_COPY_OUT_VENDOR)/firmware)
