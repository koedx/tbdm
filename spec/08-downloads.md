# Downloads

## Engine
- OkHttp, with a single coroutine loop: take the next queue item, resolve its link (`requestdl`) right before its turn, stream it to disk, repeat. Strictly one file at a time.
- Runs as a foreground service with type `dataSync` on every API level, holding a partial wake lock (capped at 12 h) while it runs. On Android 15+, if the system's 6 h `dataSync` limit ends the service, the run stops like a user stop and resumes on the next start. A user-initiated data transfer job for API 34+ is deferred (D-023).
- The run re-reads the queue before each file, so queue edits during a run apply. Finished files stay in the queue as Completed (D-033); a file that needs a decision is marked "needs attention" with the reason, and the run goes on.
- The speed shown is smoothed: bytes are sampled once a second into an exponentially weighted average (time constant about 8 s), and a stall decays it. ETA = bytes left / smoothed speed, rounded (seconds under a minute, 5 s steps under 10 minutes, then whole minutes). How often the in-app state and the notification update depends on the screen and battery saver (`20-power.md`): with the screen on and saver off, 4 times a second and once a second.
- The ongoing notification shows "File i/N · %" as its title, "speed · time left" as its text (the file name as sub-text; expanded: name, speed, time left, bytes done of total), a progress bar and a **Pause** button. Pause toggles the same notification in place: it stays (no longer ongoing, so it can be swiped away), keeps its progress bar and shows **Resume**; the queue screen's button then reads "Resume downloading". Pause, Android's 6 h limit, a crash and a reboot all recover through the same path: start again, and each partial file resumes from its sidecar.
- The in-app view shows the same. The tree shows a progress fill (`05-tree-ui.md`).
- DownloadManager is not used: it runs its own queue and retries, gives coarse progress, and can't re-resolve expiring links.

## Files on disk
- Path inside the destination = the path TorBox reports (torrent folder / sub-folders / file).
- A download writes at the file's final path, in 1 MiB chunks (`20-power.md`), with a sidecar `<file>.tbdm` beside it. The sidecar is JSON: torrent id, file id, relative path, expected size, profile account id, UTC timestamp. Bytes confirmed = the partial file's length. It is written to `<file>.tbdm.tmp` and renamed, so it is never half-written.
- The sidecar is deleted when the file completes and its size matches, after the data is fsynced. Nothing else is left behind.

## Resume
- Request `Range: bytes=N-`. A 206 whose Content-Range total equals the expected size is appended.
- A 200 to a ranged request stops that file and lists it under "Need attention" with a "Restart this file from zero" button; otherwise it stays queued and is retried as a resume. A wrong Content-Range start or total stops that file too. The app never restarts silently.
- A finished file (no sidecar, size matches) is never downloaded again: its job becomes Completed. A different file at the path (no sidecar, other size) is left untouched and listed.

## Failures and interruption
- Pause ends the current write cleanly: bytes still in the write buffer are written first. The sidecar stays, so the file resumes later.
- Failures are temporary or permanent (D-104). Temporary: connection lost, timeout, DNS failure, server ended early, HTTP 408, 429, 500, 502, 503, 504, a link that couldn't be resolved for lack of network or a TorBox 5xx, and HTTP 403 or 410 from the download server (taken as an expired link; UNVERIFIED which codes TorBox's servers send). Everything else (no resume, wrong range or size, 416, a different file there, a TorBox refusal, out of space) is permanent and needs attention at once, as before.

