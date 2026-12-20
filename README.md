# TB-X605F OTA channels

LineageOS Updater feeds, one directory per LineageOS version. A build only reads the channel of its own version through `lineage.updater.uri` in the device tree's system.prop.

| Channel | Feed |
|---|---|
| LineageOS 16.0 | [lineage-16.0/X605F.json](lineage-16.0/X605F.json) |

The workflow `LineageOS 16.0 build`, run manually with `ota` and `publish`, updates this branch. Edit by hand only to withdraw a release. Each entry has the fields the Updater reads: datetime, filename, id (SHA-256), romtype, size, url and version.
