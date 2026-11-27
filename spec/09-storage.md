# Storage

- Downloads use plain file paths with broad storage access, as in amvc:
  - API 29: `WRITE_EXTERNAL_STORAGE` at runtime plus `requestLegacyExternalStorage="true"`.
  - API 30+: All files access (`MANAGE_EXTERNAL_STORAGE`), granted by the user on the system settings screen the app opens.
  - The app is sideloaded, so Play Store policy on this permission does not apply.
- Default destination `/storage/emulated/0/Download/torbox` (Termux's `~/storage/downloads/torbox`). It can be changed in the UI and is shown in the footer.
- Free space comes from `StatFs` on the destination.
- Rejected alternatives: the Storage Access Framework (slower scans on a low-power chip, awkward resume), app-specific storage (wiped on uninstall), MediaStore (loses access to its own files after a reinstall).
