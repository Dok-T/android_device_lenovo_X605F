# The panel is 1200x1920, portrait, and the boot animation always follows the panel. Turn the LineageOS one by
# 90 degrees: the tablet shows it like Android in ROTATION_90, its usual landscape side.
# BoardConfig.mk points TARGET_BOOTANIMATION at the result.

LOCAL_PATH := $(call my-dir)

X605F_BOOTANIMATION := $(TARGET_OUT_INTERMEDIATES)/X605F_BOOTANIMATION/bootanimation.zip

# LineageOS 17.1 has its own ImageMagick, 16.0 takes it from the host
$(X605F_BOOTANIMATION): PRIVATE_MOGRIFY := $(firstword $(wildcard prebuilts/tools-lineage/$(HOST_OS)-x86/bin/mogrify) mogrify)
$(X605F_BOOTANIMATION): $(TARGET_OUT_INTERMEDIATES)/BOOTANIMATION/bootanimation.zip $(LOCAL_PATH)/landscape.sh
	@echo "Landscape boot animation: $@"
	$(hide) bash $(word 2,$^) $< $@ $(PRIVATE_MOGRIFY)
