#!/usr/bin/env python3
"""Stop a target-files zip whose vendor partition cannot boot the tablet or drive its light, audio and Wi-Fi.

make skips a PRODUCT_PACKAGES entry without a module, so a missing HAL does not stop the build."""
import re
import sys
import zipfile

DIRECTORIES = ("firmware_mnt", "dsp")  # mount points of fstab.qcom
FILES = (
    "etc/fstab.qcom",
    "etc/mixer_paths_mtp.xml",
    "etc/permissions/handheld_core_hardware.xml",
    "etc/sound_trigger_mixer_paths.xml",
    "etc/thermal_info_config.json",
    "etc/wifi/WCNSS_qcom_cfg.ini",
    "firmware/wlan/prima/WCNSS_qcom_wlan_nv.bin",
    "lib/modules/pronto/pronto_wlan.ko",
    "bin/hw/android.hardware.bluetooth@1.0-service-qti",
    "bin/hw/android.hardware.light-service.x605f",
    "bin/hw/android.hardware.thermal-service.pixel",
    "bin/hw/vendor.lineage.touch-service.x605f",
    "rfs/msm/adsp/readonly/firmware",
)
LIBRARIES = ("hw/audio.primary.msm8953.so", "libgpu_tonemapper.so", "libjson.so", "librmnetctl.so")
# The display service is a 64-bit process. libsdmcore opens the other two by their names
DISPLAY = ("hw/hwcomposer.qcom.so", "libsdmcore.so", "libsdmextension.so", "libscalar.so")
POLICY = "etc/audio/audio_policy_configuration.xml", "etc/audio_policy_configuration.xml"


def missing(names, read):
    """Return the vendor entries that are not in names. read(path) gives the text of an entry."""
    wanted = [d + "/" for d in DIRECTORIES] + list(FILES)
    wanted += [f"{lib}/{name}" for lib in ("lib", "lib64") for name in LIBRARIES]
    wanted += ["lib64/" + name for name in DISPLAY]
    policies = [p for p in POLICY if p in names]
    if not policies:
        wanted.append(POLICY[1])
    for policy in policies:
        folder = policy.rsplit("/", 1)[0]
        for href in re.findall(r'<xi:include\s[^>]*href="([^"]+)"', read(policy)):
            wanted.append(href[len("/vendor/"):] if href.startswith("/vendor/") else f"{folder}/{href}")
    return [w for w in wanted if w not in names]


def main():
    with zipfile.ZipFile(sys.argv[1]) as z:
        names = {n[len("VENDOR/"):] for n in z.namelist() if n.startswith("VENDOR/")}
        lost = missing(names, lambda p: z.read("VENDOR/" + p).decode())
    for name in lost:
        print(f"::error::vendor/{name} is missing")
    print(f"Vendor partition: {len(names)} entries, {len(lost)} missing")
    return 1 if lost else 0


if __name__ == "__main__":
    sys.exit(main())
