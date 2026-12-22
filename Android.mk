#
# Copyright 2017 The LineageOS Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# This contains the module build definitions for the hardware-specific
# components for this device.
#
# As much as possible, those components should be built unconditionally,
# with device-specific names to avoid collisions, to avoid device-specific
# bitrot and build breakages. Building a component unconditionally does
# *not* include it on all devices, so it is safe even with hardware-specific
# components.

LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_DEVICE),X605F)

include $(call all-makefiles-under,$(LOCAL_PATH))

# vendor/lineage/build/tasks/kernel.mk takes a prebuilt kernel only without a kernel source. It runs after this
# file, and soong has already read the source for the kernel headers.
ifeq ($(X605F_KERNEL_4_19),true)
ifeq ($(wildcard $(X605F_PREBUILT_KERNEL)),)
$(error $(X605F_PREBUILT_KERNEL) is missing: run tools/fetch-kernel-4.19.sh in the device tree)
endif
TARGET_KERNEL_SOURCE :=
TARGET_PREBUILT_KERNEL := $(X605F_PREBUILT_KERNEL)
endif

include $(CLEAR_VARS)



###########################################################
## Commands for creating symlinks
###########################################################

# Define a rule to create a symlink.  For use via $(eval).
# $(1): symlink target
# $(2): symlink file name
define create-symlink
$(2):
	@echo "Symbolic link: $2 -> $1"
	mkdir -p $(dir $2)
	rm -rf $2
	ln -sf $1 $2
endef

# -----------------------------------------------------------------
# CREATE_SYMLINKS is a list of <target>:<link_name>.
ifdef CREATE_SYMLINKS
   $(foreach pair, $(CREATE_SYMLINKS), \
     $(eval target := $(call word-colon,1,$(pair))) \
     $(eval link_name := $(call word-colon,2,$(pair))) \
     $(eval full_link_name := $(call append-path,$(PRODUCT_OUT),$(link_name))) \
     $(eval $(call create-symlink,$(target),$(full_link_name))) \
     $(eval ALL_DEFAULT_INSTALLED_MODULES += $(full_link_name)))
endif

# -----------------------------------------------------------------
# Mount points of fstab.qcom. The vendor partition is read only: without them the firmware does not mount,
# and there is no Wi-Fi, no audio DSP and no TrustZone application.
X605F_MOUNT_POINTS := $(addprefix $(TARGET_OUT_VENDOR)/,firmware_mnt dsp bt_firmware)
$(X605F_MOUNT_POINTS):
	@echo "Mount point: $@"
	$(hide) mkdir -p $@

ALL_DEFAULT_INSTALLED_MODULES += $(X605F_MOUNT_POINTS)

endif #X605F
