# TB-X605F OTA channels

LineageOS Updater feeds, one directory per LineageOS version. A build only reads the channel of its own version through `lineage.updater.uri` in the device tree's system.prop.

| Channel | Feed |
|---|---|
| LineageOS 16.0 | [16.0/X605F.json](16.0/X605F.json) |
| LineageOS 17.1 | [17.1/X605F.json](17.1/X605F.json) |
| LineageOS 22.2 (Android 15) | [22.2/X605F.json](22.2/X605F.json), empty until the first ROM for daily use |

The build workflow of each version updates this branch when it publishes a ROM. Edit by hand only to withdraw a release. Each entry has the fields the Updater reads: datetime, filename, id (SHA-256), romtype, size, url and version.
