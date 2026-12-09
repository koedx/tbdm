# Storage

## Access
- Internal storage uses plain file paths with broad storage access, as in amvc:
  - API 29: `WRITE_EXTERNAL_STORAGE` at runtime plus `requestLegacyExternalStorage="true"`.
  - API 30+: All files access (`MANAGE_EXTERNAL_STORAGE`), granted by the user on the system settings screen the app opens.
  - The app is sideloaded, so Play Store policy on this permission does not apply.
- A removable SD card (D-040):
  - API 30+ (the Android 11 phone): All files access covers the card too, so it is written directly through plain paths, like internal storage (UNVERIFIED until the volumes check passes on the phone). SAF is not needed.
  - API 29 (the tablet): legacy storage reads the card but can't write it, so the card is written through the Storage Access Framework (SAF, D-031). The user picks a folder on the card once with the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`); the app keeps that grant (`takePersistableUriPermission`).
- Reading (sizes, sidecars, scans) and free space (`StatFs`) use plain paths on every volume, for example `/storage/XXXX-XXXX/TV`. UNVERIFIED on the tablet until the volumes check passes.

## Volume interface
- The download code writes through one interface: make folders, open a file read-write at an offset, rename, delete, length. Two back ends:
  - plain files (`RandomAccessFile`) for internal storage and anything the app can write directly;
  - SAF (`DocumentsContract`, a `"rw"` `ParcelFileDescriptor` and its `FileChannel`) for folders under a granted SD tree. Seek and append work as on plain files (UNVERIFIED on the tablet).
- The back end is chosen per path: with All files access (API 30+) every path is written directly; otherwise primary shared storage is written directly and any other volume goes through the closest granted folder that contains the path, else directly (which fails on an SD card with a message pointing to Settings → Storage volumes).
- Through SAF a sidecar replace is delete + rename (the provider won't overwrite), so a reader that finds no sidecar uses a complete `.tbdm.tmp` beside it.

## Settings → Storage volumes
- Starts with the Default download folder card (path, free space, Change…; see Destination below).
- Lists each storage volume (internal, SD card) with its path (`StorageVolume.directory` on API 30+, `/storage/<uuid>` on API 29), free and total space, and how the app writes there.
- Offers the storage permission when it is missing (All files access on API 30+, the runtime permission on API 29).
- "Grant folder…" opens the folder picker, on a removable volume where a grant is needed (API 29) or one already exists; grants are listed and can be revoked.
- "Check" shows the Android version and whether All files access is on, then runs direct writes and, if a folder is granted, writes through it as well, each on a small test file in a `.tbdm-check` folder: create, write 64 KiB, append 64 KiB, seek and read back, rename, delete. Each step shows pass or fail with the error. The test file and folder are always removed.

## Destination
- Default download folder (D-069): where every torrent without a destination rule of its own is saved. It starts as `/storage/emulated/0/Download/torbox` (Termux's `~/storage/downloads/torbox`) and is app-wide (all accounts).
  - Chosen in first-run setup (`03-accounts-onboarding.md`) and changed later from Library ⋮ → **Download location…**, the **Default download folder** card at the top of ⋮ → Storage volumes, or the "Saving to …" line in Transfers. All of them use the same chooser: the current folder and its free space, one quick choice per mounted storage (`<volume>/Download/torbox`, with its free space; on Android 10 a card's opens the folder picker at the card's `Download`, as for rules), and **Choose folder…** (Android's folder picker; the grant is kept).
  - With jobs in Transfers, a change asks which go to the new default (D-070): ☑ **Active jobs** (every job not completed, started or not, including those a rule sends elsewhere; ticked) and ☐ **Completed files**, each with its count and bytes on disk. Moving a job a rule sends elsewhere gives it a file rule that follows the default. An unticked job that followed the default is pinned where it is with a file rule on its old folder, so a partial file keeps resuming there and a finished one is still found; unticked jobs with a rule of their own keep it.
  - Data never moves without a confirmation that states it (D-071): the dialog appears whenever a job has data on disk or an active job has a folder of its own, and its confirm button names what moves ("Move 3 file(s) · 2.1 GiB"); a move of 1 GiB or more adds a note that it can take long. **Don't move files** applies the change rolling forward only: every file on disk stays where it is (pinned), jobs with their own folder keep it, and only jobs not started yet that followed the default, and new jobs, use the new default. With nothing to move and no job with its own folder, the change applies at once after the checks.
  - Before anything changes (D-070): a write check (create, write and remove a small probe file in the target folder through its back end) and a space check per storage volume (files moved there plus what is left to download there, plus the 64 MiB margin, against free space). A failure is shown in the dialog with the numbers or the error and changes nothing.
  - The run reads the default before each file, as it reads the rules, so a change applies from the next file. A file being downloaded is paused only when it is among the files moved.
  - The queue backup (`08-downloads.md`) moves with the default: it is written in the new folder and the old copy is removed. A copy is always kept in internal storage's `Download/torbox` too (D-071).
- Destination rules (D-034, D-047): a rule on a torrent, a folder or a file; the most specific wins (file, nearest folder, torrent, default). A rule whose folder is empty (`FOLLOW_DEFAULT`) sends its node to the default folder, whatever it is now, overriding a rule further up (D-070). A rule on a torrent or folder covers everything below it, so a whole season goes to the SD card with one rule. The path below the destination still mirrors TorBox (torrent folder / sub-folders / file).
  - With auto-sorting (D-066, `17-auto-sorting.md`), a sorting folder (`Shows/`, `Movies/`, `Audiobooks/`, `Other/`) goes between the destination and the torrent folder.
  - Rules are stored in `destination_rule`, keyed by torrent id and the node's tree path (`""` = the whole torrent), and are read before each file, so a change applies from the next file of a running download.
  - Each storage's TBxDM root is `<volume>/Download/torbox` (D-067): inside Download, where storage permissions are simplest. The "Saves to:" dialog has a quick choice per mounted volume that sets the rule to that folder (creating it); on Android 10 a card's quick choice opens the folder picker at the card's `Download` instead, so the grant needed to write there is given in the same step.
  - Set from the info panel's "Saves to:" field. "Choose folder…" opens Android's folder picker; the folder becomes a path and the grant is kept (which is also what lets Android 10 write an SD card). "Use inherited" removes the rule on that node.
  - Free space is checked per storage volume (internal, each card) against what the files going there still need.
- Moving started files (D-034, D-047): when a change affects files that are already started or finished at another place, the user chooses **Move them** or **Leave them**. Moving pauses a running download if its file is among them, copies each file (and the sidecar of a partial one) through a temporary name beside the target, checks the size, renames it into place, writes the sidecar, then removes the original. It never overwrites an existing file, shows "file i/N · bytes" with a Cancel button, and blocks starting a run until it finishes. **Leave them** keeps the old files where they are; the jobs then download again from zero at the new place, and the message says so. A move that fails keeps the original and names the file and the reason.
- Rejected alternatives: app-specific storage (wiped on uninstall), MediaStore (loses access to its own files after a reinstall), SAF for internal storage (slower, and not needed there).
