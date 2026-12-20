#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""LineageOS 16.0 Updater feed for X605F: one JSON file per LineageOS version.

  ota_feed.py entry --build-prop build.prop --zip OTA.zip --url-base URL > entry.json
  ota_feed.py path --entry entry.json --device X605F       -> lineage-16.0/X605F.json
  ota_feed.py add --feed FEED.json --entry entry.json

The fields are the ones packages/apps/Updater (lineage-16.0) reads:
datetime, filename, id, romtype, size, url, version.
"""
import argparse
import hashlib
import json
import os
import sys

FIELDS = ("datetime", "filename", "id", "romtype", "size", "url", "version")


def read_props(path):
    props = {}
    with open(path, encoding="utf-8", errors="replace") as handle:
        for line in handle:
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                key, value = line.split("=", 1)
                props[key.strip()] = value.strip()
    return props


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def make_entry(props, zip_path, url_base):
    for key in ("ro.build.date.utc", "ro.lineage.build.version", "ro.lineage.releasetype"):
        if not props.get(key):
            raise ValueError("missing " + key + " in build.prop")
    filename = os.path.basename(zip_path)
    return {
        "datetime": int(props["ro.build.date.utc"]),
        "filename": filename,
        "id": sha256(zip_path),
        "romtype": props["ro.lineage.releasetype"],
        "size": os.path.getsize(zip_path),
        "url": url_base.rstrip("/") + "/" + filename,
        "version": props["ro.lineage.build.version"],
    }


def check_entry(entry):
    missing = [key for key in FIELDS if key not in entry]
    if missing:
        raise ValueError("entry lacks " + ", ".join(missing))
    if not entry["url"].startswith("https://"):
        raise ValueError("entry url must be https")
    return entry


def channel_path(entry, device):
    return "lineage-%s/%s.json" % (entry["version"], device)


def add_entry(feed, entry):
    check_entry(entry)
    updates = [u for u in feed.get("response", []) if u.get("id") != entry["id"]]
    for update in updates:
        if update.get("version") != entry["version"]:
            raise ValueError("feed mixes LineageOS versions: one channel per version")
    updates.append({key: entry[key] for key in FIELDS})
    updates.sort(key=lambda u: u["datetime"], reverse=True)
    return {"response": updates}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p_entry = sub.add_parser("entry")
    p_entry.add_argument("--build-prop", required=True)
    p_entry.add_argument("--zip", required=True)
    p_entry.add_argument("--url-base", required=True)
    p_path = sub.add_parser("path")
    p_path.add_argument("--entry", required=True)
    p_path.add_argument("--device", required=True)
    p_add = sub.add_parser("add")
    p_add.add_argument("--feed", required=True)
    p_add.add_argument("--entry", required=True)
    args = parser.parse_args(argv)
    if args.command == "entry":
        entry = make_entry(read_props(args.build_prop), args.zip, args.url_base)
        json.dump(check_entry(entry), sys.stdout, indent=2, sort_keys=True)
        sys.stdout.write("\n")
    elif args.command == "path":
        with open(args.entry, encoding="utf-8") as handle:
            print(channel_path(check_entry(json.load(handle)), args.device))
    else:
        with open(args.entry, encoding="utf-8") as handle:
            entry = json.load(handle)
        feed = {"response": []}
        if os.path.exists(args.feed):
            with open(args.feed, encoding="utf-8") as handle:
                feed = json.load(handle)
        feed = add_entry(feed, entry)
        os.makedirs(os.path.dirname(os.path.abspath(args.feed)), exist_ok=True)
        with open(args.feed, "w", encoding="utf-8") as handle:
            json.dump(feed, handle, indent=2, sort_keys=True)
            handle.write("\n")


if __name__ == "__main__":
    main()
