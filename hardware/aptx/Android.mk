#
# Qualcomm aptX and aptX HD encoders for Bluetooth, unchanged from AOSP (Apache 2.0):
# platform/packages/modules/Bluetooth, tag android-14.0.0_r1 (cbb30d721ad3), system/embdrv/encoder_for_{aptx,aptxhd}.
# The Bluetooth stack loads them by these file names and offers aptX only when they exist.
#
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE := libaptX_encoder
LOCAL_MODULE_TAGS := optional

LOCAL_SRC_FILES := \
    aptx/src/ProcessSubband.c \
    aptx/src/QmfConv.c \
    aptx/src/QuantiseDifference.c \
    aptx/src/aptXbtenc.c

LOCAL_C_INCLUDES := $(LOCAL_PATH)/aptx/include
LOCAL_CFLAGS := -O2 -Wall -Wextra

include $(BUILD_SHARED_LIBRARY)

include $(CLEAR_VARS)

LOCAL_MODULE := libaptXHD_encoder
LOCAL_MODULE_TAGS := optional

LOCAL_SRC_FILES := \
    aptxhd/src/ProcessSubband.c \
    aptxhd/src/QmfConv.c \
    aptxhd/src/QuantiseDifference.c \
    aptxhd/src/aptXHDbtenc.c

LOCAL_C_INCLUDES := $(LOCAL_PATH)/aptxhd/include
LOCAL_CFLAGS := -O2 -Wall -Wextra

include $(BUILD_SHARED_LIBRARY)
