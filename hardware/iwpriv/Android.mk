# SPDX-License-Identifier: Apache-2.0
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := iwpriv
LOCAL_SRC_FILES := src/iwpriv.c src/iwlib.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/src $(LOCAL_PATH)/include
LOCAL_SHARED_LIBRARIES := libm
# _BSD_SOURCE makes bionic's <string.h> provide bzero, which iwlib.c uses.
LOCAL_CFLAGS := -Wno-error -D_BSD_SOURCE
include $(BUILD_EXECUTABLE)
