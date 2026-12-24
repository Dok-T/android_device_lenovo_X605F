LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE := libx605f_face
LOCAL_MODULE_TAGS := optional
LOCAL_MULTILIB := 64
LOCAL_SRC_FILES := \
    jni/face.cpp \
    jni/face_jni.cpp \
    jni/net.cpp
LOCAL_CFLAGS := -O3 -Wall -Wextra

include $(BUILD_SHARED_LIBRARY)

include $(CLEAR_VARS)

LOCAL_MODULE_TAGS := optional
LOCAL_PACKAGE_NAME := X605FFaceUnlock
LOCAL_CERTIFICATE := platform
LOCAL_PRIVATE_PLATFORM_APIS := true
LOCAL_MULTILIB := 64
LOCAL_SRC_FILES := $(call all-java-files-under, src)
LOCAL_RESOURCE_DIR := $(LOCAL_PATH)/res
LOCAL_ASSET_DIR := $(LOCAL_PATH)/assets
LOCAL_AAPT_FLAGS := -0 .bin
LOCAL_JNI_SHARED_LIBRARIES := libx605f_face
# The JNI functions and their class keep their names
LOCAL_PROGUARD_ENABLED := disabled

include $(BUILD_PACKAGE)
