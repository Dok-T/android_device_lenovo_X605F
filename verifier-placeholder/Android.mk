#
# SPDX-License-Identifier: Apache-2.0
#

# Empty application with the name of Android Developer Verifier. The Play Store looks for that service before it
# installs an application. Android refuses to replace this one with it: the signature is not the same.
# Idea: https://github.com/daboynb/developer-verifier-placeholder

LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE_TAGS := optional
LOCAL_PACKAGE_NAME := X605FVerifierPlaceholder
LOCAL_SDK_VERSION := current

include $(BUILD_PACKAGE)
