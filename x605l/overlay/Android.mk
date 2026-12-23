LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_PACKAGE_NAME := X605LFrameworkOverlay
LOCAL_MODULE_TAGS := optional
LOCAL_CERTIFICATE := platform
LOCAL_PRIVATE_PLATFORM_APIS := true
# vendor/overlay on Android 9 and on Android 10
LOCAL_VENDOR_MODULE := true

include $(BUILD_RRO_PACKAGE)
