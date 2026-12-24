#
# SPDX-License-Identifier: Apache-2.0
#
# The modules of this tree are in Android.bp files, except wcnss_service. The build stops at this file: it does not read
# the Android.mk of the folders that are not ported to Android 15 yet (see README.md).

include $(call my-dir)/hardware/wcnss_service/Android.mk
