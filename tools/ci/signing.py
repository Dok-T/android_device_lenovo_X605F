#!/usr/bin/env python3
"""Checks around the signature of the ROM. Prints file names and certificate digests, never a key.

  signing.py keys <folder> <name>...            each .pk8 matches its certificate, and none is a public AOSP test key
  signing.py rom <folder> <target-files> <ota>  the signed files hold the certificates of that folder"""
import hashlib
import io
import os
import ssl
import subprocess
import sys
import zipfile


def der(pem):
    return ssl.PEM_cert_to_DER_cert(pem[pem.index("-----BEGIN"):].strip())


def openssl(*args):
    return subprocess.run(("openssl",) + args, check=True, stdout=subprocess.PIPE).stdout


def check_keys(folder, names):
    errors = []
    for name in names:
        key, cert = (os.path.join(folder, name + ext) for ext in (".pk8", ".x509.pem"))
        try:
            same = openssl("pkey", "-inform", "DER", "-in", key, "-pubout") == openssl("x509", "-in", cert, "-noout", "-pubkey")
            subject = openssl("x509", "-in", cert, "-noout", "-subject").decode()
        except (OSError, subprocess.CalledProcessError):
            errors.append(f"{name}: missing or unreadable")
            continue
        if not same:
            errors.append(f"{name}: the key does not match its certificate")
        if "android@android.com" in subject:
            errors.append(f"{name}: public AOSP test key")
        with open(cert) as handle:
            print(f"{name}: certificate SHA-256 {hashlib.sha256(der(handle.read())).hexdigest()}")
    return errors


def check_rom(folder, target_files, ota):
    def cert(name):
        with open(os.path.join(folder, name + ".x509.pem")) as handle:
            return der(handle.read())

    errors = []
    with zipfile.ZipFile(target_files) as z:
        if "ro.build.tags=release-keys" not in z.read("SYSTEM/build.prop").decode().split("\n"):
            errors.append("system build.prop: ro.build.tags is not release-keys")
        if cert("platform").hex() not in z.read("SYSTEM/etc/selinux/plat_mac_permissions.xml").decode().lower():
            errors.append("plat_mac_permissions.xml: no X605F platform certificate")
        with zipfile.ZipFile(io.BytesIO(z.read("SYSTEM/etc/security/otacerts.zip"))) as certs:
            if [der(certs.read(n).decode()) for n in certs.namelist()] != [cert("releasekey")]:
                errors.append("otacerts.zip: the updater would refuse the next X605F build")
    with zipfile.ZipFile(ota) as z:
        if der(z.read("META-INF/com/android/otacert").decode()) != cert("releasekey"):
            errors.append("the OTA zip is not signed with the X605F releasekey")
    return errors


def main():
    mode, folder, *rest = sys.argv[1:]
    errors = check_keys(folder, rest) if mode == "keys" else check_rom(folder, *rest)
    for error in errors:
        print(f"::error::{error}")
    print(f"{mode}: {len(errors)} errors")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
