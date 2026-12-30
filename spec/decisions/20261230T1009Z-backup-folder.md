---
supersedes: []
---
# TBxDM's backups are in a hidden `.tbdm` folder, and the archive file has a second copy
What: 0.7.42.
- The queue backup and the archive file are `.tbdm/queue-<account>.json` and `.tbdm/archive-<account>.json` in internal storage's `Download/torbox`, and in the default download folder when that is elsewhere. This changes the names in D-032 and D-099; the archive file had one copy, in internal storage.
- A copy that is missing or unreadable is written again at start.
- The old files (`.tbdm-queue-<account>.json`, `tbdm-archive-<account>.json`) are removed once the new ones are written and read back, and are still read for a restore or an import.
- Sidecars stay beside their partial files, since resuming needs the pair together; `tidy-names.txt` stays in its show's folder, since it is for the user and travels with the show.
Why: User (2026-12-30): backups in the download folder are easy to delete by accident and clutter it. Approved the same day ("lgtm").
Rejected: `.backups` (doesn't say whose it is) and `.tbx` (the older tool's name).
Self-check: `backups` checks both copies of both files and names an old file that is left; `leftovers` covers the folder's `.tmp` files. Tests: `BackupFolderTest`. `SessionParity`: no new screen, operation or table. No new setting.
