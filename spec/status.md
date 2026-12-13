# Status

Spec version 0.5.11 · Revision date 2026-12-13. v0.7.11 (2026-12-13) gives the filter a search bar shape, moves Sort and Expand all into the funnel menu on phones, puts the selection bar at the top, shares one banner slot, shows details as a bottom sheet, uses tabular figures, keeps only actions on the right of Completed and Saved rows, adds the scrub handle there, and orders Saved places attached first and by best match while filtering (D-125), not yet tried on a device. v0.7.10 (2026-12-13) stages an attached session's changes made while the host is away and, once it is back, has the user review them (with what changed on the host meanwhile) before they are sent (D-124), not yet tried on devices. v0.7.9 (2026-12-13) redesigns the Library row (facts line, status line with storage glyphs, only the action on the right), tints ⊕ for partly queued or saved items and asks before adding them (new files by default), replaces Saves to and Sorted into with a breadcrumb, moves the filter chips into a funnel menu, ranks sections while filtering and adds a scrub handle (D-123), not yet tried on a device. v0.7.7 (2026-12-13) keeps raw spaces in a pasted magnet's name part of the magnet, makes Watched in the info pane act on the selection, turns the Library's Categories on by default with sections A to Z (Other last), and adds the filter to Saved (D-121), not yet tried on a device. v0.7.6 (2026-12-13) adds the Owner, Guest and Viewer roles, chosen at pairing and changeable in Remote access (D-120), not yet tried on a device. v0.7.5 (2026-12-13) fixes an attached session's progress freezing after Disconnect and a new attach, and adds the host's version to the session strip, Expand all / Collapse all, the drawer's version footer and Add account in the switcher (D-119). v0.7.4 (2026-12-13) adds several TorBox accounts with one queue, the account switcher, account markers and filter chips, Add account and Remove (D-118), not yet tried on a device. v0.6.14 adds Diagnostics → Self-check with 13 checks, fixes and a remote run (D-105) and relaxes the glyph rule (D-106), not yet tried on a device. v0.6.15 starts hosting again after a restart or an update when it was on (D-107). v0.6.16 (2026-12-12) adds the Settings screen, Test key and Replace key (D-108); v0.6.17 changes a host's session settings from an attached device (D-109). Neither is tried on a device yet. v0.6.9 (2026-12-11) adds the CI run to the HUD through SoftFog Core 0.7.0 (D-078). v0.5.8 (2026-12-08) adds the Saved view, storage endpoints, relink and Watched (D-063). v0.5.9 keeps missing finished files completed instead of downloading them again (D-064). Neither is tried on a device yet. v0.5.10 (2026-12-08) adds auto-sorting into Shows, Movies, Audiobooks and Other (D-066), not yet tried on a device. v0.5.11 (2026-12-09) makes the default download folder changeable, with a storage chooser (D-069), and adds Move to… for selected jobs, taking all active jobs along on a default change, and a badge for jobs not going to the default (D-070), and a "Don't move files" option plus an internal copy of the queue backup (D-071); merged 2026-12-09. On the phone it repeatedly reported that the queue backup's temp file couldn't be renamed; v0.6.8 (2026-12-10) writes in place when a rename is refused and logs why (D-079). v0.5.1 (2026-12-07) moves the updater, About and changelog to softfog core 0.3.0 (D-056); the first in-app update from 0.5.0 to 0.5.1 still runs on tbdm's own updater, later ones on softfog's, not yet tried. v0.1 checked on the tablet by the user 2026-12-01 (app v0.0.5). v0.2 built as app v0.2.0 (2026-12-01): fzf filter, tri-state marking, queue screen, cache schema 2. v0.3 built as app v0.3.0 (2026-12-01): sequential downloads with Range resume and `.tbdm` sidecars, foreground service and notification, preflight, interrupted-download scan, tree progress fill. v0.3.0 installed on the tablet through `apkdelta tbdm` on 2026-12-02 (delta of 2.8 MB, digest verified, versionName 0.3.0); downloads themselves are not yet tried. v0.3.3 installed 2026-12-03 (Start/Pause strip); v0.3.4 published (notification toggle). Design for 0.4 approved 2026-12-03 (D-031 to D-038). v0.3.5 (storage volumes check, SAF back end) and v0.4.0 (cache schema 3, jobs that stay until removed, reconcile scan, folder progress, queue backup) built 2026-12-03; not yet tried on the tablet. v0.4.1 (2026-12-03): direct SD card writes with All files access on API 30+, for the user's Android 11 phone (D-040). v0.4.1 installed on the tablet 2026-12-03 and crashed on startup: the library view model started its restore and backup coroutines before their state was initialised. Fixed in v0.4.2. v0.4.3 (2026-12-04): in-app updater, installed on the tablet 2026-12-04 through apkdelta. v0.4.4 changed nothing but the version and was installed by the in-app updater on 2026-12-04 (it worked, but the app did not reopen by itself). v0.4.5 shows times in local time (D-045). v0.4.6 adds the "updated, tap to open" notification (D-046), not yet tried. v0.4.7 adds destination rules, the folder picker and moving started files (D-047), not yet tried. Next: destination rules. Torrent `created_at` (added to the account) vs `cached_at` (first cached by TorBox) confirmed on 2026-12-01: for 4 torrents `cached_at` was days to months earlier. TorBox fields for `user/me`, `mylist` and `requestdl`, and Range resume on the download server, confirmed against a real response on 2026-11-27.

