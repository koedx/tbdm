# Storage

## Access
- Internal storage uses plain file paths with broad storage access, as in amvc:
  - API 29: `WRITE_EXTERNAL_STORAGE` at runtime plus `requestLegacyExternalStorage="true"`.
  - API 30+: All files access (`MANAGE_EXTERNAL_STORAGE`), granted by the user on the system settings screen the app opens.
  - The app is sideloaded, so Play Store policy on this permission does not apply.
- A removable SD card is written through the Storage Access Framework (SAF, D-031). The user picks a folder on the card once with the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`); the app keeps that grant (`takePersistableUriPermission`) and remembers it with the volume's path.
- Reading (sizes, sidecars, scans) and free space (`StatFs`) use plain paths on every volume, for example `/storage/XXXX-XXXX/TV`. UNVERIFIED on the tablet until the volumes check passes.

## Volume interface
- The download code writes through one interface: make folders, open a file read-write at an offset, rename, delete, length. Two back ends:
  - plain files (`RandomAccessFile`) for internal storage and anything the app can write directly;
  - SAF (`DocumentsContract`, a `"rw"` `ParcelFileDescriptor` and its `FileChannel`) for folders under a granted SD tree. Seek and append work as on plain files (UNVERIFIED on the tablet).
- The back end is chosen per path: primary shared storage is written directly; any other volume goes through the closest granted folder that contains the path, else directly (which fails on an SD card with a message pointing to Settings → Storage volumes).
- Through SAF a sidecar replace is delete + rename (the provider won't overwrite), so a reader that finds no sidecar uses a complete `.tbdm.tmp` beside it.

## Settings → Storage volumes
- Lists each storage volume (internal, SD card) with its path, free and total space, and how the app writes there (direct or through a granted folder).
- "Grant SD card folder" opens the folder picker; grants are listed and can be revoked.
- "Check" runs, per volume, on a small test file in a `.tbdm-check` folder: create, write 64 KiB, append 64 KiB, seek and read back, rename, delete. Each step shows pass or fail with the error. The test file and folder are always removed.

## Destination
- Default destination `/storage/emulated/0/Download/torbox` (Termux's `~/storage/downloads/torbox`). It can be changed in the UI and is shown in the footer.
- Destination rules per torrent, folder or file are planned for 0.4.1 (D-034).
- Rejected alternatives: app-specific storage (wiped on uninstall), MediaStore (loses access to its own files after a reinstall), SAF for internal storage (slower, and not needed there).
