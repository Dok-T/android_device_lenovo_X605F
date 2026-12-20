#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ota_feed  # noqa: E402

PROP = "ro.build.date.utc=1797770000\nro.lineage.build.version=16.0\nro.lineage.releasetype=UNOFFICIAL\n"


class FeedTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name
        self.prop = os.path.join(self.dir, "build.prop")
        with open(self.prop, "w") as handle:
            handle.write("# comment\n" + PROP)
        self.zip = os.path.join(self.dir, "lineage-16.0-20261220-UNOFFICIAL-X605F.zip")
        with open(self.zip, "wb") as handle:
            handle.write(b"ota")

    def tearDown(self):
        self.tmp.cleanup()

    def entry(self, base="https://github.com/o/r/releases/download/t"):
        return ota_feed.make_entry(ota_feed.read_props(self.prop), self.zip, base)

    def test_entry_has_updater_fields(self):
        entry = self.entry()
        self.assertEqual(sorted(entry), sorted(ota_feed.FIELDS))
        self.assertEqual(entry["version"], "16.0")
        self.assertEqual(entry["romtype"], "UNOFFICIAL")
        self.assertEqual(entry["size"], 3)
        self.assertEqual(entry["datetime"], 1797770000)
        self.assertTrue(entry["url"].endswith("/t/lineage-16.0-20261220-UNOFFICIAL-X605F.zip"))

    def test_channel_path_per_version(self):
        self.assertEqual(ota_feed.channel_path(self.entry(), "X605F"), "lineage-16.0/X605F.json")

    def test_add_is_idempotent_and_sorted(self):
        old = dict(self.entry(), id="old", datetime=1)
        feed = ota_feed.add_entry({"response": [old]}, self.entry())
        feed = ota_feed.add_entry(feed, self.entry())
        self.assertEqual([u["id"] for u in feed["response"]], [self.entry()["id"], "old"])

    def test_refuses_mixed_versions(self):
        other = dict(self.entry(), id="x", version="17.1")
        with self.assertRaises(ValueError):
            ota_feed.add_entry({"response": [other]}, self.entry())

    def test_refuses_missing_prop_and_http(self):
        with open(self.prop, "w") as handle:
            handle.write("ro.build.date.utc=1\n")
        with self.assertRaises(ValueError):
            self.entry()
        with self.assertRaises(ValueError):
            ota_feed.check_entry(dict(ota_feed.make_entry(
                {"ro.build.date.utc": "1", "ro.lineage.build.version": "16.0", "ro.lineage.releasetype": "UNOFFICIAL"},
                self.zip, "http://insecure")))

    def test_cli_roundtrip(self):
        tool = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ota_feed.py")
        out = subprocess.run([sys.executable, tool, "entry", "--build-prop", self.prop, "--zip", self.zip,
                              "--url-base", "https://example.invalid/d"], check=True, capture_output=True, text=True).stdout
        entry_file = os.path.join(self.dir, "entry.json")
        with open(entry_file, "w") as handle:
            handle.write(out)
        rel = subprocess.run([sys.executable, tool, "path", "--entry", entry_file, "--device", "X605F"],
                             check=True, capture_output=True, text=True).stdout.strip()
        feed = os.path.join(self.dir, "feed", rel)
        subprocess.run([sys.executable, tool, "add", "--feed", feed, "--entry", entry_file], check=True)
        with open(feed) as handle:
            data = json.load(handle)
        self.assertEqual(len(data["response"]), 1)


if __name__ == "__main__":
    unittest.main()
