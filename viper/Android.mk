#
# ViPER4Android, the control application of the ViPERFX_RE driver (GPL-3.0). tools/fetch-viper.sh downloads the
# official release and its signature is kept: the build must not change this file.
#
LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_DEVICE),X605F)

ifeq ($(wildcard $(LOCAL_PATH)/ViPER4Android.apk),)
$(error $(LOCAL_PATH)/ViPER4Android.apk is missing: run tools/fetch-viper.sh in the device tree)
endif

include $(CLEAR_VARS)
LOCAL_MODULE := ViPER4Android
LOCAL_MODULE_CLASS := APPS
LOCAL_MODULE_TAGS := optional
LOCAL_MODULE_SUFFIX := $(COMMON_ANDROID_PACKAGE_SUFFIX)
LOCAL_SRC_FILES := ViPER4Android.apk
LOCAL_CERTIFICATE := PRESIGNED
LOCAL_PRIVILEGED_MODULE := true
LOCAL_DEX_PREOPT := false
LOCAL_OVERRIDES_PACKAGES := AudioFX MusicFX
include $(BUILD_PREBUILT)

endif