## Retry (D-104)
- **In place.** A temporary failure keeps the partial file and sidecar and waits, then resumes from the bytes on disk with a freshly resolved link. Wait n = a random value between half and all of min(5 s × 2^(n−1), longest wait); a server `Retry-After` replaces it (at most 5 min). Defaults: 5 retries, longest wait 60 s. An attempt that moved 8 MiB or ran 60 s made progress, and the file's count starts again.
- **Skipped for now.** When the retries run out, the job becomes Retrying ("retrying · %: reason, tries again when another file downloads, or in 15 min") and keeps its place and number; the run goes on with the next file.
- **Switching back.** A file skipped for a network reason may go again as soon as another file makes progress or Android reports a network change; any skipped file may go again when its lazy timer ends (15, 30, then 60 min). If one of them is earlier in the queue than the file downloading, that file pauses cleanly (it resumes later from its sidecar) and the run goes back, so the queue order holds.
- **The file's own problem.** A file brought back by a sign of recovery that fails again at once, while other files work, waits only for its timer from then on. After the lazy rounds (default 3) it needs attention with its last reason.
- **The network's problem.** When a file fails for a network reason without progress and another file was skipped for a network reason since the last progress, the run holds: the file goes back to Paused or Queued, and the run waits 5 s, doubling up to 5 min, or until the network changes, then tries the earliest skipped file again. While holding, a skipped file that still fails goes back to its timer without using a round, and the next file probes. One outage therefore never marks the whole queue skipped.
- **Only skipped files left.** The run doesn't end: it waits for the first timer, a network change or Retry now.
- Skipped-for-now lasts one run: pause, the end of a run or an error turn Retrying jobs back into Paused or Queued, and each Start begins fresh, in queue order (user's choice, 2026-12-11).
- Settings → Retries: retries per file (None, 1, 2, 3, 5, 8, 10; default 5), longest wait (30 s, 1, 2 or 5 min; default 1 min), later tries for a skipped file (None, 1, 2, 3, 5, 10; default 3). Applies at once.
- Every wait shows in the download strip and the notification ("Connection lost at 1.2 GiB of 3.4 GiB. Retry 2 of 5 in 10 s"; skipped-file and hold waits add the time in the device's time zone) with **Retry now**, and each retry, skip, hold and switch is a Diagnostics line under "Run".

## Offline: suspend and resume (D-104)
- `NetworkMonitor` follows Android's default-network callback (`registerDefaultNetworkCallback`); no polling. Online = the default network has INTERNET and VALIDATED. A network without VALIDATED is Limited (for example Bluetooth tethering from a phone that has no mobile data). No network is Offline. A request that gets an answer marks the device Online whatever the callback said.
- Offline, a run spends no retries: it waits, shows "You're offline. Downloads resume when you're back online." and resumes about 2 s after Android reports a validated network. Limited is tried every 2 minutes, because Android's check can be wrong (UNVERIFIED how quickly Android 10 validates Bluetooth PAN).
- Long waits (offline, skipped files, a hold) release the wake lock; Android's callback and the wait's timer wake the run, which takes it again.
- Every main screen shows a banner under the top bar while Offline or Limited, and "Back online" for 3 s after. A library refresh that failed offline runs again by itself when the connection returns.

## Job state and restore (D-032)
- The profile's database holds each job's state and bytes on disk; the UI reads only the database.
- After each queue change, `queue-<account id>.json` in the backup folder (below; the whole job list in order: ids, path, size, state, reason; destination rules; since version 3 also storage endpoints, saved records and Watched marks, `16-saved.md`) is written atomically (temp + fsync + rename, 3 s after the queue settles) in the default destination, through the back end for that path. An empty list is written only after the session has seen jobs, so a fresh install never erases a backup before offering it (D-039). It is also always written in internal storage's `Download/torbox`, first, so a removed SD card never leaves the queue without a backup; the backup records the default folder it was written with (`defaultFolder`). A copy that can't be written (a card that is out) is logged; the user is told only when no copy could be written (D-071), once per session and reason (D-079). When the default changes, the backup is written in the new folder and the copy at the old one is removed (D-069). The queue itself lives in the app's database on internal storage, so removing a card never loses it; the backup is for a reinstall or cleared app data.
- **Backup folder** (`BackupFolder`): TBxDM's own backups, `queue-<account id>.json` and the Archive's `archive-<account id>.json` (`10-torrent-management.md`), are in the hidden folder `.tbdm` inside internal storage's `Download/torbox` and inside the default destination when that is elsewhere, so a file manager doesn't show them among the downloads and they aren't deleted by accident. Both are written again at start (the queue backup always, the archive file when a copy is missing or unreadable). Before 0.7.42 they were loose in the download folder as `.tbdm-queue-<id>.json` and `tbdm-archive-<id>.json`; such a file is removed after the new one is written and reads back, and is still read for a restore or an import. A copy removed from an old default takes its folder with it when nothing else is in it. A partial file's sidecar stays beside the file, and `tidy-names.txt` in its show's folder.
- The restore offer looks for the backup in the default destination and in each mounted storage's `Download/torbox`, and takes the newest copy. When the backup's default folder (older backups: the folder it was found in) isn't the current default, the banner says so and restoring makes it the default again, so restored jobs find their files (D-069); if that folder's storage isn't mounted (the card is out), the default stays and the message says so (D-071).
- Reconcile scan: at start, after each run and after a destination change (never during a run), each job's state and bytes on disk are updated from its sidecar and file length, on the plain path:
  - sidecar present: the job is Paused with its bytes (a crash leaves "downloading" behind; this fixes it); a job that needs attention keeps its reason;
  - complete file, no sidecar: Completed;
  - another size, no sidecar: needs attention ("a different file is already there", or "the finished file changed size");
  - partial file missing: needs attention, saying it downloads from zero on the next start unless removed.
  - finished file missing (D-064): stays Completed and is never downloaded again on its own (it was most likely moved or deleted on purpose). It carries a reason ("Not at … any more"), shows `!` in Transfers → Completed, the Library and Saved, and its saved record is created if it had none, so Relink offers: Moved to… / Find it… (on this device), a place this device can't see (another device, a card that is out, or a new device named there), Download again, or Forget. When the file is found again, or its record is here or away somewhere else, the reason goes. A job that 0.5.8 had already set to download again goes back to Completed.
- If the profile has no jobs but its queue backup exists, a banner offers "Restore" (or "Not now"); restored jobs keep their order and state, then the reconcile scan checks them on disk. Sidecars of files not queued are offered by the interrupted-download banner below.
- The scan also runs right after files are queued, so files already on disk show their real state.

## Interrupted-download scan
- At start, after each run and on destination change, the app walks the default destination and every folder a destination rule points to (folders inside another one are walked once) for `*.tbdm` sidecars. A sidecar matches the active profile's library by torrent and file id when the path still agrees, else by relative path. Sidecars of another account are ignored; files already queued are left out.
- A banner shows "N interrupted download(s) · size" with one action, "Queue them all", which appends them to the queue. A normal run then resumes them. Works offline.

## Download journal (D-059)
- Each file a run downloads to the end appends one row to `download_journal` (Room schema 4): torrent and file ids, path, size, destination folder, start and finish (UTC, Z), seconds, bytes fetched, average and peak speed (peak = the fastest whole-second rate, unsmoothed), and whether it resumed a partial file (then the figures cover the final session only). Files found already complete get no row.
- Each network session of a file also gets a `download_session` row (D-141, schema 11), written once bytes arrive, checkpointed every 60 s and closed with how it ended; History (`15-history.md`) hangs them under the file's journal entry.
- Append-only and kept forever (about 200 bytes a download), apart from the queue: removing or clearing jobs never touches it. The Completed tab shows each file's newest row; History (views build 3) shows all of them.
- Schema 3 to 4 is an automatic Room migration. Schema JSON files are committed (schema 3's was recovered from CI); CI warns and prints any schema file that isn't.

## Speed cap
- One cap for the whole run, saved in settings and set from a chip on the download strip; Okio `Throttler` in the read loop, changeable mid-file (D-037).

## Writing to an SD card
- Writes go through the volume interface (`09-storage.md`); on an SD card through SAF, with the same Range resume.

## Preflight
- Before a run, free space is compared per storage volume with the remaining bytes of the files going there (missing part of partials, nothing for finished files), keeping 64 MiB spare. If a volume is short, the run doesn't start and the dialog names it and says why. If jobs go to storage that isn't attached, the run doesn't start either and the dialog names the folder and the way out (put it back, or Move to…). A total need of 1 GiB or more is stated in a dialog and confirmed before the run.
- Storage access is checked at start; on API 33+ the notification permission is requested.
- Each file checks free space before it starts. If space runs short, the current file stops cleanly (resumable) and the run ends with an explanation.

## Speed limit (D-054)
- ⋮ → Speed limit (a quick action, also in Settings → Speed limit): No limit (default), 256 KiB/s, 512 KiB/s, 1, 2 or 5 MiB/s. Kept across restarts. Applies at once, also to the file downloading now; the strip shows "limit X" while one is set.
- The downloader pauses after each read so the average over a window of at most 2 s stays at the limit; a slow stretch never turns into a burst afterwards.
