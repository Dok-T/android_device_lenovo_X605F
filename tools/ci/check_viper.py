#!/usr/bin/env python3
"""Stop when the ViPER4Android files of viper/ cannot work in the ROM.

Usage: check_viper.py <aapt2 dump permissions> <framework AndroidManifest.xml>
       check_viper.py <target-files zip>"""
import re
import struct
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

VIPER = Path(__file__).resolve().parents[2] / "viper"
APK = VIPER / "ViPER4Android.apk"
NAME = "{http://schemas.android.com/apk/res/android}"


def rewritten(apk):
    """Entries that the build would decompress or align, which breaks the signature."""
    data, bad = apk.read_bytes(), []
    with zipfile.ZipFile(apk) as z:
        for i in z.infolist():
            code = i.filename.endswith((".so", ".dex"))
            if i.compress_type != zipfile.ZIP_STORED:
                bad += [i.filename] if code else []
                continue
            name, extra = struct.unpack_from("<HH", data, i.header_offset + 26)
            if (i.header_offset + 30 + name + extra) % (4096 if i.filename.endswith(".so") else 4):
                bad.append(i.filename)
    return bad


def privileged(requested, manifest):
    """Requested permissions that this Android gives to a privileged application only if they are listed."""
    levels = {p.get(NAME + "name"): p.get(NAME + "protectionLevel", "") for p in ET.parse(manifest).iter("permission")}
    return {p for p in requested if "privileged" in levels.get(p, "").split("|")}


def main(args):
    errors = []
    if len(args) == 2:
        requested = set(re.findall(r"^uses-permission: name='([^']+)'", Path(args[0]).read_text(), re.M))
        listed = {p.get("name") for p in ET.parse(VIPER / "privapp-permissions-viper4android.xml").iter("permission")}
        needed = privileged(requested, args[1])
        print(f"{len(requested)} permissions, privileged: {', '.join(sorted(needed))}")
        if not needed:
            errors.append("no privileged permission found: check the input files")
        errors += [f"{p} is not in privapp-permissions-viper4android.xml" for p in sorted(needed - listed)]
        errors += [f"the build would change {f} and break the signature" for f in rewritten(APK)]
    else:
        wanted = {
            "SYSTEM/priv-app/ViPER4Android/ViPER4Android.apk": APK,
            "SYSTEM/etc/permissions/privapp-permissions-viper4android.xml": VIPER / "privapp-permissions-viper4android.xml",
            "VENDOR/etc/audio_effects.xml": VIPER / "audio_effects.xml",
            "VENDOR/lib/soundfx/libv4a_re.so": VIPER / "lib/libv4a_re.so",
            "VENDOR/lib64/soundfx/libv4a_re.so": VIPER / "lib64/libv4a_re.so",
        }
        with zipfile.ZipFile(args[0]) as z:
            names = set(z.namelist())
            for name, source in wanted.items():
                if name not in names:
                    errors.append(f"{name} is missing")
                elif z.read(name) != source.read_bytes():
                    errors.append(f"{name} was changed by the build")
        errors += [f"{n} must not be installed" for n in sorted(names) if re.search(r"/(AudioFX|MusicFX)\.apk$", n)]
        print("ViPER4Android:", "checked" if not errors else "wrong")
    for e in errors:
        print(f"::error::{e}")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
