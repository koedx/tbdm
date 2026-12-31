# Self-check

Diagnostics → **Self-check** finds the problems users actually hit and offers a fix where Android allows one (D-105). It runs on this device, or on a host from an attached device (`18-sessions.md`).

## Co-evolution rule
The self-check is a feature that changes with the app. Every new decision either adds or updates a check, or says "no self-check" in its file in `decisions/`. Each check names the decisions it covers. The table below, the catalog in code (`diag/SelfCheckCatalog.kt`) and the implementations (`diag/SelfChecks.kt`) must list the same checks with the same decisions: the unit test `SelfCheckSyncTest` fails CI when they differ, or when a covered decision isn't in `decisions/` or the closed `decisions.md`.

## Checks
Statuses: OK (`check_circle`), Check (`warning`), Problem (`error`), Info (`info`), Skipped (in words); icons per `14-ui-conventions.md`, Glyphs (D-106), each with its word as the accessibility label. Copy report uses the words.

| id | Section | Check | Covers | What it looks at | Fix |
|---|---|---|---|---|---|
| `version` | App | Version and device | D-022, D-078 | HUD version and build run, Android version and API level, maker, model, ABI | – |
| `storage-permission` | Permissions | Storage access | D-031, D-040 | All files access (Android 11+) or the storage permission (Android 10) | Opens the setting or asks for the permission |
| `notifications` | Permissions | Notifications | D-028, D-048 | App notifications on, no channel turned off | Opens the app's notification settings |
| `battery` | Permissions | Battery and background | D-002, D-093, D-095, D-096 | Background use Restricted, battery optimization, Android's Battery Saver, TBxDM's battery saver, the last power record | Restricted: app settings; optimization: Android's "Don't optimize" prompt |
| `install-updates` | Permissions | Installing updates | D-043, D-056, D-116, D-117, D-146, 20261230T0732Z-card-mounted-and-host-shizuku, 20261231T0730Z-shizuku-timeout-is-no-cancel | Install unknown apps allowed for TBxDM; a second line says whether silent install with Shizuku is on and Shizuku's state, and, until the app restarts, why the last update asked for a tap although Shizuku was ready; a third whether TBxDM reopens by itself after an update and how it came back last time | Opens the setting |
| `write-test` | Storage | Download folders: write, rename, free space | D-040, D-069, D-079, D-138, 20261230T0630Z-download-again-detached-card, 20261230T0732Z-card-mounted-and-host-shizuku, 20261230T0742Z-added-files-write-test-self-check | The volumes check (write, read, rename, delete, clean up) at the default folder, every rule folder and each SD card's `Download/torbox` (at the nearest folder that exists on that storage; cards not in use are informational; a folder on storage that is out is a Problem only when it is the default or waiting jobs go there); the queue's need against free space; how many backup writes fell back to writing in place (D-079) | – |
| `sd-grants` | Storage | SD card grants (Android 10) | D-031, D-038, D-067 | On Android 10, a folder grant covers every download folder on an SD card. Skipped on Android 11+ | Opens the folder picker |
| `backups` | Data | Queue backup and archive file | D-032, D-039, D-071, D-099, 20261230T1009Z-backup-folder | Both copies of the queue backup and of the archive file (`.tbdm` in internal storage's and the default folder) exist and decode; they hold as many jobs as the queue and as many entries as the Archive; a file still at its place from before 0.7.42 is named | Write backup now; Rewrite archive file |
| `leftovers` | Data | Leftover temporary files | D-003, D-079, 20261230T1009Z-backup-folder | `.tmp` files of TBxDM's own (queue backup, archive file, sidecar) older than 2 minutes beside their finished file, and the volumes check's folder | Remove leftovers (refused during a run) |
| `show-folders` | Data | Show folders | D-137, D-139, D-142, D-143, 20261230T0801Z-tidy-names-lose-nothing, 20261230T1024Z-show-rule-tester | The show folders setting, show folders in use and single episodes in season folders, each show rule's pattern compiled by the device's own regex engine (ICU on Android) with a folder name whose tokens the pattern gives (a broken one is a Check, and so is one that can hang on some names or does otherwise than its marked names say), how many torrents have tidied paths, how many shows of them by the rules from before 0.7.41, and how many keep TorBox's folders, the smart rename setting and how many files it renamed, how many saved files have a fingerprint, and how many Shows torrents keep their own folder (Tidy existing files… can bring them in) | – |
| `api-key` | Network and account | API key | D-007 | The key unseals from Android Keystore, offline. The key is never shown or logged | – |
| `network` | Network and account | Connection and TorBox | D-009, D-104 | Android's network status, a run's waiting reason, TorBox's `user/me` answering (20 s limit) | – |
| `queue-health` | Queue | Queue health | D-033, D-064, D-104, D-118 | Jobs per state, the commonest needs-attention reasons, Retrying files, finished files missing from disk, waiting jobs of torrents gone from the cached library; with several accounts, jobs per account and any torrent id found in two accounts' libraries (TBxDM assumes none is) | – |
| `hosting` | Sessions | Hosting | D-074, D-075, D-076, D-085, D-107, 20261230T0742Z-added-files-write-test-self-check | Hosting on or off, listening port and protocol, local addresses (also of a phone that shares its internet), paired and attached devices | – |

## Screen
- Diagnostics' top bar: **Self-check** beside Power. The checks run on open, and again after a Fix that opened an Android settings page when the user comes back.
- Every check has its row from the start (`20261230T0742Z-added-files-write-test-self-check`): "Waiting", then a spinner with what it is doing ("Testing folder 2 of 3: …"), then its result. The header says "Checking 6 of 14: <check>" over a progress bar. A new run keeps the old results until each is replaced. Copy report waits for all of them.
- Sections in the table's order; each check shows its status icon and title, its details and its Fix button.
- **Run again**, a summary ("11 OK, 1 Check, 1 Info"), and **Copy report**: plain text headed by the device name and the time in UTC with `Z`, each check with its status, the decisions it covers, its details and its fix.
- Each run logs a summary and every Check or Problem to Diagnostics (filter "SelfCheck"); fixes are logged too.

## Remote run
- Remote Diagnostics has a **Self-check** button: request `selfCheck` runs the host's checks and returns them (`Reply.checks`). The device asks for one check at a time (its id in `setting`), so results fill in there too; a host before 0.7.40 returns them all at once. Copy report works the same.
- From another device only fixes that need no screen apply (Rewrite archive file, Remove leftovers): `selfCheck` with the fix's name in `text`. Fixes that open an Android page are done on the host.

## Safety
- Read-only, except the volumes check's own folder (`.tbdm-check`, removed again) and the fixes the user taps.
- Removing leftovers never touches a sidecar's `.tmp` whose sidecar is missing (it is then the only copy), nor any file during a download run.