## UNVERIFIED claims
- TorBox torrent ids are unique across accounts (two accounts adding the same torrent get different ids), so a job finds its account by torrent id (D-118). Self-check's Queue health warns when two accounts' libraries share an id.
- `ActivityManager.isBackgroundRestricted`, `PowerManager.isIgnoringBatteryOptimizations` and `PackageManager.canRequestPackageInstalls` report the same state as Android's settings pages on the tablet (Android 10) and the phone (Android 11); self-check D-105 relies on them.
- Writing in 1 MiB chunks (D-093) noticeably lowers battery use on the Android 11 phone; FUSE's per-write cost is the main reason the app used more battery than Chrome there (to be measured with the power records, v0.6.10).
- `BatteryManager` reports the charge counter (µAh) on the tablet and the phone; otherwise the power records fall back to %.
- In battery saver, an idle host whose CPU sleeps still accepts an incoming connection (the network wakes it) on the phone and tablet.
- The fzf port ranks like real fzf beyond the cases in `FzfTest` (pending the tablet comparison).
- `mylist` paging with `offset` / `limit` (default 1000) and `bypass_cache` applies to torrents.
- The torrent list is refreshed server-side about every 600 s unless forced.
- `requestdl` links are valid about 3 hours.
- `user/me` `plan` numbering (0 Free, 1 Essential, 2 Pro, 3 Standard); `user/me` is cheap enough for key checks.
- `createtorrent` takes multipart `magnet` or `file`, `name`, `seed`, `allow_zip`, and returns `torrent_id`, `name`, `hash`; its `detail` says "Found Cached Torrent" when TorBox already had it (TBxDM shows "Cached" when `detail` contains "cached").
- `createtorrent` accepts a magnet holding only the info hash (`xt=urn:btih:` and `dn`, no trackers) and adds a torrent TorBox has cached (restore of "hash only" Archive entries).
- `exportdata?type=magnet` returns the torrent's magnet in `data`; its docs say it is "not compatible with cached downloads", so it may fail for most torrents (checked by the fish snippet in the 2026-12-10 design doc).
- `mylist` items carry `magnet` (seen null for the user's torrents on 2026-11-27; whether it is ever filled is unknown).
- `controltorrent` takes JSON `torrent_id` and `operation: "delete"`.
- The exact URL of TorBox's API key page.
- On Android 15+, the `dataSync` foreground service's 6 h limit ends a run through `onTimeout`, and the next start resumes it.
- On API 29, the removable SD card is readable through plain paths (`/storage/XXXX-XXXX/...`) with legacy storage, and `StatFs` works there.
- On Android 11 (API 30) with All files access, the removable SD card is writable through plain paths (`/storage/XXXX-XXXX/...`), outside `Android/data`.
- A SAF `"rw"` file descriptor on the tablet's SD card supports seek and append, so Range resume works there.
- A persisted SAF tree grant survives reboot and app update on the tablet.
- On API 29, legacy storage plus `WRITE_EXTERNAL_STORAGE` is enough to write and resume files under `Download/torbox` on the tablet.

- A conditional GitHub API request answered with 304 doesn't count against the unauthenticated rate limit of 60 an hour.
- An app can open a `PackageInstaller` session, stream a verified APK into it and update itself with only Android's confirmation on Android 10 and 11.

- The updater's delta rebuild of CI's APKs verifies against the SHA-256 on the first try (apkdelta's does, so the plan is the same); otherwise it falls back to a whole download.
- Android 10's installer accepts the confirmation intent started from the result receiver while the app is in front.

- Android delivers `MY_PACKAGE_REPLACED` to the new version after an in-app update on Android 10 and 11, even though the app wasn't running, and the notification's tap opens the app.

- Android's folder picker lets the user choose a folder on the SD card (and internal storage) and its tree id maps to a plain path (`/storage/XXXX-XXXX/...`); on Android 11+ it refuses a volume's top folder and `Download`, so a sub-folder must be chosen.
- Moving a file between internal storage and an SD card (copy, size check, rename, delete) works through the volume back ends on both the tablet and the phone.
- The update progress notification keeps updating while the app is in the background during an update (no foreground service; the process is expected to stay alive for the few minutes the download takes).
- A long press on the Start/Resume button is detected from its press interactions (600 ms), and the release after it does not also start a run.

- `StorageVolume.uuid` of an SD card stays the same across removal, reinsertion and reboot on the tablet and the phone, and matches its `/storage/<id>` folder, so a card is recognised as the same endpoint (D-063).
- `StorageManager.storageVolumes` lists only mounted cards as `MEDIA_MOUNTED`, so a card that is out shows its files as "away" rather than "missing".
- Relink's bounded search (8 levels, 50,000 entries) finishes in a few seconds on the tablet's SD card.
- Why the Android 11 phone (All files access on) refused renaming `.tbdm-queue-<id>.json.tmp` to `.tbdm-queue-<id>.json` in internal `Download/torbox` (2026-12-09). 0.6.8 logs the reason from `Files.move` (D-079).

- On Android 10, the folder picker opened at an SD card's `Download` (`EXTRA_INITIAL_URI`) starts there and lets the user create and choose `torbox` inside it, so a card can become the default download folder in one step (D-069).

- Starting hosting from `BOOT_COMPLETED` or `MY_PACKAGE_REPLACED` works on the phone (Android 11); on Android 12+ both broadcasts are exempt from background foreground-service limits, and Android 15's boot limits don't cover `connectedDevice` (D-107).
- A socket made through the Bluetooth network's `Network.socketFactory` reaches the phone while SocksDroid's VPN is on; else SocksDroid needs the private ranges bypassed.
- A `connectedDevice` foreground service with a partial wake lock keeps the phone answering with its screen off (Doze); the battery cost is acceptable.
- Starting the download service from a request handled while only the hosting service runs is allowed (no restriction on Android 10 and 11; Android 12+ background-start limits UNVERIFIED).
- The Library refresh, run from the hosting service, behaves as it does from the Library screen.
- A Java or Kotlin age library works on API 29 and armeabi-v7a, with chunk-level resume (else Tink streaming AEAD, `19-private-jobs.md`).
- TorBox offers no read-only or scoped API keys.
- Bluetooth tethering between the phone and the tablet carries about 1 to 2 Mbit/s.
- The first library sync of a session (deflated) takes under a minute over Bluetooth tethering for the user's library, and a Room mirror of it costs a few MB at most (D-111).
- The host folder browser lists an SD card's folders on the Score 7T (Android 10, SAF writes): `File.listFiles` may return nothing there without All files access (D-114).
- The edge strip opens ☰ on a rightward drag from the left 20 dp without stealing taps, vertical scrolls or row swipes that start further in, on the tablet and the phone (both 3-button navigation); the 200 dp exclusion band under gesture navigation is untested (D-115).
- From the tablet, Update Phone downloads and stages the phone's update and the phone shows Android's confirmation (or its "update ready" notification) for the tap; hosting comes back after the install and the tablet reconnects (D-116).
- A session controller per attached device (a second view model on the host) costs little memory and battery on the Score 7T; its Saved check scans the host's storage once per attach (D-114).

## Confirmed
- 2026-12-10, by the user: on Bluetooth tethering the phone sharing its connection is the tablet's gateway at `192.168.44.1`.
- Which HTTP codes TorBox's download servers send for an expired link (taken as 403 or 410, D-104).
- How quickly Android 10 marks a Bluetooth PAN network VALIDATED on the tablet, and whether it ever stays unvalidated while the internet works (Limited is tried every 2 min, D-104).
- Releasing the wake lock during long waits lets the run wake on Android's network callback and the wait's timer under Doze with a foreground service (D-104).
- Android Keystore EC keys work as TLS keys in the platform's `SSLServerSocket` and `SSLSocket` (mutual TLS) on Android 10 and 11: pairing and attach work between the phone and the tablet (user, 2026-12-12, D-075).

## Open questions
- Real fzf's ranking for the fixture list (`tools/fzf-compare.fish`) not yet captured.
- Not yet checked on the tablet: downloads (resume after Stop, after killing the app, and after a reboot), the notification and its Stop action, the interrupted-download banner.
- Auto-sorting's thresholds (70% for a movie, 80% audio and 30 MB average for an audiobook, 4 shared characters for a numbered series) sort the user's real library as expected; only checked against made-up names in `CategorizerTest`.
