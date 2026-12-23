#
# KernelSU Next manager, for the KernelSU driver of the 4.19 kernel (GPL-3.0, official signature kept:
# the kernel accepts no other). It is not named .apk here, so the ROM signature leaves it as it is.
#
LOCAL_PATH := $(call my-dir)

ifeq ($(X605F_KERNEL_4_19),true)

ifeq ($(wildcard $(LOCAL_PATH)/KernelSU_Next.apk),)
$(error $(LOCAL_PATH)/KernelSU_Next.apk is missing: run tools/fetch-ksu-next.sh in the device tree)
endif

include $(CLEAR_VARS)
LOCAL_MODULE := x605f-ksu-next
LOCAL_MODULE_CLASS := ETC
LOCAL_MODULE_TAGS := optional
LOCAL_MODULE_PATH := $(TARGET_OUT_ETC)/ksu-next
LOCAL_MODULE_STEM := install.sh
LOCAL_SRC_FILES := install.sh
LOCAL_INIT_RC := x605f-ksu-next.rc
LOCAL_REQUIRED_MODULES := x605f-ksu-next-manager
include $(BUILD_PREBUILT)

include $(CLEAR_VARS)
LOCAL_MODULE := x605f-ksu-next-manager
LOCAL_MODULE_CLASS := ETC
LOCAL_MODULE_TAGS := optional
LOCAL_MODULE_PATH := $(TARGET_OUT_ETC)/ksu-next
LOCAL_MODULE_STEM := KernelSU_Next.bin
LOCAL_SRC_FILES := KernelSU_Next.apk
include $(BUILD_PREBUILT)

endif
