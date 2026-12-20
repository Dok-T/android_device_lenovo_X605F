# SPDX-License-Identifier: Apache-2.0
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := iwpriv
LOCAL_SRC_FILES := src/iwpriv.c src/iwlib.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/src
LOCAL_SHARED_LIBRARIES := libm
LOCAL_CFLAGS := -Wno-error
include $(BUILD_EXECUTABLE)
