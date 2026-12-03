# Downloads

## Engine
- OkHttp, with a single coroutine loop: take the next queue item, resolve its link (`requestdl`) right before its turn, stream it to disk, repeat. Strictly one file at a time.
- Runs as a foreground service with type `dataSync` on every API level, holding a partial wake lock (capped at 12 h) while it runs. On Android 15+, if the system's 6 h `dataSync` limit ends the service, the run stops like a user stop and resumes on the next start. A user-initiated data transfer job for API 34+ is deferred (D-023).
- The run re-reads the queue before each file, so queue edits during a run apply. Finished files stay in the queue as Completed (D-033); a file that needs a decision is marked "needs attention" with the reason, and the run goes on.
- The speed shown is smoothed: bytes are sampled once a second into an exponentially weighted average (time constant about 8 s), and a stall decays it. ETA = bytes left / smoothed speed, rounded (seconds under a minute, 5 s steps under 10 minutes, then whole minutes). The in-app state updates at most 4 times a second and the notification once a second.
- The ongoing notification shows "File i/N · %" as its title, "speed · time left" as its text (the file name as sub-text; expanded: name, speed, time left, bytes done of total), a progress bar and a **Pause** button. Pause toggles the same notification in place: it stays (no longer ongoing, so it can be swiped away), keeps its progress bar and shows **Resume**; the queue screen's button then reads "Resume downloading". Pause, Android's 6 h limit, a crash and a reboot all recover through the same path: start again, and each partial file resumes from its sidecar.
- The in-app view shows the same. The tree shows a progress fill (`05-tree-ui.md`).
- DownloadManager is not used: it runs its own queue and retries, gives coarse progress, and can't re-resolve expiring links.

## Files on disk
- Path inside the destination = the path TorBox reports (torrent folder / sub-folders / file).
- A download writes at the file's final path, with a sidecar `<file>.tbdm` beside it. The sidecar is JSON: torrent id, file id, relative path, expected size, profile account id, UTC timestamp. Bytes confirmed = the partial file's length. It is written to `<file>.tbdm.tmp` and renamed, so it is never half-written.
- The sidecar is deleted when the file completes and its size matches, after the data is fsynced. Nothing else is left behind.

## Resume
- Request `Range: bytes=N-`. A 206 whose Content-Range total equals the expected size is appended.
- A 200 to a ranged request stops that file and lists it under "Need attention" with a "Restart this file from zero" button; otherwise it stays queued and is retried as a resume. A wrong Content-Range start or total stops that file too. The app never restarts silently.
- A finished file (no sidecar, size matches) is never downloaded again: its job becomes Completed. A different file at the path (no sidecar, other size) is left untouched and listed.

## Failures and interruption
- A failed file is skipped and listed at the end of the run, with its reason.
- Pause ends the current write cleanly. The sidecar stays, so the file resumes later.

## Job state and restore (D-032)
- The profile's database holds each job's state and bytes on disk; the UI reads only the database.
- After each queue change, `.tbdm-queue.json` (the whole job list: ids, path, size, position, state, destination) is written atomically (temp + rename, debounced to once every few seconds) in the default destination.
- Reconcile scan: at start and after a destination change, each job's state and bytes on disk are updated from its sidecar and file length, on the plain path. A job whose file is complete without a sidecar becomes Completed.
- If the database has no jobs but `.tbdm-queue.json` or sidecars exist, a banner offers "Restore N jobs".

## Interrupted-download scan
- At start, after each run and on destination change, the app walks the destination for `*.tbdm` sidecars. A sidecar matches the active profile's library by torrent and file id when the path still agrees, else by relative path. Sidecars of another account are ignored; files already queued are left out.
- A banner shows "N interrupted download(s) · size" with one action, "Queue them all", which appends them to the queue. A normal run then resumes them. Works offline.

## Speed cap
- One cap for the whole run, saved in settings and set from a chip on the download strip; Okio `Throttler` in the read loop, changeable mid-file (D-037).

## Writing to an SD card
- Writes go through the volume interface (`09-storage.md`); on an SD card through SAF, with the same Range resume.

## Preflight
- Before a run, free space at the destination is compared with the queue's remaining bytes (missing part of partials, nothing for finished files), keeping 64 MiB spare. If it doesn't fit, the run doesn't start and the dialog says why. A need of 1 GiB or more is stated in a dialog and confirmed before the run.
- Storage access is checked at start; on API 33+ the notification permission is requested.
- Each file checks free space before it starts. If space runs short, the current file stops cleanly (resumable) and the run ends with an explanation.
