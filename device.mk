LOCAL_PATH := device/lenovo/X605F
#
# Copyright (C) 2017-2018 The LineageOS Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# Get vendor-specific stuff
$(call inherit-product, vendor/lenovo/X605F/X605F-vendor.mk)

# Overlay
DEVICE_PACKAGE_OVERLAYS += \
    $(LOCAL_PATH)/overlay \
    $(LOCAL_PATH)/overlay-lineage

# Properties
-include $(LOCAL_PATH)/vendor_prop.mk

# AAPT - screen density (224ppi=hdpi)
PRODUCT_AAPT_CONFIG := normal
PRODUCT_AAPT_PREF_CONFIG := hdpi

# Device characteristics
PRODUCT_CHARACTERISTICS := tablet

# Android ID (AID) file system configs
PRODUCT_PACKAGES += \
    fs_config_files

# 4G model (TB-X605L)
$(call inherit-product, $(LOCAL_PATH)/x605l/x605l.mk)

# Audio
PRODUCT_PACKAGES += \
    audio.a2dp.default \
    android.hardware.audio@2.0-impl \
    android.hardware.audio@2.0-service \
    android.hardware.audio.effect@2.0-impl \
    android.hardware.audio@5.0-impl \
    android.hardware.audio.effect@5.0-impl \
    android.hardware.soundtrigger@2.0-impl \
    android.hardware.soundtrigger@2.1-impl

# Needed by the stock vendor audio and camera HALs, which are 32 bit
PRODUCT_PACKAGES += \
    libaudioroute \
    android.frameworks.displayservice@1.0

# TODO
#    audiod \
#    audio.primary.msm8953 \
#    audio.r_submix.default \
#    audio.usb.default \
#    libaudio-resampler \
#    libaudioroute \
#    libqcompostprocbundle \
#    libqcomvisualizer \
#    libqcomvoiceprocessing \
#    libtinycompress \
#    tinymix \

