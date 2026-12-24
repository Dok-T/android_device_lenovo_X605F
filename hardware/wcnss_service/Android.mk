#
# SPDX-License-Identifier: Apache-2.0
#
# wcnss_service of hardware/qcom-caf/wlan, which loads our libwcnss_qmi. The Android.mk of LineageOS 22.2 also sets
# WCNSS_QMI with TARGET_PROVIDES_WCNSS_QMI. The functions of wcnss_qmi_client.h then clash with the pointers of the same
# names in wcnss_service.c. Same source here, with the only flag that LineageOS 17.1 sets.

LOCAL_PATH := $(call project-path-for,qcom-wlan)/wcnss-service

include $(CLEAR_VARS)
LOCAL_MODULE := wcnss_service.x605f
LOCAL_VENDOR_MODULE := true
LOCAL_SRC_FILES := wcnss_service.c
LOCAL_CFLAGS := -DWCNSS_QMI_OSS -Wall -Werror
LOCAL_SHARED_LIBRARIES := libcutils libdl liblog
include $(BUILD_EXECUTABLE)
