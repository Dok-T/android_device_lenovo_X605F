LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE := x605f_usbd
LOCAL_MODULE_TAGS := optional
LOCAL_SRC_FILES := daemon/x605f_usbd.c
LOCAL_CFLAGS := -Wall -Wextra -Werror
LOCAL_SHARED_LIBRARIES := libcutils liblog libtinyalsa
LOCAL_INIT_RC := daemon/x605f_usbd.rc

include $(BUILD_EXECUTABLE)

include $(CLEAR_VARS)

LOCAL_MODULE_TAGS := optional
LOCAL_PACKAGE_NAME := X605FUsbTools
LOCAL_CERTIFICATE := platform
LOCAL_PRIVATE_PLATFORM_APIS := true
LOCAL_SRC_FILES := $(call all-java-files-under, src)
LOCAL_RESOURCE_DIR := $(LOCAL_PATH)/res
LOCAL_REQUIRED_MODULES := x605f_usbd

include $(BUILD_PACKAGE)
