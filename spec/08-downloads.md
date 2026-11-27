# Downloads

## Engine
- OkHttp, with a single coroutine loop: take the next queue item, resolve its link (`requestdl`) right before its turn, stream it to disk, repeat. Strictly one file at a time.
- Runs as a foreground service with type `dataSync` on API 29 to 33. On API 34+ it runs as a user-initiated data transfer job, which has no foreground-service time cap.
- The ongoing notification and the in-app view show file i/N, %, speed and ETA. The tree shows a progress fill (`05-tree-ui.md`).
- DownloadManager is not used: it runs its own queue and retries, gives coarse progress, and can't re-resolve expiring links.

## Files on disk
- Path inside the destination = the path TorBox reports (torrent folder / sub-folders / file).
- A download writes at the file's final path, with a sidecar `<file>.tbdm` beside it. The sidecar is JSON: torrent id, file id, relative path, expected size, bytes confirmed, profile account id, UTC timestamp.
- The sidecar is deleted when the file completes and its size matches. Nothing else is left behind.

## Resume
- Request `Range: bytes=N-`. A 206 whose Content-Range total equals the expected size is appended.
- A 200, or a size mismatch, stops that file and asks: restart from zero, or skip. The app never restarts silently.
- A finished file (no sidecar, size matches) is never downloaded again without asking.

## Failures and interruption
- A failed file is skipped and listed at the end of the run, with its reason.
- A user stop ends the current write cleanly. The sidecar stays, so the file resumes later.

## Interrupted-download scan
- On start and on destination change, the app scans the destination for `*.tbdm` sidecars and matches them to the active profile's library by relative path.
- It shows "N interrupted downloads" with one action that queues them all. A normal download then resumes them.

## Preflight
- Before a run, free space is compared with the total remaining bytes of the queue. A need of 1 GiB or more is stated up front.
- If space runs short mid-run, the current file stops cleanly (resumable) and the run ends with an explanation.