PRODUCT_COPY_FILES += $(foreach audio_config, $(wildcard $(LOCAL_PATH)/configs/audio/*), \
    $(audio_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/, $(notdir $(audio_config))) )

# Included by audio_policy_configuration.xml
PRODUCT_COPY_FILES += \
    frameworks/av/services/audiopolicy/config/a2dp_audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/a2dp_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/default_volume_tables.xml:$(TARGET_COPY_OUT_VENDOR)/etc/default_volume_tables.xml \
    frameworks/av/services/audiopolicy/config/r_submix_audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/r_submix_audio_policy_configuration.xml \
    frameworks/av/services/audiopolicy/config/usb_audio_policy_configuration.xml:$(TARGET_COPY_OUT_VENDOR)/etc/usb_audio_policy_configuration.xml

# ViPER4Android replaces AudioFX and MusicFX (viper/Android.mk). audio_effects.xml is the AOSP file with its driver.
PRODUCT_PACKAGES += \
    ViPER4Android

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/viper/audio_effects.xml:$(TARGET_COPY_OUT_VENDOR)/etc/audio_effects.xml \
    $(LOCAL_PATH)/viper/lib/libv4a_re.so:$(TARGET_COPY_OUT_VENDOR)/lib/soundfx/libv4a_re.so \
    $(LOCAL_PATH)/viper/lib64/libv4a_re.so:$(TARGET_COPY_OUT_VENDOR)/lib64/soundfx/libv4a_re.so \
    $(LOCAL_PATH)/viper/privapp-permissions-viper4android.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-viper4android.xml

# bluetooth: android.hardware.bluetooth@1.0-service-qti is a stock file. The generic service would register
# the same interface.
PRODUCT_PACKAGES += \
    libbt-vendor \
    libbthost_if \
    android.hardware.bluetooth@1.0-impl-qti

# Camera
PRODUCT_PACKAGES += \
    Snap \
    camera.msm8953 \
    libmm-qcamera

# Camera - hidl
PRODUCT_PACKAGES += \
    android.hardware.camera.provider@2.4-impl \
    android.hardware.camera.provider@2.4-service

# Display
PRODUCT_PACKAGES += \
    libvulkan \
    android.hardware.renderscript@1.0-impl \
    vendor.display.config@1.0

# DRM - hidl
PRODUCT_PACKAGES += \
    android.hardware.drm@1.0-impl \
    android.hardware.drm@1.0-service \
    android.hardware.drm@1.2-service.clearkey

# FM
PRODUCT_PACKAGES += \
    FM2 \
    libqcomfm_jni \
    qcom.fmradio

# GPS
PRODUCT_PACKAGES += \
    libcurl \
#    libgnss \
#    libgnsspps

PRODUCT_COPY_FILES += $(foreach gps_config, $(wildcard $(LOCAL_PATH)/configs/gps/*), \
    $(gps_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/, $(notdir $(gps_config))) )

# gps - hidl
PRODUCT_PACKAGES += \
    android.hardware.gnss@1.0-impl-qti

# graphics - hidl
PRODUCT_PACKAGES += \
    android.hardware.graphics.allocator@2.0-impl \
    android.hardware.graphics.allocator@2.0-service \
    android.hardware.graphics.composer@2.1-impl \
    android.hardware.graphics.composer@2.1-service 

# Health
PRODUCT_PACKAGES += \
    android.hardware.health@2.0-service

# dummy HIDL lib
PRODUCT_PACKAGES += \
    android.hidl.base@1.0

# init - vendor-provided service definitions (executed by init scripts)
PRODUCT_COPY_FILES += \
    $(foreach vendor_service, $(wildcard $(LOCAL_PATH)/configs/init/*.rc), \
      $(vendor_service):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/init/, $(notdir $(vendor_service))) )

PRODUCT_COPY_FILES += \
    $(foreach vendor_hw_service, $(wildcard $(LOCAL_PATH)/configs/init/hw/*.rc), \
      $(vendor_hw_service):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/init/hw/, $(notdir $(vendor_hw_service))) )

PRODUCT_COPY_FILES += \
    $(foreach vendor_service_bin, $(wildcard $(LOCAL_PATH)/configs/init/bin/*.sh), \
      $(vendor_service_bin):$(addprefix $(TARGET_COPY_OUT_VENDOR)/bin/, $(notdir $(vendor_service_bin))) )

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/init.recovery.qcom.rc:root/init.recovery.qcom.rc \
    $(LOCAL_PATH)/configs/init.qcom.rc:root/init.qcom.rc \
    $(LOCAL_PATH)/configs/fstab.qcom:$(TARGET_COPY_OUT_VENDOR)/etc/fstab.qcom \
    $(LOCAL_PATH)/configs/ueventd.rc:$(TARGET_COPY_OUT_VENDOR)/ueventd.rc

# input
PRODUCT_COPY_FILES += $(foreach input_config, $(wildcard $(LOCAL_PATH)/configs/keylayouts/*), \
    $(input_config):$(addprefix system/usr/keylayout/, $(notdir $(input_config))) )

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/excluded-input-devices.xml:system/etc/excluded-input-devices.xml

# IPC router config
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/sec_config:$(TARGET_COPY_OUT_VENDOR)/etc/sec_config

# IRQ
PRODUCT_COPY_FILES += $(foreach irq_config, $(wildcard $(LOCAL_PATH)/configs/irqbalance/*), \
    $(irq_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/, $(notdir $(irq_config))) )

# Light: backlight and RGB LED
PRODUCT_PACKAGES += \
    android.hardware.light@2.0-service.x605f

# Media
PRODUCT_PACKAGES += \
    libstagefrighthw    

# Media - codecs - device-specific
PRODUCT_COPY_FILES += $(foreach media_config, $(wildcard $(LOCAL_PATH)/configs/media/*), \
    $(media_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/, $(notdir $(media_config))) )

# Media - profiles: the stock vendor file uses the "vga" quality, unknown to AOSP, and libmedia aborts on it.
# Ship our copy in system so that it also applies on top of the stock vendor image.
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/media/media_profiles_vendor.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/media_profiles_x605f.xml

# Media - codecs - standard google codecs we need
PRODUCT_COPY_FILES += \
    frameworks/av/media/libstagefright/data/media_codecs_google_telephony.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_telephony.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_video.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_video.xml \
    frameworks/av/media/libstagefright/data/media_codecs_google_video_le.xml:$(TARGET_COPY_OUT_VENDOR)/etc/media_codecs_google_video_le.xml

# Display: the module of Lenovo needs this library, which is built for the GraphicBuffer of Android 10
PRODUCT_PACKAGES += \
    libgpu_tonemapper

# Memtrack - hidl
PRODUCT_PACKAGES += \
    android.hardware.memtrack@1.0-impl \
    android.hardware.memtrack@1.0-service

# Misc
PRODUCT_PACKAGES += \
    telephony-ext

# Net
PRODUCT_PACKAGES += \
    libandroid_net \
    netutils-wrapper-1.0

# Bluetooth: aptX and aptX HD encoders, loaded by the Bluetooth stack
PRODUCT_PACKAGES += \
    libaptX_encoder \
    libaptXHD_encoder

# Developer verification of Google: an empty application takes the name of its service
PRODUCT_PACKAGES += \
    X605FVerifierPlaceholder

# KernelSU Next manager: no module, so nothing in the ROM, without the 4.19 kernel (ksu-next/Android.mk)
PRODUCT_PACKAGES += \
    x605f-ksu-next

# USB: port status, without it Settings greys out file transfer
PRODUCT_PACKAGES += \
    android.hardware.usb@1.0-service.x605f

# Touchscreen gestures of LineageOS
PRODUCT_PACKAGES += \
    vendor.lineage.touch@1.0-service.x605f

# Thermal: the service comes from the vendor files, the library knows the zones of both kernels
PRODUCT_PACKAGES += \
    thermal.qcom

# Permissions
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.bluetooth.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.bluetooth.xml \
    frameworks/native/data/etc/android.hardware.bluetooth_le.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.bluetooth_le.xml \
    frameworks/native/data/etc/android.hardware.camera.autofocus.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.camera.autofocus.xml \
    frameworks/native/data/etc/android.hardware.camera.front.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.camera.front.xml \
    frameworks/native/data/etc/android.hardware.location.gps.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.location.gps.xml \
    frameworks/native/data/etc/android.hardware.opengles.aep.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.opengles.aep.xml \
    frameworks/native/data/etc/android.hardware.sensor.accelerometer.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.sensor.accelerometer.xml \
    frameworks/native/data/etc/android.hardware.sensor.stepcounter.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.sensor.stepcounter.xml \
    frameworks/native/data/etc/android.hardware.sensor.stepdetector.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.sensor.stepdetector.xml \
    frameworks/native/data/etc/android.hardware.touchscreen.multitouch.jazzhand.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.touchscreen.multitouch.jazzhand.xml \
    frameworks/native/data/etc/android.hardware.usb.accessory.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.usb.accessory.xml \
    frameworks/native/data/etc/android.hardware.usb.host.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.usb.host.xml \
    frameworks/native/data/etc/android.hardware.vulkan.compute-0.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.vulkan.compute-0.xml \
    frameworks/native/data/etc/android.hardware.vulkan.level-0.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.vulkan.level-0.xml \
    frameworks/native/data/etc/android.hardware.vulkan.version-1_1.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.vulkan.version-1_1.xml \
    frameworks/native/data/etc/android.hardware.wifi.direct.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.wifi.direct.xml \
    frameworks/native/data/etc/android.hardware.wifi.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.wifi.xml \
    frameworks/native/data/etc/android.software.midi.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.software.midi.xml \
    frameworks/native/data/etc/android.software.sip.voip.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.software.sip.voip.xml \
    frameworks/native/data/etc/handheld_core_hardware.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/handheld_core_hardware.xml \

# Public Libraries
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/public.libraries.txt:$(TARGET_COPY_OUT_VENDOR)/etc/public.libraries.txt

# QTI
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/privapp-permissions-qti.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/privapp-permissions-qti.xml \
    $(LOCAL_PATH)/configs/hidl-manager-old-name.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/hidl-manager-old-name.xml

# Libraries that the software video codecs look for (vndk/Android.mk)
PRODUCT_PACKAGES += \
    vndk-sp

# Qualcomm dependencies
PRODUCT_PACKAGES += \
    libtinyxml \
    libxml2

# Seccomp
PRODUCT_COPY_FILES += $(foreach seccomp_config, $(wildcard $(LOCAL_PATH)/configs/seccomp_policy/*), \
    $(seccomp_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/seccomp_policy/, $(notdir $(seccomp_config))) )

# Sensors
PRODUCT_COPY_FILES += $(foreach sensor_config, $(wildcard $(LOCAL_PATH)/configs/sensors/*), \
    $(sensor_config):$(addprefix $(TARGET_COPY_OUT_VENDOR)/etc/sensors/, $(notdir $(sensor_config))) )

# Sensors - hidl
PRODUCT_PACKAGES += \
    android.hardware.sensors@1.0-impl \
    android.hardware.sensors@1.0-service

# Create a link for sensors.qcom which expects the default sensor configuration at /etc/sensors
# To be able to move this file to /vendor a link /vendor/snsc is created, which points to
# /vendor/etc/sensors
CREATE_SYMLINKS += \
    /vendor/etc/sensors:/vendor/snsc

# Stock libraries link to these
PRODUCT_PACKAGES += \
    libjson \
    librmnetctl

# Remote file system of the DSPs, served by tftp_server
CREATE_SYMLINKS += \
    /mnt/vendor/persist/rfs/msm/adsp:/vendor/rfs/msm/adsp/readwrite \
    /data/vendor/tombstones/rfs/lpass:/vendor/rfs/msm/adsp/ramdumps \
    /mnt/vendor/persist/hlos_rfs/shared:/vendor/rfs/msm/adsp/hlos \
    /mnt/vendor/persist/rfs/shared:/vendor/rfs/msm/adsp/shared \
    /vendor/firmware_mnt:/vendor/rfs/msm/adsp/readonly/firmware \
    /vendor/firmware:/vendor/rfs/msm/adsp/readonly/vendor/firmware \
    /mnt/vendor/persist/rfs/msm/cdsp:/vendor/rfs/msm/cdsp/readwrite \
    /data/vendor/tombstones/rfs/cdsp:/vendor/rfs/msm/cdsp/ramdumps \
    /mnt/vendor/persist/hlos_rfs/shared:/vendor/rfs/msm/cdsp/hlos \
    /mnt/vendor/persist/rfs/shared:/vendor/rfs/msm/cdsp/shared \
    /vendor/firmware_mnt:/vendor/rfs/msm/cdsp/readonly/firmware \
    /vendor/firmware:/vendor/rfs/msm/cdsp/readonly/vendor/firmware \
    /mnt/vendor/persist/rfs/msm/slpi:/vendor/rfs/msm/slpi/readwrite \
    /data/vendor/tombstones/rfs/slpi:/vendor/rfs/msm/slpi/ramdumps \
    /mnt/vendor/persist/hlos_rfs/shared:/vendor/rfs/msm/slpi/hlos \
    /mnt/vendor/persist/rfs/shared:/vendor/rfs/msm/slpi/shared \
    /vendor/firmware_mnt:/vendor/rfs/msm/slpi/readonly/firmware \
    /vendor/firmware:/vendor/rfs/msm/slpi/readonly/vendor/firmware \
    /mnt/vendor/persist/rfs/msm/mpss:/vendor/rfs/msm/mpss/readwrite \
    /data/vendor/tombstones/rfs/modem:/vendor/rfs/msm/mpss/ramdumps \
    /mnt/vendor/persist/hlos_rfs/shared:/vendor/rfs/msm/mpss/hlos \
    /mnt/vendor/persist/rfs/shared:/vendor/rfs/msm/mpss/shared \
    /vendor/firmware_mnt:/vendor/rfs/msm/mpss/readonly/firmware \
    /vendor/firmware:/vendor/rfs/msm/mpss/readonly/vendor/firmware \
    /mnt/vendor/persist/rfs/apq/gnss:/vendor/rfs/apq/gnss/readwrite \
    /data/vendor/tombstones/rfs/modem:/vendor/rfs/apq/gnss/ramdumps \
    /mnt/vendor/persist/hlos_rfs/shared:/vendor/rfs/apq/gnss/hlos \
    /mnt/vendor/persist/rfs/shared:/vendor/rfs/apq/gnss/shared \
    /vendor/firmware_mnt:/vendor/rfs/apq/gnss/readonly/firmware \
    /vendor/firmware:/vendor/rfs/apq/gnss/readonly/vendor/firmware

# Tablet settings: LED, display colours, touch, performance, battery
PRODUCT_PACKAGES += \
    X605FSettings

# The tablet as a keyboard, a drive or a webcam for a PC
PRODUCT_PACKAGES += \
    X605FUsbTools \
    x605f_usbd

# Audio CDs in a USB drive. vold mounts the discs with files (patches/system/vold)
PRODUCT_PACKAGES += \
    X605FCdPlayer \
    x605f_cdd

# Firmware of USB Wi-Fi and Ethernet adapters
PRODUCT_COPY_FILES += \
    $(call find-copy-subdir-files,*,$(LOCAL_PATH)/prebuilt/usb-wifi-firmware,$(TARGET_COPY_OUT_VENDOR)/firmware)

# Face unlock with the front camera
PRODUCT_PACKAGES += \
    X605FFaceUnlock

# Starts the face service of Android, which asks X605FFaceUnlock for the apps that want a biometric: see AppFaceDaemon
# in patches/frameworks/base
PRODUCT_COPY_FILES += \
    frameworks/native/data/etc/android.hardware.biometrics.face.xml:$(TARGET_COPY_OUT_VENDOR)/etc/permissions/android.hardware.biometrics.face.xml

# System Properties
-include $(LOCAL_PATH)/system_prop.mk

# Whitelist
PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/configs/qti_whitelist.xml:system/etc/sysconfig/qti_whitelist.xml

############# start wifi #############
# Wifi
# TODO
PRODUCT_PACKAGES += \
    wcnss_service \
    libwifi-hal-qcom \
    wpa_supplicant \
    wificond \
    hostapd \
    libwcnss_qmi

#    wifilogd \
#    libqsap_sdk \
#    libQWiFiSoftApCfg \
#    wpa_supplicant.conf \
#    libqmi_cci \
#    libmdmdetect \
#    libqmiservices \

# wifi - hidl
PRODUCT_PACKAGES += \
    android.hardware.wifi@1.0-service \
    android.hardware.wifi.supplicant@1.0-service

# /vendor/etc/wifi
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/p2p_supplicant_overlay.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/p2p_supplicant_overlay.conf
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/wpa_supplicant.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/wpa_supplicant.conf
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/wpa_supplicant_overlay.conf:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/wpa_supplicant_overlay.conf
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/WCNSS_qcom_cfg.ini:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/WCNSS_qcom_cfg.ini

# /vendor/firmware/wlan/prima
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/WCNSS_qcom_wlan_nv.bin:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/WCNSS_wlan_dictionary.dat:$(TARGET_COPY_OUT_VENDOR)/firmware/wlan/prima/WCNSS_wlan_dictionary.dat

# /system/etc/firmware/wlan/prima  (in proprietary-files.txt)
#PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/WCNSS_cfg.dat:system/etc/firmware/wlan/prima/WCNSS_cfg.dat

# /system/etc/hostapd
PRODUCT_COPY_FILES += $(LOCAL_PATH)/configs/wifi/hostapd_default.conf:system/etc/hostapd/hostapd_default.conf 

# symlink to WCNSS_qcom_cfg.ini
CREATE_SYMLINKS += \
    /vendor/etc/wifi/WCNSS_qcom_cfg.ini:/vendor/firmware/wlan/prima/WCNSS_qcom_cfg.ini

# symlink to iwpriv, which some modules expect in system/xbin
CREATE_SYMLINKS += \
    /system/bin/iwpriv:/system/xbin/iwpriv

############# end wifi #############

###
# add some JARs to the BOOTCLASSPATH
###
PRODUCT_BOOT_JARS += \
    qcom.fmradio 
# TODO these are in BOOTCLASSPATH of stock M10 - do we need them pre-loaded?
#    com.qualcomm.qti.camera \
#    ifaa_fw \
#    QPerformance \
#    tcmiface \
#    telephony-ext \
#    UxPerformance \
#    WfdCommon


# init.target.rc requires the wireless extensions utility.
PRODUCT_PACKAGES += iwpriv
