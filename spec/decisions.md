# Decision log

Append-only. Each entry: what, why, what it supersedes. Entries are never edited afterwards; a later entry supersedes an earlier one.

Closed at D-148: newer decisions are one file each in [decisions/](decisions/).

## D-001 · 2026-11-27
What: Build TBxDM, an Android (Kotlin + Compose) successor to tbx. Application id and root package `app.softfog.tbdm`; private repository `koedx/tbdm`; spec and workflow laid out like amvc (`CLAUDE.md` principles, `spec/` topic files, this log, `status.md`).
Why: User choices; one workflow across the user's Android projects.
Supersedes: the tbx fish function + Python Textual TUI (kept as reference).

## D-002 · 2026-11-27
What: Download engine is OkHttp in one sequential coroutine loop, run as a `dataSync` foreground service on API 29 to 33 and as a user-initiated data transfer job on API 34+. DownloadManager is not used.
Why: Full control over order, per-file link resolution, progress and resume. Android 15 caps `dataSync` services at about 6 h per day; user-initiated jobs have no cap.
Supersedes: aria2c in tbx.

## D-003 · 2026-11-27
What: Partial downloads are written at their final path with a `<file>.tbdm` JSON sidecar; resume uses HTTP Range and stops to ask if the server won't resume.
Why: Same model as aria2's control files, so the interrupted-download scan works the same way; never restarts silently.
Supersedes: aria2 `.aria2` control files.

## D-004 · 2026-11-27
What: Storage through plain file paths: legacy storage on API 29, All files access on API 30+. Default destination `Download/torbox`.
Why: Same choice as amvc; fastest scans and simplest resume on a low-power chip; sideloaded, so Play policy doesn't apply.
Supersedes: the SAF folder picker proposed in the first recommendations.

## D-005 · 2026-11-27
What: Fuzzy filter is a Kotlin port of fzf's matcher (V2 + V1 fallback, path scheme, extended syntax), tested against real fzf rankings.
Why: No JVM library implements fzf's ranking or syntax; edit-distance libraries rank differently.
Supersedes: nothing.

## D-006 · 2026-11-27
What: Library cache in Room, one database per profile, observed through Flow.
Why: Marks, queue reorders and refreshes need keyed, transactional updates; a JSON file would be rewritten in full each time.
Supersedes: nothing.

## D-007 · 2026-11-27
What: API keys are encrypted with a non-exportable AES-256-GCM Keystore key; only ciphertext and IV are stored, in DataStore, excluded from backup and transfer.
Why: Keystore can't hold arbitrary strings directly; this keeps the plaintext key out of every file and backup. androidx security-crypto is deprecated.
Supersedes: reading the key from `pass` in tbx.

## D-008 · 2026-11-27
What: First-run onboarding: welcome, API key (checked with `user/me`, or saved unchecked offline), storage access and destination, first library load. The key is editable later in Settings.
Why: User requirement.
Supersedes: nothing.

## D-009 · 2026-11-27
What: Several API keys can be saved as profiles, labelled by the account's email from `user/me`, switched from a dropdown. Each profile has its own cache, marks and queue.
Why: User request, made possible by `user/me` returning the account's id and email (UNVERIFIED).
Supersedes: the proposal to clear the cache and queue when the key changes to another account.

## D-010 · 2026-11-27
What: Launch draws the tree from cache at once and refreshes in the background, with a thin progress bar ("Refreshing library…") and a snackbar with the outcome.
Why: User request: responsive launch, non-blocking refresh, transient status.
Supersedes: nothing.

## D-011 · 2026-11-27
What: Toolchain, CI and signing follow amvc: AGP 9.5, Kotlin 2.4, Gradle 9.8, compile/target SDK 37, minSdk 29, Java 17; `android.yml` with dev pre-release and `v*` releases; tbdm's own PKCS12 keystore. The app must work on API 30+ as well as the API 29 tablet.
Why: User request: same workflow as amvc and filen; the app will also run on newer Android versions.
Supersedes: nothing.

## D-012 · 2026-11-27
What: Torrents only. Usenet and web downloads are out of scope for now.
Why: Matches tbx; the data model stays generic enough to add them later.
Supersedes: nothing.

## D-013 · 2026-11-27
What: Download progress is shown as a background fill of the tree row (file rows: that file; folder and torrent rows: aggregate of queued files below), plus a percentage in text.
Why: User request; text keeps progress readable without colour.
Supersedes: nothing.

## D-014 · 2026-11-27
What: Torrents can be deleted from TorBox from the tree (online, confirmed, local files kept) and added through an Add torrent screen (magnet or `.torrent` file), which also opens from magnet links, `.torrent` files and shares.
Why: User request.
Supersedes: nothing.

## D-015 · 2026-11-27
What: Local layout on the tablet follows the user's amvc setup: code projects under `~/dev`, signing keys under `~/dev/keys` (tbdm's at `~/dev/keys/tbdm-release.jks`), other project files in a per-project folder.
Why: User request; one layout across projects.
Supersedes: the `~/tbdm-release.jks` path in the first keystore instructions.

## D-016 · 2026-11-27
What: On the tablet, `~/dev/tbdm/` is the project folder; the git clone lives in `~/dev/tbdm/repo/`; everything outside git (APKs, captured output, test data) sits beside it in `~/dev/tbdm/`. Keys stay in `~/dev/keys/`.
Why: User request: keep the clone clean and separate from local files (amvc keeps local test clips inside its clone).
Supersedes: the per-project folder part of D-015.

## D-017 · 2026-11-27
What: Sub-packages under `app.softfog.tbdm`: `api` (TorBox client), `data` (Room cache, profiles), `secure` (Keystore, API key), `filter` (fzf port), `download` (engine, sidecars, scan), `ui` with one sub-package per screen (`tree`, `queue`, `onboarding`, `settings`, `addtorrent`) plus `theme`.
Why: Approved by the user.
Supersedes: nothing.

## D-018 · 2026-11-27
What: v0.1 is built in five steps, one commit each with CI green before the next: (1) Gradle project, CI and signed dev APK with the HUD; (2) TorBox API client and models with JVM tests; (3) Keystore key storage and onboarding; (4) Room cache and background refresh; (5) tree view.
Why: Same step-by-step practice as amvc; the tablet can't build, so every step is checked in CI.
Supersedes: nothing.

## D-019 · 2026-11-27
What: Onboarding has three steps (welcome, API key, storage and folder). The first library load runs on the library screen with the normal refresh bar, not as a fourth onboarding step. The library cache uses Room 2.8 with its schema JSON committed under `app/schemas/`.
Why: One refresh path with one progress display, instead of two; the schema files let later versions migrate the cache rather than wipe it.
Supersedes: onboarding step 4 in D-008.

## D-020 · 2026-12-01
What: Sort "new" by `created_at`, read as the date the torrent was added to the account; show `cached_at` (first cached by TorBox) in the info pane only. Both are stored from cache schema 2.
Why: User wants to sort by date added to the account. The real response has both fields; their meaning is UNVERIFIED until compared on the tablet.
Supersedes: nothing.

## D-021 · 2026-12-01
What: Marks are the queue: one `queue_item` table with positions 1..N, no separate mark table. The fzf port is V2 only (no V1 fallback); the filtered tree is shown fully expanded.
Why: The spec already defines marking as queue membership, so two tables could only disagree. V1 exists in fzf for memory limits that library paths don't reach.
Supersedes: the `mark` table in 04-library-cache.md.

## D-022 · 2026-12-01
What: `APP_VERSION` follows the milestones from v0.2: 0.2.0 is the v0.2 build (filter, marking, queue). v0.1 shipped as 0.0.1 to 0.0.5.
Why: One number for both, so the HUD says which milestone is installed.
Supersedes: nothing.

## D-023 · 2026-12-01
What: Downloads run in a `dataSync` foreground service with a partial wake lock on every API level. The user-initiated data transfer job on API 34+ is deferred. A ranged request answered with 200 is listed with a "restart from zero" action instead of a blocking prompt; running out of space ends the run; interrupted downloads are matched by ids, then by path. Folder rows above the current file show its fill in a lighter tint, not an aggregate.
Why: The tablet is API 29, where the service has no time cap; one engine path is simpler to test. On Android 15+ the 6 h cap stops the run like a user stop, and the next start resumes it. Listing problems keeps the run going without waiting for input. An aggregate folder fill would jump as finished files leave the queue.
Supersedes: the API 34+ job in D-002; the aggregate folder fill in 05-tree-ui.md.

## D-024 · 2026-12-01
What: Each push to main publishes its own pre-release `dev-<sha7>-run<N>` (10 kept) instead of refreshing a rolling `dev` release. The tablet installs builds with apkdelta (`apps/tbdm.toml`, `latest = "run-number"`, `private = true`), which gained GitHub-token support for private repos.
Why: User chose private-repo support in apkdelta (2026-12-01). apkdelta caches by tag, so a rolling tag would hide new builds; run-numbered tags also follow CLAUDE.md's no-rolling-names rule.
Supersedes: the rolling `dev` pre-release in D-011.

## D-025 · 2026-12-02
What: tbdm APKs live only in apkdelta's central cache, `~/dev/apkdelta/apks/tbdm/`; no `~/dev/tbdm/apk/` folder.
Why: User chose one central APK cache for all apps (2026-12-02): APKs are re-downloadable, and apkdelta owns, prunes and space-checks them.
Supersedes: `~/dev/tbdm/apk/` in D-016 and the tbdm cache setting of 2026-12-01.

## D-026 · 2026-12-02
What: Signing keys live in each project's folder, `~/dev/<proj>/keys/` (tbdm: `~/dev/tbdm/keys/tbdm-release.jks`), not in a shared `~/dev/keys/`.
Why: User preference for project-level modularity (2026-12-02). With the `<proj>/repo/` layout the keys sit outside the git clone. Projects whose clone is the project folder itself must move to `<proj>/repo/` first.
Supersedes: `~/dev/keys/` in D-015 and D-016.

## D-027 · 2026-12-03
What: Download speed is an exponentially weighted average of once-a-second samples (time constant about 8 s); ETA comes from it and is rounded; the run state updates at most every 250 ms.
Why: The first version (a 5 s window sampled on every read, UI updated per read) made speed and ETA jump; the user found it frantic. A time-based EWMA at 1 Hz is the common approach for download clients: calm, yet it follows real changes within seconds.
Supersedes: the 5 s window meter in the v0.3 runner.

## D-028 · 2026-12-03
What: The download notification shows "File i/N · %" in its title and "speed · time left" in its text, with Pause and Resume buttons. "Stop" becomes "Pause"; after a pause a non-ongoing Paused notification offers Resume.
Why: User asked for the usual download-notification elements (speed, %, ETA, pause/resume). Pause is the same operation as the old Stop: the run ends cleanly and the sidecars carry the state, so one resume path covers pause, crash, reboot and Android's 6 h limit.
Supersedes: the Stop action in D-023 and 08-downloads.md.

## D-029 · 2026-12-03
What: Start, Pause and Resume, with a one-line progress strip, are on the library screen as well as the queue screen. The queue screen is for advanced queue management (order and removal now; speed cap, moving the destination and per-item controls to come), in the manner of Flud. Both screens share one start path (permissions, preflight).
Why: User request: the main view should control downloads like a typical download manager; the queue view is for finer control.
Supersedes: Start living only on the queue screen (07-queue.md).

## D-030 · 2026-12-03
What: Pause and Resume toggle one notification in place: on Pause the service detaches its notification (`STOP_FOREGROUND_DETACH`) and the same id switches to "Paused · Resume"; Resume restarts the service, which takes the same notification back.
Why: User found a second "Paused" notification pointless. The service has to stop while paused (an idle foreground service holds resources and counts against Android 15's time limit), but detaching keeps the notification itself.
Supersedes: the separate Paused notification in D-028.

## D-031 · 2026-12-03
What: A removable SD card is written through the Storage Access Framework (SAF). The user grants a folder on the card once with the system folder picker; the app persists that tree permission and lists grants in Settings → Storage volumes, where they can be revoked. Downloads go through one volume interface (make folders, open for read-write at an offset, rename, delete) with a plain-file back end for internal storage and a SAF back end (a `"rw"` file descriptor, so Range resume still seeks and appends). Sizes, sidecars and free space are read through plain paths on every volume. Settings → Storage volumes runs a write / append / seek / delete check per volume and shows pass or fail per step; it ships first, before anything relies on SAF.
Why: User requirement (2026-12-03): an SD card destination is a must. On API 29 legacy storage reads every volume but writes only the primary one; SAF is the supported way to write a removable card. Plain-path reads keep scans fast on the MT8168. The check proves the approach on the tablet before the rest builds on it (user's pick).
Supersedes: SAF as a rejected alternative in 09-storage.md.

## D-032 · 2026-12-03
What: Job state lives in the profile's Room database first (order, state, bytes on disk, destination rules, speed cap in settings). A sidecar `<file>.tbdm` is still written when a file's download starts, not when it is queued. After each queue change the app also writes `.tbdm-queue.json` (the whole job list) atomically (temp file + rename, debounced to once every few seconds) in the default destination. At start and after a destination change a reconcile scan updates each job's state and bytes on disk from sidecars and file lengths; if the database has no jobs but a backup or sidecars exist, the app offers "Restore N jobs".
Why: User asked whether the app database or sidecars should hold job state (2026-12-03). The database is fast and atomic; the sidecar survives uninstall and travels with the file; one backup file covers jobs not started yet without creating folders and files on (slow SAF) storage for every queued file, and leaves no cruft for jobs that never start. User approved ("ur suggestions lgtm").
Supersedes: the interrupted-download banner as the only restore path in 08-downloads.md.

## D-033 · 2026-12-03
What: A queued file stays a job until the user removes it from the queue, with a confirmation. Finished files stay as Completed. Unchecking a file or folder in the tree asks first when it would remove jobs ("Remove 12 jobs from the queue? 3 are partly downloaded; their partial files stay on disk."). Removing a job never deletes a file on disk; deleting a file is a separate, explicit action. Job states: queued, downloading, paused, completed, skipped, needs attention (with the reason).
Why: User requirement (2026-12-03): "once a file has been queued, only deleting from queue (with confirmation) should remove it."
Supersedes: finished files leaving the queue (08-downloads.md) and unmarking removing queue items without asking (07-queue.md).

## D-034 · 2026-12-03
What: A destination rule can be set on a torrent, a folder or a file; the most specific wins (file, nearest folder, torrent, default). The path below the destination still mirrors TorBox. Changing a destination asks whether started or finished files move too. A move pauses the run if it touches the current file, checks free space at the new place, streams the file and its sidecar there with progress, checks the copy's size, then deletes the original and resumes. It can happen at any point in a run.
Why: User requirement (2026-12-03): per-file and recursive destinations, and moving in-progress items, for example sending a TV season to the SD card.
Supersedes: the single destination folder in 09-storage.md.

## D-035 · 2026-12-03
What: A folder's (and torrent's) progress = bytes on disk of its queued files ÷ total size of its queued files; files not queued don't count. The row fill uses the same figure. Values come from the database, updated by the live run and the reconcile scan, so scrolling never touches the disk.
Why: User requirement (2026-12-03). It is stable now that finished jobs stay in the queue (D-033), which was the reason for not aggregating in D-023.
Supersedes: folder rows showing only the current file's fill (D-023, 05-tree-ui.md).

## D-036 · 2026-12-03
What: One main screen in the manner of Flud, with a segmented button for **Library | Queue**. There is no separate Done view: the Queue view ends with a collapsible "Completed (N)" section and a "Remove completed…" action (confirmed; files stay on disk). Selecting a row turns the bottom strip into a contextual command bar (queue or remove, pause or resume this item, move to top, destination, expand all) under an info panel with tappable fields (destination and why, status, free space at the destination against what is still needed). Long press opens a menu with the same actions. In the Queue view each row has a drag handle (library `sh.calvin.reorderable`), swipe right pauses or resumes, swipe left removes after a confirmation with an Undo snackbar. The 0.3 queue screen is folded into the Queue view.
Why: User requests of 2026-12-03 (core features on the main view, contextual commands, grip reorder, swipe, long press). A Done view would duplicate the Queue view's completed badges; one list with a collapsed section is simpler (user asked what Done would add). Compose has no built-in reorderable list; the library is small and widely used.
Supersedes: the separate queue screen (D-029, 07-queue.md) and the Library | Queue | Done views in the 0.4 design draft.

## D-037 · 2026-12-03
What: The speed cap is one limit for the whole run, saved in settings and set from a chip on the download strip. It uses Okio's `Throttler` (a token bucket that can change mid-file) in the read loop.
Why: User asked for a speed cap and what Flud uses (2026-12-03). Okio already ships with OkHttp, so no new library is needed.
Supersedes: nothing.

## D-038 · 2026-12-03
What: Build order: 0.3.5 the volume interface and Settings → Storage volumes check; 0.4.0 cache schema 3 (job state, bytes on disk, destination rules), jobs that persist, reconcile scan, folder progress and the queue backup; 0.4.1 destination rules, picker, info panel fields and moving files; 0.4.2 the dashboard views, command bar, long press, swipe, drag and the speed cap; 0.5 add and delete torrents and accounts in Settings.
Why: The SAF check needs the tablet, so it ships alone first and can be tried while schema 3 is built.
Supersedes: the v0.4 and v0.5 phases in 00-index.md.

## D-039 · 2026-12-03
What: The queue backup is one file per account, `.tbdm-queue-<account id>.json`, in the default destination. It is not written until the restore offer has been checked, and an empty list only after the session has seen jobs. The reconcile scan also runs right after files are queued. The download runner sets each job's state as it goes (downloading, completed, needs attention with the reason, paused on Pause) instead of removing finished files.
Why: With several profiles a single `.tbdm-queue.json` would be overwritten by whichever profile wrote last. Writing an empty queue on a fresh install would erase the backup the restore offer needs.
Supersedes: the single `.tbdm-queue.json` name in D-032.

## D-040 · 2026-12-03
What: With All files access (API 30+) every volume, the SD card included, is written directly through plain paths; SAF is used only without it (API 29, the tablet). Settings → Storage volumes shows the Android version and whether All files access is on, offers the storage permission when missing, checks direct writes on every volume and, where a folder is granted, writes through it too. The build order shifts by one: destinations in 0.4.2, the dashboard in 0.4.3.
Why: The user will use SD card downloads mainly from an Android 11 phone, and the app must still work on the Score 7T (2026-12-03). On Android 11 All files access covers shared storage on removable volumes, so direct writes are faster and simpler than SAF there (UNVERIFIED until the check passes on the phone); Android 10 has no All files access, so the tablet keeps SAF.
Supersedes: SAF as the only way to write an SD card in D-031; the version numbers in D-038.

## D-041 · 2026-12-04
What: Planned work is listed by feature and order, not by version number; a version is assigned when a build is made. 0.4.2 is the fix for the 0.4.0/0.4.1 startup crash.
Why: Fixes and device changes (D-040, this crash) kept shifting pre-assigned numbers.
Supersedes: the version numbers in D-038 and D-040's build-order note.

## D-042 · 2026-12-04
What: The repository `koedx/tbdm` is public. Releases stay `dev-<sha7>-run<N>` pre-releases in the same repo; no separate releases-only repo. apkdelta reads them without a token, and the planned in-app updater will look up releases without authentication. Signing material stays in Actions secrets, and fork pull requests need approval before their workflows run.
Why: User choice (2026-12-04) after comparing a read-only token in the app, a public releases-only repo and a public main repo: nothing to set up or renew per device or in CI, one place for source and releases. The full history was scanned first (31 commits): no keys, tokens or passwords, only the GitHub no-reply and noreply@anthropic.com addresses.
Supersedes: the private repository in D-024 (and the `private = true` setup in apkdelta's tbdm config).

## D-043 · 2026-12-04
What: tbdm gets an in-app updater (`12-updates.md`). It finds releases with one unauthenticated API request, rate-limited by the app itself: silent checks are at least 15 minutes apart, at most 10 in any rolling hour, and stop when the server reports fewer than 15 requests left; the manual check is always allowed until the server's limit is used up. The silent schedule is a setting: On open (default), Daily, Weekly, Never. Silent checks only notify; the user starts the update.
Why: User request (2026-12-04) to avoid hitting GitHub's 60 requests an hour per IP, to stop rapid app switching or debugging from using up checks, and to configure the schedule in Settings. 15 minutes (the user suggested 5) still gives at most 4 checks an hour on open, well under the cap of 10; builds arrive a few minutes apart at most, so a longer gap loses little.
Supersedes: nothing.

## D-044 · 2026-12-04
What: The updater (0.4.3) differs from the plan in three ways: automatic checks run only when the app opens (Daily and Weekly mean at most one per day or week), so there is no background job and no notification; a banner on the library screen announces a newer build; an interrupted update download restarts instead of resuming the installer session.
Why: A background schedule needs WorkManager or alarms, a new dependency whose current stable version I can't verify here, and the app being open is when a banner helps; a session resume would need the hash state saved, for an APK of a few MB. Each can be added later without changing the rest.
Supersedes: the notification and background schedule wording in D-043 and the first version of 12-updates.md.

## D-045 · 2026-12-04
What: Times the app shows to the user use the device's time zone and locale (`ui/LocalTime.kt`). Stored and written timestamps (database, sidecars, queue backup, logs, spec, decision log) stay UTC with a `Z` suffix.
Why: User preference (2026-12-04): UTC suits files and logs, but users expect an app's UX in their own local time.
Supersedes: the blanket UTC rule in CLAUDE.md and the "UTC" display notes in 03-accounts-onboarding.md and 12-updates.md; the UTC dates in the tree and info pane.

## D-046 · 2026-12-04
What: After an in-app update the new version posts an "Updated to X · tap to open" notification, from a receiver for `MY_PACKAGE_REPLACED`, only when the updater marked the install as its own just before committing. The app doesn't reopen by itself.
Why: User asked whether the app should relaunch (2026-12-04). Android stops the old process and apps can't start their screen from the background on Android 10+, so a notification is the supported way; the user chose it over leaving it.
Supersedes: nothing.

## D-047 · 2026-12-04
What: Destination rules (D-034) are built, together with moving started files, in 0.4.7. A rule on a folder or torrent always covers everything below it; there is no "this folder only" variant, and a rule on a file or sub-folder overrides it. The picker is Android's folder picker (`OpenDocumentTree`): its result becomes a path and the grant is kept, so one step both chooses the folder and, on Android 10, gives write access to a card. Rules are keyed by the tree path the info panel shows. The queue backup carries the rules. Preflight adds up the need per storage volume.
Why: Matches the approved design (D-034) with two simplifications: "this item only" on a folder had no clear meaning (files directly inside it can be given file rules), and a separate grant step for the SD card is unnecessary when the folder picker already gives one.
Supersedes: the "this item only / this folder and everything below" scope choice in the 0.4 design draft; the single-destination preflight in 08-downloads.md.

## D-048 · 2026-12-04
What: An install started from Settings → Updates is followed by a notification in the shade: download progress with speed, time left and Cancel, the Android confirmation prompt, the install-permission request, and failures. Checks stay without notifications.
Why: The user wants to see the update's state without keeping the app in front, and the confirmation screen can be hidden behind other apps. The notification gives a way back to it.
Supersedes: nothing; D-044 (no notification for silent checks) still holds.

## D-049 · 2026-12-04
What: The app keeps its own rolling log (about 1 MiB, four levels, secrets redacted, UTC with `Z`) with a Diagnostics screen (filter, copy, share, clear, level). The Start/Resume button is never disabled; a tap that can't act says why, and a long press opens tools (start anyway, rescan, what the app sees, show log).
Why: A Start button that did nothing on the tablet could not be diagnosed: nothing was logged and adb showed nothing. The user asked for tooling to troubleshoot from the device itself.
Supersedes: the greyed-out Start button of 08-downloads.md.

## D-050 · 2026-12-05
What: The Start/Resume checks run in a coroutine launched from the tap, not in an effect keyed on a request flag.
Why: The effect reset its own key, restarted, and cancelled the free-space check before it finished, so Start did nothing (diagnosed from the 0.4.9 log).
Supersedes: the flag-driven effect in the starter.

## D-051 · 2026-12-05
What: The UI follows standard Material 3 patterns for icons and placement (bspp), recorded in `14-ui-conventions.md` and applied on every screen: icon actions at the top right with the overflow menu last, back arrows, sort as a menu, refresh icon with spinner, queue badge, search icon, tooltips and content descriptions. The filter gets an ⓘ help bottom sheet with tap-to-try examples. Start shows "Checking…" while its checks run.
Why: The user asked for standard patterns applied consistently, broken only for stated reasons. A bottom sheet is the Material choice for short reference help; a dialog would block more of the screen for no answer.
Supersedes: the text buttons in the top bar ("alpha ⇄ new", "Refresh", "Queue (N)", "⋮" in the middle, "‹ Library").

## D-052 · 2026-12-05
What: Checkboxes and long press only change a working selection; actions (Add to queue, Remove from queue, Skip) are applied from a command bar. Select all (shown) and Invert follow the filter. Add clears the selection; Add, Remove and Skip offer Undo.
Why: Marking queued files directly, so one stray tap queued a whole torrent and undoing it meant removing jobs one at a time. The user asked to separate selection from the verb.
Supersedes: "marked means queued" (07-queue.md) and long press = expand all below (expand all stays in the info pane).

## D-053 · 2026-12-05
What: The Library | Queue dashboard (D-036) as a segmented button under the top bar of both views; the Queue view gets checkboxes, a shared selection and a command bar (Move to top, Remove, Skip, Download again) with Undo. "Pause/resume this item" from D-036 is Skip / Download again, since a run only ever works on one file. Destination for a selection is not built: per-file rules for many files would clutter the rules; a rule on the common folder (info pane) does the same.
Why: Completes the dashboard with the select-then-act pattern (D-052) and lets jobs be removed or reordered in batches instead of one at a time.
Supersedes: the Queue icon with a badge (D-051) and the one-at-a-time queue editing; D-036's per-item pause/resume and destination actions in the command bar.

## D-054 · 2026-12-05
What: Queue view drag to reorder (handle, `sh.calvin.reorderable` 3.1.0, written on release), swipe right = Skip / Download again, swipe left = remove at once with Undo, and a download speed limit (⋮ → Speed limit, applied live) implemented as a small pure `RateLimiter` in the download loop.
Why: Completes the D-036 dashboard. Swipe-to-remove with Undo instead of a dialog is the Material pattern. The rate limiter replaces Okio's `Throttler` (D-036): reading the limit on every chunk makes a change apply to the running file, and the pure class is covered by JVM tests.
Supersedes: D-036's Okio Throttler choice.

## D-055 · 2026-12-07
What: Views redesign build 1 (approved design doc "TBxDM views redesign"): bottom navigation bar with Library, Transfers, History, Saved (the last two arrive in later builds); library rows without checkboxes (long press starts selection), `#position` chip with a reorder dialog (top, bottom, position), ⊕/⊖ quick add that always confirms for folders, offline badge for saved files, fill only while partly downloaded, a dense stats line (added:/cached:, year only when not current) and a ↓ queued │ ✓ saved line, sort by Name/Date added/Size with a reversible direction, and R8 mapping files attached to each CI release. Auto-sorting will be on by default; "Mark watched?" is never asked on completion (user answers, 2026-12-07).
Why: Separates browsing from queueing, keeps progress and selection visually distinct, and follows standard Android patterns (navigation bar for 4 views, Drive's sort, offline_pin).
Supersedes: the Library | Queue segmented button and checkboxes (D-052, D-053), the single "alpha ⇄ new" order.

## D-056 · 2026-12-07
What: tbdm 0.5.1 uses softfog core (git submodule `softfog/`, composite build, core 0.3.0) for the in-app updater, About, licences and changelog, and removes its own `update/` and `ui/update/` code. ⋮ → Updates becomes ⋮ → About; the library shows softfog's update banner. `CHANGELOG.md` (Keep a Changelog, highlights first) is bundled for About and feeds CI's release notes. Busy hook: pause a running download before installing, resume it if the update is abandoned. The first start after the move keeps the Dev channel (tbdm has no stable release) and deletes the old updater's state and notification channels. The fzf credit is shown as the licences screen's notice. About shows "All rights reserved" until the repository has a licence.
Why: User request (2026-12-07): implement core's changelog / What's new workflow, and show the full APK size beside the delta download with its saving, worded in softfog so every app gets it (softfog D-006, D-007). One updater for all apps instead of two copies.
Supersedes: D-043, D-044, D-046 and D-048 as tbdm-only designs (their content now lives in softfog's spec); the "Updates" menu item and tbdm's own banner.

## D-057 · 2026-12-07
What: Removing a partly downloaded job (bytes on disk, or the file downloading now) always asks first, also from a swipe or a file's ⊖, which otherwise remove at once with Undo. Folders and torrents show their expand state with Material's chevron_right / expand_more icons, always, in their own slot left of the queue position chip (which used to take the arrow's place when something below was queued).
Why: User request (2026-12-07): confirm before dequeuing a partial file; standard expand/collapse glyphs in the library tree.
Supersedes: D-054's no-dialog swipe for partial jobs; D-055's shared arrow/chip slot.

## D-058 · 2026-12-07
What: tbdm moves to SoftFog Core 0.4.0 (softfog D-008): no licence is configured for tbdm (About and the licences screen show none), and About shows no links to the repository. The fzf credit stays as the licences screen's notice (its MIT licence requires it).
Why: User preferences (2026-12-07): add licences only where required; don't advertise the GitHub account in the app.
Supersedes: D-056's "All rights reserved" licence line.

## D-059 · 2026-12-07
What: Views redesign build 2. Transfers has Active and Completed tabs; selection is per tab and switching clears it; checkboxes are gone here too (long press selects, D-055). Completed shows each finished file's time, duration, average and peak speed and destination from a new append-only download journal (`download_journal`, schema 4, automatic migration; schema 3's missing JSON recovered from CI, and CI now warns about uncommitted schema files), and Clear completed removes finished jobs from Transfers at once with Undo while the journal keeps them for History. Also: About and notifications use the brand "TBxDM" as the app name.
Why: Approved views redesign doc ("TBxDM views redesign", build 2); the journal starts now so History (build 3) has data from this build on. User request (2026-12-07): TBxDM branding on About even though the repository is `tbdm`.
Supersedes: the collapsible "Completed (N)" section and "Remove completed…" dialog (D-036, D-053); checkboxes on queue rows; "tbdm" as the configured app name (D-056).

## D-060 · 2026-12-07
What: Updates never hang on downloads and downloads resume by themselves. The busy hook pauses a running download, waits at most 8 s, then answers Ready regardless (an update mid-write recovers like a crash). Pausing cancels the in-flight HTTP call, so a read blocked on a dead connection ends at once and the job becomes Paused, not failed. Downloads paused for an update resume when the update is abandoned or on the new version's first start. The updater's log goes into Diagnostics. Moves to SoftFog Core 0.5.0 (bounded, cancellable waits). The library's ⊕/⊖ sits 12 dp from the screen edge.
Why: User report (2026-12-07): an update stalled on a waiting message after a network drop had put a job in an error state, and needed a force stop; the user must not have to force-stop the app or restart interrupted files by hand. ⊕/⊖ was hard to tap at the edge, where gesture navigation's back swipe takes touches.
Supersedes: D-056's 10 s wait with "a download is still stopping" and Start after a successful update.

## D-061 · 2026-12-07
What: Pauses have an owner. The update's pause (sent with a "for update" flag) resumes by itself after the update or when it is abandoned; a pause by the user (Pause button, notification) is respected: it is never resumed automatically, and a user pause during an update cancels the planned resume.
Why: User request (2026-12-07): a download interrupted by an update should resume seamlessly, but a download the user paused should stay paused until the user resumes it.
Supersedes: nothing (refines D-060).

## D-062 · 2026-12-07
What: Views redesign build 3, History: one screen with the dashboard on top (period chips 7 days / 30 days / This month / a chosen month, totals of files, bytes and average speed, a per-day bar chart drawn with Canvas) and the log of the same period below (last 7 days in full, older downloads under collapsible Year › Month › Week headers with totals). Reads the download journal (D-059).
Why: Approved views redesign doc, build 3. No chart library: a few bars don't justify the APK size.
Supersedes: the History placeholder (D-055).

## D-063 · 2026-12-08
What: Views redesign build 4, Saved (`16-saved.md`). Storage endpoints (table `endpoint`): volumes of this device by volume id (`primary`, or a card's id) with paths kept below the volume's root, and other devices TBxDM never sees; internal storage is named "Internal (<model>)" at once, a new card gets a suggested name and is asked for a name once. Saved records (table `saved_file`) keyed by endpoint and path, matched to library files by torrent key (info hash, else `id:<torrent id>`) and TorBox path; written when a download finishes, when a file with the right name and size and no sidecar is found at its destination (inference after refreshes and reconcile scans), or by the user's "Saved on…". States here / away / missing, re-checked in the background and never erasing a record; the best copy counts. Relink sheet (Moved to…, Find it…, Download again, Forget) with rebase of the torrent's other missing files; search by name and size, bounded (8 levels, 50,000 entries, no hidden or `Android` folders). Watched marks (table `watched`, same key) set and cleared only by the user, shown as a `visibility` eye with dimmed rows. Library chips Hide saved and Hide watched (filter chips) prune the tree. The Saved view lists endpoints as sections (mounted first) with torrents and files, Forget with Undo, rename, remove, add another device. Room schema 5 with an automatic 4->5 migration (new tables only). The queue backup becomes version 3 and carries endpoints, saved records and watched marks.
Why: Approved views redesign doc ("TBxDM views redesign", build 4) and the user's answers (never ask "Mark watched?"; badge `offline_pin`). Paths below the volume root, not absolute paths, so a card mounted at another path still matches. Hash plus TorBox path survives a torrent being re-added under a new id. Bounded searches keep a relink on a large card from stalling the tablet. Where the doc says each endpoint has a TBxDM root folder, the volume's top folder is used: destinations are already free folders (D-034), and a second root setting would duplicate them.
Supersedes: the Saved placeholder (D-055); "saved" meaning a Completed job in the tree (D-055), which now means a saved record (a Completed job without one still counts until its record is written); queue backup version 2.

## D-064 · 2026-12-08
What: A finished file that is missing from its destination stays Completed with a reason and is never downloaded again on its own. It shows `!` (Transfers → Completed, Library, Saved), its saved record is created if missing, and Relink offers Moved to… / Find it…, a place this device can't see (another device, a card that is out, or a new device named on the spot), Download again (which re-queues the same job), or Forget. The reason clears when the file is found again or a copy is here or away elsewhere. Jobs 0.5.8 had set to download again for this reason go back to Completed.
Why: User report (2026-12-08): a completed file deleted outside the app reappeared in Active with a warning that it would download again. A missing finished file is most likely a user's own move or delete, so the default must not spend data and storage on it; relinking or recording where it went is what the user wants.
Supersedes: D-033's "missing finished file needs attention and downloads again on the next start unless removed".

## D-065 · 2026-12-08
What: tbdm stays current with SoftFog Core: the submodule follows softfog's `release` branch (`branch = release` in `.gitmodules`) and Dependabot's `gitsubmodule` updates (daily, no cooldown) open a PR for each new core version, merged by hand with a CHANGELOG line. No code change.
Why: amvc had fallen three core versions behind (found 2026-12-08); the user accepted the same setup for every app (softfog D-010, workflow W-018).
Supersedes: nothing.

## D-066 · 2026-12-08
What: Views redesign build 5, auto-sorting (`17-auto-sorting.md`). A sorting folder (Shows, Movies, Audiobooks, Other, or none) goes between a file's destination (default or rule) and its torrent folder. Detected from TorBox's file names and sizes by the doc's five rules (episode or season tokens, a numbered series, audiobook by audio share plus .m4b, token or long files, movie by one dominant video, else Other), with samples and extras ignored. On by default (Library ⋮, a checkable item, stored per library). A torrent's category is stored for good (table `torrent_category`, schema 6, automatic 5->6 migration; queue backup version 4) right before its first file downloads, or when the user picks one in the info pane (Sort into…, with Move them / Leave them for started files). Torrents with files from before auto-sorting (jobs started or completed, files or sidecars at the unsorted place, saved records, journal entries, files found by inference or interrupted downloads at the unsorted place, restores of older backups) are kept unsorted.
Why: Approved views redesign doc ("TBxDM views redesign", build 5) and the user's answer that auto-sorting is on by default (2026-12-07). The sorting folder applies under rules too, because a rule picks a place and sorting organises what lands there; "No sorting folder" in the info pane opts a torrent out. Deciding once, before the first file, keeps a torrent's files together when TorBox's file list or the setting changes later, and keeping older torrents unsorted honours "never restart a finished or partial file from zero without saying so".
Supersedes: the doc's "a setting, off by default" (the user chose on); the file path being destination / TorBox path (D-034), which now has the sorting folder in between.

## D-067 · 2026-12-09
What: Each storage's TBxDM root is `<volume>/Download/torbox`, and the sorting folders of D-066 go below it. The destination dialog offers a quick choice per mounted volume that sets the rule to that folder, creating it; on Android 10 a card's quick choice opens the folder picker at the card's `Download` so the write grant is given in the same step.
Why: User request (2026-12-09): sort folders all live under a `torbox` root inside Download on every storage, which keeps permissions simple (Download is the one shared folder every Android version lets the app use the same way).
Supersedes: nothing (refines D-034's free folder choice and D-066).

## D-068 · 2026-12-09
What: CI also keeps a pre-release tagged `latest` whose single asset `tbdm.apk` is the newest build from `main` (its tag is moved to the build's commit), and the README links to `releases/download/latest/tbdm.apk` with install steps and a short description of the app.
Why: User request (2026-12-09): a fixed, public direct link to the newest build for installing on a new device. GitHub's own `releases/latest` only follows non-pre-releases, and dev builds' file names change with each build. The tag `latest` and the name `tbdm.apk` match neither the updater's `dev-<sha>-run<N>` tags nor apkdelta's `tbdm-*.apk`, so both are unaffected. A fixed name is the exception to "no rolling filenames", made at the user's request for this one download link.
Supersedes: the one-line README.

## D-069 · 2026-12-09
What: The default download folder can be changed after first-run setup, from Library ⋮ → Download location… and a Default download folder card at the top of Storage volumes. The chooser (also used in first-run setup, replacing the typed path, and by the destination dialog) shows the current folder with its free space, a quick choice per mounted storage (`<volume>/Download/torbox`, D-067) with its free space, and Choose folder…. A change covers torrents without a rule of their own; their started or finished files get Move them / Leave them as for rules. The run reads the default before each file. The queue backup moves with the default (old copy removed), and the restore offer also looks in each storage's `Download/torbox`; restoring a backup found there makes that folder the default again. No separate default per storage.
Why: User request (2026-12-09) to set the default download root on internal storage or an SD card, built from the draft posted in the thread, as the user asked ("draft & then lets build it"). Reading the default per file matches rules (D-034). Moving the backup keeps no cruft at the old place, and looking on every storage finds a backup on a card after a reinstall, when the default starts on internal storage again. A per-storage default would duplicate what a rule plus the quick choices already do.
Supersedes: the default being settable only during onboarding as a typed path (03-accounts-onboarding.md step 3), and the run reading the default once at its start.

## D-070 · 2026-12-09
What: Changing the default download folder asks which jobs go there too: Active jobs (all jobs not completed, started or not, including those a rule sends elsewhere; ticked) and Completed files (unticked). Unticked jobs that followed the default are pinned where they are with a file rule; moved jobs a rule sent elsewhere get a file rule with an empty folder, which means "follow the default" (`FOLLOW_DEFAULT`). Transfers gets Move to… for selected jobs (Default folder, each storage's Download/torbox, or Choose folder…), setting file rules and moving files on disk. Both check write access (a probe file through the target's back end) and space per volume (moved bytes plus what is left to download, plus the margin) before changing anything. Transfers rows going anywhere but the default carry a tertiary badge: an SD card or folder glyph and a short name. The "Saving to" line in Transfers opens the default chooser. Planning is pure (`data/Relocation.kt`, `RelocationTest`).
Why: User request (2026-12-09): a new default should be able to take all queued jobs along, with space and permission checks, and selected jobs need a rebase/move to… action plus a label showing when a job isn't going to the default. The user chose to badge only the exceptions (Material 3 badges mark the unusual; Material has no green or amber roles). Pinning unticked jobs keeps partial files resuming in place and keeps finished files from being reported missing (D-064), instead of downloading them again from zero. File rules leave the rules on torrents and folders as they were for jobs not selected.
Supersedes: D-069's Move them / Leave them question on a default change, which covered only torrents without a rule and let left files download again from zero.

## D-071 · 2026-12-09
What: A default-folder change never moves data without a confirmation that names it: the dialog shows whenever a job has data on disk or an active job has its own folder, the confirm button states the files and bytes that move, 1 GiB or more adds a note that it can take long, and **Don't move files** applies the change rolling forward only (files on disk pinned in place, own folders kept, only jobs not started yet and new jobs use the new default). The queue backup is always also written to internal storage's `Download/torbox` (first), records its default folder, and restore takes the newest copy found, switching the default back only when that folder's storage is mounted. A copy that can't be written is logged; the user is told only when every copy failed.
Why: User request (2026-12-09): large or multi-file moves after a default change must always warn and allow applying the change going forward only, and a backup only on an SD card that is then removed would make the queue look lost. The queue itself stays in the app's database on internal storage; the internal copy covers reinstalls while the card is out.
Supersedes: D-070's dialog without a "move nothing" choice and without the size on its button; D-069's single backup copy in the default folder and switching the default to the folder a backup was found in.

## D-074 · 2026-12-10
What: Sessions are built before the multi-account work, and the first sessions build (0.6.0) gives an attached device full control of the host's queue: Transfers (start, pause, reorder, skip, remove, clear completed, speed limit), adding from the host's library, and the host's Diagnostics. History and Saved of a remote session, Guest and Viewer roles, private jobs and the unified multi-account queue come later and stay proposals (`18-sessions.md`).
Why: User choice (2026-12-10, "Sessions first, full control"): the user wants to manage and troubleshoot the phone's TBxDM from the tablet without juggling devices, starting with an error on the phone.
Supersedes: the roadmap order "accounts, then sessions" in the remote sessions proposal (not yet in the spec).

## D-075 · 2026-12-10
What: Each install has a device key in Android Keystore with a self-signed certificate; a device is identified by its certificate's SHA-256 fingerprint, not its IP. Two devices pair once by comparing a 6-digit code derived from both fingerprints and accepting on the host; afterwards they connect with mutual TLS pinned to the paired fingerprints. Every paired device is an Owner. Devices advertise a name; each side can set a nickname and note that override it locally.
Why: User approval (2026-12-10) of the proposal's device identity and Owner role. On Bluetooth tethering addresses come from DHCP and change, and anyone can claim an IP; a key cannot be claimed. Comparing a code is the Bluetooth and KDE Connect pattern and defeats a man in the middle without a QR scanner. The advertised name plus local override is the user's own lean and Android's pattern for paired Bluetooth devices.
Supersedes: nothing.

## D-076 · 2026-12-10
What: Transport is one TLS socket per attached device on port 47811 (changeable), carrying single-line JSON frames (whole queue on change, run state at most once a second, requests and replies), with pings every 20 s and automatic reconnects. No HTTP server library. Hosts are found without mDNS: remembered hosts, each non-VPN network's gateway, address and port typed in, and a /24 scan. Hosting is off by default and runs in a `connectedDevice` foreground service with a partial wake lock; attaches are notified and listed with Disconnect.
Why: Bluetooth tethering has no working mDNS (user constraint) and little bandwidth; a small framed protocol on platform TLS adds no dependency or memory on the low-RAM tablet. The wake lock is what keeps a phone with its screen off answering; hosting is opt-in because it costs battery.
Supersedes: nothing.

## D-077 · 2026-12-10
What: A Material 3 modal navigation drawer (☰ at the top left of the main views; no swipe to open, which would clash with swiping jobs; ☰ carries a badge with the number of devices attached here) lists This device and remembered hosts, with Add session and Remote access. A remote session opens in its own screen with Transfers, Library and Diagnostics and a tertiary strip naming the host and the connection state.
Why: User request (2026-12-09) for a Termux-style sessions drawer; ☰ because the back gesture takes the screen edge. A strip naming the host keeps it clear whose queue is being changed (never silent). A separate screen keeps the remote views to what the protocol carries in this build.
Supersedes: nothing.

## D-080 · 2026-12-10
What: One queue for all TorBox accounts: each job records its profile, order is one global list, downloads stay one at a time. The account field at Library's top left becomes the account switcher (tap for a menu, no long press); switching changes the library, the account Add torrent and Delete use, and the header's account stats, while Transfers, History and Saved show every account, and is allowed during a download. Each account has a monogram avatar (letter and colour, changeable) shown on Transfers and History rows, with account filter chips, only while the queue mixes accounts.
Why: User request (2026-12-09) for a unified queue across accounts with the account visible on each item, and approval of the design doc's recommendations (2026-12-10, "all dd recs lgtm"). A tap menu is Material's account-switcher pattern (Gmail, Drive); long press is hidden on Android. Avatars mark the exception, as destination badges do (D-070).
Supersedes: each profile having its own queue (03, 07); the profile dropdown in the top app bar; blocking profile switches while a download runs.

## D-081 · 2026-12-10
What: Paired devices have one of three roles, chosen by the host: Owner (everything), Guest (adds from its own accounts, controls its own jobs, sees others' jobs only as size, progress and who added them, never the host's accounts or library) and Viewer (read only). Job details show to the device that added them and to Owners, except private jobs.
Why: Approval of the design doc (2026-12-10, "all dd recs lgtm"); a roommate attaching to the phone must not browse the owner's TorBox library.
Supersedes: D-075's "every paired device is an Owner" (still true until roles are built).

## D-082 · 2026-12-10
What: Private jobs (`19-private-jobs.md`): a Guest or Owner can queue from its own account onto the host as an opaque job. By default it sends only download links it resolves itself (the key never leaves the device; a job without a fresh link waits for that device and the run moves on); optionally it lends its key for a batch, kept Keystore-protected on the host, never in its accounts, wiped when the batch ends. The host writes each file as a chunked, resumable age-encrypted blob named `Private/<name>/<name>-<UTC date>-<random>.tbx`; the adding device's TBxDM finds and unpacks blobs into its own TBxDM root, sorted.
Why: User request (2026-12-09) for privacy between people sharing an SD card, with transient credentials; approval of the design doc's recommendations (2026-12-10). A TorBox key gives full account control, so not sending it at all is the safe default; age is a small audited standard the user can also open with Termux's `age`.
Supersedes: nothing.

## D-083 · 2026-12-10
What: The private-bundle key is per person, Keystore-wrapped, and exportable as a passphrase-protected age identity for import on the person's other devices.
Why: Approval of the design doc (2026-12-10): a key locked to one device would make every blob unreadable if that device were lost or reset.
Supersedes: nothing.

## D-084 · 2026-12-10
What: Build order after sessions: the unified queue with the account switcher and markers; then Guest and Viewer roles with private jobs; then polish (outbox for adds made while detached, pulling private blobs over the session, remote History and Saved).
Why: Approval of the design doc's order (2026-12-10); accounts work is useful on its own and private jobs depend on per-job accounts and roles.
Supersedes: nothing.

## D-085 · 2026-12-10
What: Pairing adds a commitment step: the host commits to a fresh random nonce (sends its hash), the attaching device sends its own fresh nonce, the host reveals; the 6-digit code covers both fingerprints and both nonces. Protocol 2; a 0.6.0 device can't pair until updated (paired ones still attach).
Why: User choice (2026-12-10, "Fix it now"). In 0.6.0 the code depended only on the two fixed fingerprints, so an attacker who knew both could generate keys offline (about a million tries, seconds on a laptop) until the two screens' codes matched. Committing before seeing the other side's nonce removes that search, as in Bluetooth's numeric comparison and ZRTP.
Supersedes: D-075's code derived from the fingerprints alone.

## D-086 · 2026-12-10
What: Every in-app file move goes through one routine (`LibraryViewModel.moveFiles`) that moves the file, a partial file's sidecar and a finished file's saved record together; the record follows even when the move is cancelled right after the copy. The inference scan also repairs records left behind: when a file is complete at the place TBxDM resolves for it, no record points there and one of its records is missing, that record moves there. Pure helpers `SavedPaths.recordAt`, `followMove` and `stale` are covered by `SavedTest`.
Why: User report (2026-12-10): moving completed files into the sorting folders from Transfers left the Library showing the missing warning. Moves updated the file and the destination rules but not the saved record, which is keyed by place, so the Library saw the old place empty. The user expects every view to stay consistent with what the app itself did. The repair heals records already left behind on the user's devices without asking, since the app knows where it put the file.
Supersedes: nothing; completes D-063 and D-070, whose moves didn't carry saved records.

## D-087 · 2026-12-10
What: Library row line 3 says what TBxDM is doing with an item in words ("queued: 3 files · 1.1 GiB left · 42%", "saved: 5 files · 1.9 GiB (2 away)", "missing: 1 file"; a file "queued", "paused · 42%", "saved on 32 GB SD card"), each piece wrapping whole.
Why: User request (2026-12-10): glyphs (↓ ✓ !) can confuse, and with two supporting lines labels fit without truncation.
Supersedes: the ↓ / ✓ / ! text of line 3 in D-055 and D-063.

## D-088 · 2026-12-10
What: One glyph per state, one state per glyph, listed in `14-ui-conventions.md` (Glyphs). Completed reads "finished: …" and shows the offline badge; text lines say "missing" instead of "!"; the volumes check says pass/fail; the folder chooser says "(current)". A unit test fails the build if ✓, ↓ or ✗ appears in a UI string.
Why: User report (2026-12-10): ✓ meant "saved" and "finished" beside the offline badge for saved, which is confusing; the user asked for a guard against it recurring.
Supersedes: ✓ in Completed (D-059) and in the Library's line 3.

## D-089 · 2026-12-10
What: Only jobs still to download carry a queue number (1..N, no gaps). Stored order keeps them first; a job that finishes or is skipped gives up its number and the ones below move up; a new job is numbered after the last one still to download; Download again or unskip appends; Undo of a skip restores the number. Older queues are renumbered once.
Why: User report (2026-12-10): a finished transfer kept its position, so numbers had gaps and new items landed at N+1 of a list that included finished ones.
Supersedes: "Positions are numbered 1..N" over all jobs (07-queue.md).

## D-090 · 2026-12-10
What: Completed gets a Sort menu (Finished, Name; reversible) and Folders and Categories filter chips (flat or under torrent and folders; sections Shows, Movies, Audiobooks, Other with sticky, foldable headers and torrent/file/size counts). Default: flat, newest finished first. Choices are kept per profile in the meta table.
Why: User request (2026-12-10). Filter chips show their on/off state in words (Material 3), unlike a menu; "Folders" says what the view does more plainly than "tree" or "grouped". Sort follows the Library's Google Drive pattern (D-055).
Supersedes: "newest first" as Completed's only order (D-059).

## D-091 · 2026-12-10
What: The Library gets a Categories chip with the same sections over torrents. A torrent's category is its stored sorting folder, else detection; "No sorting folder" goes under Other.
Why: User request (2026-12-10) for the same clustering in the Library. Reusing auto-sorting's categories (D-066) keeps one notion of category across the app.
Supersedes: nothing.

## D-092 · 2026-12-10
What: The library refreshes automatically once per app start (process) and after an add or delete made in TBxDM, otherwise only on request. Refresh is shown in the footer (spinner, page, then "+3 new, 1 removed" for 5 s; "offline" when unreachable); the progress bar, its text and the "Library up to date"/offline snackbars go. A rejected key and other failures are still announced.
Why: User request (2026-12-10): TorBox's library changes only by the user's action, and the bar plus snackbar were too loud for a routine step. Showing it in the footer keeps it visible (never silent) without interrupting.
Supersedes: the refresh progress bar and snackbar of D-010 and 04-library-cache.md; refresh on every screen creation.

## D-079 · 2026-12-10
What: Atomic writes of small files (queue backup, sidecars) fall back to writing the file in place, then removing the temp file, when the storage refuses the rename; the refusal is logged. Plain renames use `Files.move` with ATOMIC_MOVE and REPLACE_EXISTING, whose exception carries the reason that `File.renameTo` hides. The queue backup's error snackbar shows once per session and reason, with the path and a pointer to Diagnostics.
Why: On the user's Android 11 phone (All files access on, SD writes working), every backup write failed at renaming `.tbdm-queue-<id>.json.tmp` in internal `Download/torbox`, and the snackbar repeated after each queue change (user report, 2026-12-09). The cause is not known yet (UNVERIFIED); the fallback keeps the backup current meanwhile, and the logged reason will show the cause. Writing in place gives up atomicity only in that case, and the backup has two copies (D-071).
Supersedes: nothing (refines D-039's atomic write and D-071's error reporting).

## D-078 · 2026-12-10
What: The HUD (Library and Transfers footers, onboarding, the diagnostics log and report) shows the CI run number between version and revision date: `v0.6.9 (70) · 2026-12-11`, `(local)` for a local build. About keeps the commit. SoftFog Core's `AppVersion.hud` builds the string (core 0.7.0, core D-012), so every SoftFog app shares the format; tbdm moves from core 0.5.0 to 0.7.0 for it. In both footers the HUD sits at the end in its own text and is never cut; the text before it is shortened with … when space runs out.
Why: User request (2026-12-09, approved 2026-12-10): several dev builds share one `APP_VERSION`, and the user doesn't want to open About to tell which install they're on. The run number is what the updater and apkdelta order dev builds by; the commit is only needed when tracing a build to source, which About covers. Recorded as a global workflow preference in dotfiles (W-020); the user asked for the format to live in SoftFog Core so it propagates (2026-12-10).
Supersedes: the HUD showing only `APP_VERSION` and `REVISION_DATE` (CLAUDE.md, `05-tree-ui.md`, `11-build-signing.md`), and the HUD sharing one truncated line with the footer's other text.

## D-093 · 2026-12-10
What: The downloader collects network reads in a 1 MiB buffer and writes it when full, at the end of the file and on every way out (pause, lost connection, error), instead of writing each read (about 8 KiB) as it arrives. A test switch in Diagnostics → Power turns it off for comparison.
Why: User report (2026-12-10): downloads on the Android 11 phone drained the battery much faster than the same downloads in Chrome, with hosting off. Over 1,000 writes a second at 10 MB/s, each a system call and on Android 11+ a trip through FUSE, is the most likely cost found in the code. Flushing on every exit keeps resume exact.
Supersedes: writing each read directly (spec 08-downloads.md, Files on disk).

## D-094 · 2026-12-10
What: The in-app run state changes at most 4 times a second with the screen on and every 5 s with it off; the notification is redrawn once a second with the screen on and every 15 s with it off, at once when the screen comes on. The Library tree applies the live bytes only to the downloading file and its folders instead of rebuilding the whole tree every second.
Why: Same report. Nobody sees progress with the screen off, and each notification redraw costs the system work; rebuilding the tree every second costs CPU while the Library is open.
Supersedes: fixed 4/s in-app and 1/s notification updates, and the per-second tree rebuild (D-035 progress fill stays).

## D-095 · 2026-12-10
What: Each download run keeps a power record (battery %, charge counter, temperature, CPU time, screen-on time, bytes, writes, notification and progress updates, the mode) in files/power/runs.jsonl (newest 100), logged under "Power" every 10 minutes and at the end, and shown in Diagnostics → Power with Copy all.
Why: The user asked for built-in tooling to find what drains the battery and to tell which fixes work (A/B), without adb. Charge counter and CPU time give per-GiB figures that compare runs in different modes.
Supersedes: nothing.

## D-096 · 2026-12-10
What: Battery saver, a battery icon at the top of Library and Transfers (off by default): the notification updates every 5 s with the screen on and once a minute with it off and says so, the in-app progress every 30 s with the screen off, hosting sends run state every 10 s and holds its wake lock only while a device is attached. Downloads themselves are unchanged.
Why: User request (2026-12-10) for a "set and forget" mode with an icon in the header for overnight runs; the user chose fixes, power records and the toggle together (decision card). Saying the mode in the notification keeps it never silent.

## D-097 · 2026-12-10
What: Adding and removing torrents (spec 10-torrent-management.md). **+ Add torrent** is an extended FAB on Library's TorBox tab that opens a modal bottom sheet taking magnets and info hashes (hex or base32, any mix, one per line), a `.torrent` file from the system picker, an optional name for a single item and seeding (Auto/Yes/No); items are added one by one with i/N and a result each, and what failed stays in the sheet. Magnet links, `.torrent` files and shares from other apps open the same sheet (activity `singleTask`). Remove from TorBox (info panel chip, or the selection bar for whole torrents) asks in a dialog with **Keep a copy in Archive** ticked by default: ticked, the button is **Archive and remove**; unticked, **Remove permanently** with "This can't be undone". A torrent downloading now can't be removed until paused. Queued jobs not finished leave the queue; finished ones stay in Completed. No up-front online check: offline, TorBox's failure is shown.
Why: User request and approval of the design doc "TBxDM: add, remove and archive torrents" (2026-12-10, "lgtm", including one button with a tick rather than two destructive buttons side by side). Extended FAB plus bottom sheet is the standard pattern of Android torrent and mail apps; a single destructive button with a default-safe tick avoids a misplaced tap deleting for good.
Supersedes: the add-torrent screen reached from the top app bar and the "Delete torrent" dialog of the earlier 10-torrent-management.md.

## D-098 · 2026-12-10
What: A `torrent_record` table (schema 7) keyed by torrent key keeps each torrent's first-added date (UTC): exact when added through TBxDM, else TorBox's `created_at` at first sight, never `cached_at`. The date survives removal, archive, restore and any later re-add. Library rows, Sort → Date added and the info panel use it; the info panel also shows TorBox's date for the current copy ("added again") when it differs. Records also keep the magnet (with trackers) or `.torrent` the torrent was added with, or a magnet TorBox provides.
Why: User request: knowing which of two similar torrents came first is useful, and a restore must not reset it. TorBox's `created_at` resets on every re-add and its `cached_at` is about anyone's cache, so only TBxDM can remember the user's date.
Supersedes: "Only the date added is used for sorting" meaning TorBox's `created_at` (05-tree-ui.md, D-055 era).

## D-099 · 2026-12-10
What: The Archive is the records with `archivedAt` set, each with a snapshot of its files. It is also written, pretty-printed, to `tbdm-archive-<account id>.json` in internal storage's `Download/torbox` after each change (atomic; created with the first archived torrent), and offered for import when the account's Archive is empty. This replaces the design doc's "carried in the queue backup, plus Export/Import": one readable file per account that is always current needs no manual export.
Why: The user wants a JSON file with each removed torrent's details so it can be re-added without hunting for the hash. A separate file keeps the queue backup's format unchanged and is the file the user asked for.
Supersedes: nothing.

## D-100 · 2026-12-10
What: Library gets a Material primary tab row: **TorBox** and **Archive (N)**. Archive rows mirror torrent rows (name; files and size; `added: … · archived: …`; "hash only" when no magnet or file was saved), expand to a read-only file list, sort by Archived (default, newest first), First added, Name or Size (reversible), and follow the Library filter. Restore uses Material's `unarchive` icon and asks first, then runs the add flow with the saved `.torrent`, saved magnet, or a magnet built from the hash; on success the entry leaves the Archive with its first-added date kept; on failure it stays with the reason. An archived torrent that reappears in the library by any route leaves the Archive. Delete from Archive asks first and offers Undo. The new action glyphs (+, `unarchive`, `delete`) are listed in 14-ui-conventions.md's Glyphs section (D-088).
Why: User request for an archive view mirroring the library, and approval of `unarchive` instead of ⊕ (⊕ already means Add to queue; the user asked that glyphs never mean two things).
Supersedes: nothing.

## D-101 · 2026-12-11
What: A power record reports the mode its run started with (saver and the test switches, read at the start) and flags a change during the run; it adds the network at the start (Wi-Fi, mobile data, Bluetooth, Ethernet, VPN, other) and the average speed.
Why: The first record from the phone was labelled "saver" because the mode was read at the end, after the user turned saver on mid-run. It also ran at 0.46 MB/s with the screen off against 1.4 to 1.7 MB/s in earlier runs; the phone only uses mobile data (and shares it with the tablet over Bluetooth), so network and speed are needed to tell signal from app cost. A Wi-Fi lock was considered and dropped: the phone never uses Wi-Fi.
Supersedes: reading the mode at the end of the run (D-095).

## D-102 · 2026-12-11
What: Sessions carry power: the host's info frame includes its battery saver state; new requests `power` (records as summary lines) and `saver` (on/off). The remote top bar has the host's battery icon, and remote Diagnostics a Power button listing the records with Copy all. The remote log-detail chips are labelled as setting what the host records from now on.
Why: The user reads the phone's Diagnostics from the tablet through a session and found no Power there; they also read the chips as a filter, which they are not. Full remote/local parity (same screens for both) is designed separately.
Supersedes: nothing.

## D-103 · 2026-12-11
What: The host sends its battery level (whole %) and charging state in the info frame whenever either changes, read from Android's battery broadcast while hosting; the remote session strip shows "battery N%" (", charging").
Why: User request (2026-12-11): watching the phone's battery from the tablet makes a run that drains it too quickly obvious. Sending only on change keeps Bluetooth traffic and wake-ups to a few a hour.
Supersedes: nothing.

## D-104 · 2026-12-11
What: Automatic retry (spec 08-downloads.md, Retry). Failures are temporary or permanent; temporary ones retry in place with capped exponential backoff and jitter (default 5 retries, 5 s doubling to 60 s, Retry-After honoured up to 5 min; 8 MiB or 60 s of progress resets the count), then the file becomes Retrying (new job state, one run only) and the run goes on. It switches back at once, pausing the current file cleanly, when another file makes progress or the network changes (network skips) or the file's lazy timer ends (15, 30, 60 min; default 3 rounds, then needs attention). A recovery try that fails at once while others work marks the file's own problem; two network failures in a row with no progress between hold the run in place (5 s doubling to 5 min) instead of skipping down the queue. Offline: `NetworkMonitor` on Android's default-network callback (INTERNET + VALIDATED = online; no polling); runs wait without spending retries and release the wake lock, a banner under every top bar says so, and a failed refresh runs again when the connection returns. Settings in ⋮ → Retries… (the app has no Settings screen yet).
Why: User request (2026-12-11): retry after a beat following standard practice, configurable with sensible defaults, respect queue order, lazily retry skipped files and switch back when something shows the cause is fixed, don't waste retries when it can't be, and suspend network work gracefully like browsers and chat apps. Design doc "TBxDM: automatic download retry" approved ("rest of design lgtm"); the user chose switching back at once and starting each run fresh.
Supersedes: "A failed file is skipped and listed at the end of the run" (08-downloads.md); connection errors no longer end a file's turn at once.

## D-105 · 2026-12-12
What: Diagnostics → Self-check (spec 21-self-check.md): 13 checks (version, storage access, notifications, battery and background, installing updates, write/rename/free-space test of every download folder with the D-079 fallback count, SD grants on Android 10, queue backup and archive file, leftover temp files, API key unseals offline, connection and TorBox, queue health, hosting), each with a status icon (D-106), details, and a Fix where Android allows (settings pages, folder picker, write backup, rewrite archive file, remove leftovers). Copy report (UTC Z). Remote run through request `selfCheck` (protocol 2 stays: an older host answers "unknown request"), where only fixes that need no screen apply. Co-evolution rule: every new decision adds or updates a check or says "no self-check"; each check names the decisions it covers, and a unit test fails CI when the catalog, the implementations, the spec table or the decision log disagree.
Why: User request (2026-12-10) for a doctor-style self-check to find and fix problems like permission errors without adb; approval of the revised list of 13 checks plus remote run (2026-12-12, "lgtm"), and the user's rule that the self-check must evolve alongside the app (2026-12-12). Traceability enforced by a test, rather than by memory, is what keeps the checks current.
Supersedes: nothing. Self-check: this is it.

## D-106 · 2026-12-12
What: The glyph rule welcomes glyphs where they aid scanning or save space, provided each is consistent and unambiguous (one meaning, one glyph, app-wide, registered in the table in 14-ui-conventions.md first); words where a glyph would be ambiguous. `error` (!) now means "a problem that needs you" (a missing file, a failed self-check). Self-check statuses get `check_circle`, `warning`, `error` and `info`. `GlyphRuleTest` still keeps the retired text glyphs (✓ ↓ ✗) out of UI strings until the table gives one a new single meaning.
Why: User clarification (2026-12-12): the objection behind D-088 was ambiguity (filled and open check marks both meaning save states), not glyphs as such; glyphs are welcome when their use is consistent.
Supersedes: D-088's reading that states without an existing glyph are said in words by default. Self-check: no new check (a UI rule, enforced by GlyphRuleTest).

## D-107 · 2026-12-12
What: Hosting that is on starts again after the device restarts or TBxDM is updated, without opening the app: a receiver for `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` (permission `RECEIVE_BOOT_COMPLETED`) starts `HostingService` when the hosting setting is on, and does nothing when it is off. There is no separate start-at-boot setting. `HostingService` ignores a second start, since the app's own start-up also starts it.
Why: The user asked whether hosting should survive restarts and chose "Yes, follow the setting": hosting is already opt-in, and a phone managed from the tablet should be reachable after a reboot without being touched. On Android 12+ both broadcasts are exempt from the background foreground-service start limits, and Android 15's boot-start limits don't cover `connectedDevice`. Self-check: no new check; the `hosting` check now also covers D-107 (it shows whether hosting runs after a restart).
Supersedes: "Hosting restarts when the app starts if it was on" as the only restart (D-076).

## D-108 · 2026-12-12
What: A Settings screen (spec 22-settings.md), reached from ⋮ → Settings, the last item of the overflow menu on every main view (Transfers and History get a ⋮ for it). One scrolling page of Material 3 list rows under section headers: TorBox account, Downloads (Speed limit, Retries, Sort into Shows, Movies, Audiobooks, Battery saver), Storage (Download location, Storage access, Storage volumes), Notifications (Android's own settings), Remote access, Troubleshooting (Diagnostics) and About TBxDM. Library ⋮ keeps only Speed limit (a quick action) and Settings. Settings → TorBox accounts adds **Test key** and **Replace key** (same account only; adding and removing accounts stays with D-080); the 401 banner gets **Open Settings**. Each setting has a scope, Session (the queue's device; the host's value while attached) or Device, and is declared once in `SettingsRegistry`; `SettingsSyncTest` fails when stored values, the registry, the screen, the ⋮ menus and the spec's table disagree, and CLAUDE.md states the rule. Changing session settings from an attached device (one `setting` request, supported ids in `info`, Owner only, "Change this on <host>" for permission prompts and pickers) is decided here and built in 0.6.17.
Why: User question (2026-12-12): build a Settings view instead of overloading the kebab menu, following best practice. Library ⋮ had grown to seven items, four of them set-once preferences, and there was no way to change the API key after onboarding. Android and Material place Settings at the end of the overflow menu and keep ⋮ for actions on the view. The user approved the design doc "TBxDM: Settings screen" ("lgtm"), then asked that an attached session can change the host's settings and that Settings must co-evolve with the app like Self-check; both were added and approved ("Yes, build both steps"). Remote download clients (Transmission Remote, qBittorrent's web UI, Syncthing) separate the daemon's settings from the client's own the same way.
Self-check: no self-check: Settings are checked at build time by `SettingsSyncTest`; the values they set are covered by their own features' checks (storage access among them).
Supersedes: the Library ⋮ items Retries…, Sort into Shows, Movies…, Download location…, Storage volumes, Diagnostics and About (14-ui-conventions.md), and "⋮ → Retries… (the app has no Settings screen yet)" in D-104.

## D-109 · 2026-12-12
What: Session settings from an attached device (spec 22-settings.md, Attached sessions). The remote session's ⋮ gets Settings; it lists the host's session settings under "<section> · on <host>" and this device's own under "This device". The host's `info` frame carries `settings` (remote setting id → value as text, `SettingValues`) and `storages` (each storage's `Download/torbox` with free space); request `setting` (id, value) changes one, checked against the host's registry and the values its own screen offers, logged and announced. Remote: Speed limit, Retries, Sort into Shows, Movies, Audiobooks, Battery saver, Download location (only when nothing in the host's Transfers would move, after a test write; else "change it on <host>") and Diagnostics (log detail). Not remote: Storage access and Storage volumes ("Change this on <host>"). Ids the host doesn't send say "Update TBxDM on <host>". Detached rows show the last values with "as of <time>" and can't change.
Why: Second step of D-108, approved by the user (2026-12-12, "Yes, build both steps"): attaching exists to run the host's work, so the settings that steer that work must be changeable from the attached device. Moving files on a default change asks questions only the host's screen answers today (D-069, D-071); until the session controller of the parity design exists, a remote change that would move files is refused with the reason rather than done half-way.
Self-check: none. The values are the host's own settings, already covered by their features' checks; the protocol is covered by `SettingValuesTest` and `SettingsSyncTest`.
Supersedes: "Settings is for this device only" in the first draft of the Settings design; nothing in the spec.

## D-110 · 2026-12-12
What: An attached session shows the same screens as this device (Library with Archive, Transfers Active and Completed, History, Saved, Diagnostics with Power, footer), reading a session that is either this device or a host, with a strip above the top bar naming whose data it is. Deliberate exceptions are listed in `18-sessions.md`, Parity: Android permission prompts, pairing, onboarding, the API key and updater stay on each device; opening saved files and notifications stay on the host; private jobs and roles are filtered by the host. View preferences (sort, Completed view, chips, filters) belong to the viewing device, remembered per host.
Why: User request (2026-12-11): as much parity between local and remote sessions as reasonable, like tmux, unless there is a reason not to; approved with the design doc "TBxDM: remote sessions look like local ones" (2026-12-12, "everything lgtm"). A separate remote screen had already fallen behind (no History, Saved, categories or Completed views).
Self-check: no self-check: parity is checked at build time by `SessionParityTest`; whether a host can show this view shows in the session strip ("Update TBxDM on <host>").
Supersedes: the remote session screen with its own Transfers, Library and Diagnostics (D-077, Remote session screen).

## D-111 · 2026-12-12
What: The attaching device keeps an on-disk mirror of each paired host in Room with the app's own schema. Protocol 3 adds `sub` (stream groups wanted, versions held) and `rows` (full snapshot or per-connection changes, deflated over 16 KiB). Core streams are always sent; library, history and saved only while a screen needs them and once after attaching; changes at most once a second (10 s in battery saver).
Why: The screens read Room through the view model, so a mirror with the same schema gives every derived view for free and keeps the last state readable offline. Bluetooth tethering is slow and both devices run on battery, so only open screens' data and only changes are sent.
Self-check: no self-check: a host that sends no rows is named in the session strip; sync failures are logged under "Remote".
Supersedes: the `library` and `files` requests as the remote Library's source (kept for 0.6 devices).

## D-112 · 2026-12-12
What: Drift guard for sessions: `SessionParity.kt` declares each navigation destination, public view model operation and Room table as Same, Adapted or This device only (with the reason); `SessionParityTest` fails the build on an unclassified item, an operation marked Same without a protocol operation, or a table marked Same without a stream. CLAUDE.md gets the invariant.
Why: User request (2026-12-12): features that must co-evolve with the app (Self-check, Settings, sessions) must have drift prevented from the outset; made a global workflow rule (dotfiles W-029).
Self-check: no self-check: `SessionParityTest` is the check, at build time.
Supersedes: nothing.

## D-113 · 2026-12-12
What: Build order: 0.7.0 brings the mirror, protocol 3 and every screen with the actions the protocol already had (start, pause, skip, download again, remove, move, clear completed, add to queue, refresh, speed limit, battery saver, log level); other actions show "Coming to sessions in 0.7.1". 0.7.1 moves the view model's action logic into a headless session controller that the host runs for remote requests, with structured questions, and brings the remaining actions and a host folder browser.
Why: Read parity alone gives the user History, Saved and Power from the phone; the controller split is the large structural step and is easier to review on its own.
Self-check: no self-check: a plan, nothing to check on a device.
Supersedes: nothing.

## D-114 · 2026-12-12
What: 0.7.1, the session controller. For each attached device on protocol 4 the host runs its own Library view model without a screen (headless: no launch refresh, scans or backups), for the active account. The attaching device asks its questions from its mirror with the same dialogs; the answer travels as an `act` request (a sealed `Act`), and the controller works it out again from the host's own data and storage and runs it through the same code as a tap on the host. Its messages go to that device as notices, its undo offers as `undo` frames (Undo sends `act` `undo`), and its moves, adds and Saved checks as `ctl` frames, paced like the run. New request `dirs` lists the host's storages and folders for a host folder browser, used wherever an attached session chooses a folder. Destinations, sorting folders, Move to…, the default download folder, add/remove/restore/delete archived torrents, Saved actions, Watched, auto-sorting, Retry now, Restart from zero and Rescan now work from a session. Import of the archive file and Storage volumes stay on the host (its file, its grants). Protocol 4; a host before it says to update. `SessionParityTest` also checks that every action is used by a parity entry and every entry names a real action.
Why: D-113's second step. Reusing the view model instead of a parallel copy keeps one code path for every action, so a session can't drift from the host's own behaviour, and asking from the mirror keeps the dialogs identical while the host's re-check keeps a stale mirror from doing harm.
Self-check: no self-check: an attached session's actions run the host's own code, whose checks (storage, writes, space, queue) already cover them; whether a device is attached shows under hosting (check 13).
Supersedes: D-113's "coming in 0.7.1" message.

## D-115 · 2026-12-13
What: 0.7.2. The ☰ drawer also opens by swiping right from the left edge: a drag that starts within 20 dp of the edge and turns clearly rightward, watched before the rows see it; Material's own drawer drag stays limited to closing. With gesture navigation the 200 dp band below the top bar is excluded from Back. The drawer gains Storage (Settings at its Storage section), TorBox account, Diagnostics and Updates after Remote access, and Settings last; Settings leaves the ⋮ menus (Transfers and History lose their ⋮). New Settings section Gestures (device scope): Open the menu by swiping from the edge, and Swipe actions on jobs (right Skip, left Remove, left on Completed Clear, each on or off); all default on. The navigation bar keeps Library, Transfers, History, Saved.
Why: User request (2026-12-13): many apps (MiXplorer) open a drawer by edge swipe and still swipe rows; the drawer should take pressure off the bottom bar, hold a Settings shortcut and settings-related items, and both gestures should be configurable. Edge-only hit zones are how `DrawerLayout` apps do it; D-077 had refused swipe-open only because Compose's Material drawer listens across the whole screen. Settings at the bottom of the drawer is Gmail's and Drive's pattern; ⋮ keeps to actions on the view (CLAUDE.md). Gestures are a property of the hands holding the device, so they are the viewing device's own. Design doc "TBxDM: swipe drawer and self-relaunching updates", approved as recommended (2026-12-13).
Self-check: no self-check: gesture preferences have nothing on the device that can break or be fixed; the Settings rows show their state.
Supersedes: D-077's "doesn't open by swiping"; D-108's Settings as the last ⋮ item of every main view.

## D-116 · 2026-12-13
What: 0.7.2. An attached device can update the host. The host's `info` carries `update` (offered build, the updater's state in words, busy, waiting for a tap); the session strip shows it and offers Update <host> to X, Check <host> for updates, or Cancel the update. New request `update` with text `check`, `install:<tag>` (only the build the host itself offers) or `cancel`, served without a TorBox account. The host's SoftFog Core updater runs as if started there; Android's confirmation needs a tap on the host. No protocol bump: an older host sends no `update` field and the item doesn't show.
Why: User request (2026-12-13): push an update from a remote session. On Android 10 and 11 an app can't install without the user's confirmation (`USER_ACTION_NOT_REQUIRED` is API 31+ and needs the app as installer of record), so the attached device can do everything but the final tap. Design doc approved as recommended (2026-12-13).
Self-check: the host's "Installing updates" check covers it (Install unknown apps must be allowed on the host); it runs from the attached device through remote Self-check.
Supersedes: nothing.

## D-117 · 2026-12-13
What: 0.7.3. tbdm moves to SoftFog Core 0.8.0 (softfog D-013): after an in-app update TBxDM tries to reopen itself (install result to an activity while on screen, or Display over other apps if allowed), with the "updated" notification on a high-importance channel with Open as the fallback. Self-check's "Installing updates" adds Core's one-line summary: whether it reopens by itself here and how it came back after the last update. The update card in About offers Allow Display over other apps where it would help.
Why: User request (2026-12-13): an update closes the app and it has to be reopened by hand. Design doc approved as recommended; the fix lives in Core so every SoftFog app gets it.
Self-check: "Installing updates" covers it (the reopen line above).
Supersedes: the default-importance "updated" notification as the only way back (D-056's notification behaviour).

## D-118 · 2026-12-13
What: 0.7.4, multi-account support as decided in D-080. Each profile keeps its own database; `LibraryRepository` reads all of them together, over a per-profile `AccountLibrary`. The Library, refresh, Add torrent, Delete and the Archive are the shown account's; the queue is one list whose positions are numbered across every account (each profile stores its own jobs with those numbers); Transfers, History, Saved, Watched, rules and sorting folders show every account. Writes go to the account whose library knows the torrent; TorBox torrent ids are taken to be unique across accounts (UNVERIFIED). Room schema 8 adds a nullable `account` column (profile id) to `torrent`, `queue_item` and `download_journal`, filled when the accounts are read together and stored in a session's mirror; journal ids read together carry the profile's ordinal (a new `Profile.ordinal`, never reused) in their high bits. The runner fetches each link with its job's account key and writes that account's id in the sidecar. Each account keeps its own queue backup file. Settings → TorBox accounts gains Add account (onboarding's key step; offline it can save unchecked), Remove (asks; refused while downloads run; the cache is deleted at the next start) and the marker (letter and one of 8 colours). Library's title is the account switcher. Markers show on Transfers rows and account chips under its tabs while the queue mixes accounts; on History rows while History does. Sessions: `info` carries the host's accounts (no keys) and the shown one; request `account` switches the host's Library, so the host's own switcher follows (one shared session, D-110); sync sends every account's rows marked with their profile, and the mirror's Library shows the host's shown account (meta `active_account`). No protocol bump.
Why: User request (2026-12-13, "build out multi account support") of the design approved 2026-12-10 (D-080, D-084). Keeping one database per profile leaves each account's cache, Archive and backup as they were and needs no data migration; reading them together gives the one queue and the every-account views. Switching the host's Library from a session matches the tmux-like parity the user asked for (2026-12-11); this device's own accounts in a session come with private jobs (D-082).
Self-check: Queue health (check 12) shows jobs per account and warns if a torrent id is in two accounts' libraries, the assumption this build rests on.
Supersedes: D-080's "not built yet"; the per-profile queue of 03 and 07; D-108's refusal of a key for another account (now it points to Add account).

## D-119 · 2026-12-13
What: 0.7.5, from the user's UX notes. (1) An attached session's view model is keyed by the connection, not only the host's mirror: after Disconnect and a new attach, the old view model still read the closed connection, so the strip's progress, speed and ETA froze and actions went nowhere until the app restarted. (2) The session strip names the host's version ("On Phone · v0.7.5 · Connected …"); when it differs from this device's, a second line with a warning icon in the error colour says "<host> runs vX, this device vY: update both". In battery saver it says the host's progress updates less often. Its colour becomes the secondary container, SoftFog Core's dev-channel card tone, instead of the tertiary (mustard). (3) Expand all / Collapse all: one top-bar toggle (Material `unfold_more` / `unfold_less`, showing the action it does next) on Library's tree, Completed when it shows folders or sections, and Saved. (4) The drawer ends with a version footer (the HUD) that opens About with the update card, with a dot and "<build> available" when one is offered; it replaces D-115's Updates item. (5) The account switcher has Add account above Manage accounts, opening the Add account dialog in place.
Why: User notes (2026-12-13): the strip looked frozen on a remote session and reconnecting didn't help; a version in the header with a warning tint on mismatch; the mustard strip is harsh; expand/collapse all on hierarchical views; a drawer version footer to About/updates; add an account without digging in Settings. One toggle is the dense standard (Android Studio and file managers use the unfold pair); Gmail's and Drive's account menus offer Add another account beside Manage accounts.
Self-check: no self-check: view changes; the version mismatch is shown on the strip itself, and hosting (check 13) already covers the connection.
Supersedes: D-115's Updates drawer item; the strip's tertiary colour (D-077).

## D-120 · 2026-12-13
What: 0.7.6, the Guest and Viewer roles of D-081. Each paired device has a `Role` (Owner, Guest, Viewer), stored with it in `peers.json` (devices paired earlier are Owners), chosen in the pairing dialog (Guest preselected, "Accept as <role>") and changed in Remote access → Edit, which disconnects an attached device so it reconnects under the new role. One `Roles` object holds the rules: the host checks every request and refuses with the reason; the attaching device checks the same rules first. A Viewer may only read (library, files, log, power, folders, self-check without a fix) and sees everything an Owner sees. A Guest receives only the queue, with other jobs' names replaced by "Added by <who>" and no reason or account, a redacted run (no current name or message) and redacted host details (no accounts, folders, settings, updater, log level); no library, History, Saved or meta streams and no change notices; it may send nothing yet. Only Owners get a session controller. `welcome` carries the role; a role change empties the attaching device's mirror. The strip names the role, the strip menu's speed limit and updates are Owner-only, and remote Settings show the role's view. No protocol bump: older devices simply see Owner.
Why: Coordinator-scheduled build of the approved design (D-081, D-084) at the user's request (2026-12-13, "schedule the guest/viewer role buildout"). Guest is preselected because Owner gives full control of the host's accounts and storage; a refused tap explains itself (never silent). Roles ship before Guest jobs and private jobs so they can be tried on their own; what a Guest may add and control comes with private jobs (D-082), whose storage format waits on the user's choice.
Self-check: no self-check: roles are checked on every request and shown in Remote access and the strip; nothing on the device can drift from them.
Supersedes: D-075's "every paired device is an Owner"; D-081's "not built yet" for the roles (Guest adds still to come).

## D-121 · 2026-12-13
What: 0.7.7, from the user's UX notes. (1) Add torrent: on the same line, words after a magnet that are neither a magnet nor a hash belong to it (raw spaces in `dn=`) and are joined back with `%20`; the supporting line reads "Ready: 1 magnet · skipped, not a magnet or hash: …". (2) The info pane's Watched chip acts on the selected files under its item when there are any ("Mark watched (3 selected)"), else on the whole item, like the selection bar. (3) The Library's Categories chip is on by default (absent = on). (4) Category sections run Audiobooks, Movies, Shows, Other: A to Z with the catch-all last, in the Library and Completed. (5) Saved gets the Library's filter field and help over each file's TorBox path.
Why: User notes (2026-12-13): a pasted magnet added fine while the sheet said part of it was not recognised (its name held raw spaces, so the words after the first space were taken as separate items); clearing watched didn't respect the selection (the info pane's chip acted on the whole torrent); grouping by categories should be on by default; Shows sorting before Movies looked wrong; Saved should be searchable like the Library. Alphabetical order with a trailing catch-all is the standard for user-facing groups (Android Settings, file managers' type groups).
Self-check: no self-check: parsing is covered by `TorrentInputTest`, the Saved filter by `SavedFilterTest`; the rest are view changes.
Supersedes: D-091's fixed Shows, Movies, Audiobooks, Other order and its default off.

## D-122 · 2026-12-13
What: 0.7.14, jobs from a device's own TorBox account and private jobs (D-082, D-083), in link mode. Library selection ⋮ → Queue on another device… resolves each link here and sends only links (`guestAdd`, protocol 5); Private is on by default. Room schema 9 adds `owner`, `ownerName`, `private` and `guest` (host-only JSON: link and time, the Keystore-sealed data key, blob id, name and trailer) to `queue_item`; `guest` never leaves the host. The run downloads another device's job into `Guests/<device>/…` or, private, `Private/<device>/<device>-<date>-<random>.tbx`; a link older than 2.5 h is asked from its device (`need` / `links`), else the job waits ("Waiting for <device>") and the run moves on; attaching sends fresh links for the next 5 and restarts a run that ended waiting. Private files: the first 4 MiB and last 1 MiB encrypted with AES-256-CTR as written, the middle plain; a GCM-sealed manifest in a trailer appended at the end. Keys derive from the person's bundle key per file id: a data key the host gets, a manifest key that stays with the adding device, which builds the trailer. Unpacking (Remote access → Private files) is in place through a small journal and a same-volume move (new `Backend.moveWithin`). The bundle key is Keystore-sealed and exportable with a passphrase (PBKDF2, AES-GCM). Guests may add, Start, and Skip/Download again/Remove their own jobs. The adding device shows its own jobs' real names (🔒 for private) from `sent-jobs.json`. Other devices' jobs are kept out of backups, the reconcile scan and Saved.
Why: Coordinator-scheduled build of the approved design (D-082..D-084). The user chose on 2026-12-13 (decision card) to encrypt only names and the first 4 MiB and last 1 MiB, for battery and because robust crypto isn't needed; encrypting the ends covers container headers and the MP4/MKV index, and keeping the plaintext layout lets unpacking work in place with no spare room on a full card. Splitting the manifest key from the data key keeps names from the host even while it holds the data key. age (D-082) is dropped: no library is needed for this scheme. Guests may Start so their jobs don't wait for the host's owner; Pause and reordering stay the host's.
Self-check: no self-check: a waiting job says why on its row, and unpacking reports each problem in Remote access; nothing on the device can drift from them.
Supersedes: D-082's age blobs and the "decrypt into the root, then delete the blob after asking" unpack; D-120's "a Guest may send nothing yet". Lend key until done stays decided, not built.

## D-123 · 2026-12-13
What: 0.7.9, the approved Library and Saved refinements 1 to 4 (design doc "TBxDM: Library and Saved UX refinements"). (1) Row anatomy: title, line 1 = TorBox's facts, line 2 = the status line (what TBxDM did here), right edge = only the ⊕/⊖ action. The right-side badges (`offline_pin`, `cloud_off`, the partly saved mini badge, the missing `!` button) go; line 2 carries a storage glyph per saved piece (phone for internal storage, `sd_card`, `devices`, `offline_pin` for several kinds; solid when a copy is visible, hollow when every copy is away), `!` before "missing" (its words open Relink on a file), and the Watched eye (moved from after the name). Counts say "of N". `SavedMark` and `TreeRow` carry storage kinds (`StorageKind`). (2) ⊕ is tinted primary when an item is partly queued or saved. Adding an item with nothing queued or saved is immediate with Undo; otherwise a dialog opens: new files (neither queued nor saved) by default; files saved elsewhere or missing only when chosen; files saved here never. (3) The info pane's "Saves to:", "Sorted into:" and path lines become one breadcrumb of three grouped pills with captions: storage + base folder (tap: destination dialog), sorting folder (tap: Sort into), TorBox's names. A long press on any group, or a tap on TorBox's names, shows the full path with Copy path; nothing is copied on a tap. (4) The Library's Hide saved, Hide watched and Categories chips, and Completed's Folders and Categories chips, move into a funnel (`filter_list`) menu with Show and Group sections; a dot and "N hidden by filters · Show all" while something is hidden. Sections follow their best match while filtering. A scrub handle on lists taller than three screens (Library now; Completed and Saved with refinement 6). Also from refinement 6: a watched row dims only its title (onSurfaceVariant) instead of the whole row at 60%.
Why: User notes and approval (2026-12-13, "all lgtm, apply all"; breadcrumb long-press answer agreed). Material 3 list items keep the trailing slot for one control; two kinds of meaning there (a badge that is sometimes a button) made rows hard to read. Files by Google and Drive show storage and offline state as a small icon in the supporting line. Filter menus with section titles are Gmail's and Files' pattern and save a row. Alphabetical sections with a ranked order while filtering keep fzf's best hit first. The 60% dim put small grey text near 3:1 contrast, below WCAG AA's 4.5:1.
Deviation from the doc: "Download all again" for files saved here is not offered: such a file is already at its destination, so the reconcile scan would only find it complete; the dialog says they stay as they are. Re-downloading over a good copy would need a new restart-from-zero path for no gain.
Self-check: no self-check: view changes; the status line, dialog choices, breadcrumb and section order are pure functions covered by `RowStatusTest`, `BreadcrumbTest`, `SectionsTest`, `ScrubIndexTest`, `SavedTest` and `TreeModelTest`.
Supersedes: D-055's badges in place of ⊕ and the folder add that always asks; D-063's partly saved badge and watched dimming; D-087's "never glyphs" on the status line; D-091's Categories chip and fixed order while filtering; D-090's Completed chips.

## D-124 · 2026-12-13
What: 0.7.10, refinement 5 of the approved design doc: staged changes for remote sessions. While an attached session isn't connected, a request that states an intent (queue add, remove, move, skip, clear completed, speed limit, session settings; Watched, Forget saved, Saved on…, set destination with its answers, auto-sorting, download again, place names and devices) goes to a per-host outbox (`files/outbox-<16 hex>.json`) instead of failing. Nothing is sent on reconnect by itself (user, 2026-12-13: the host may have changed meanwhile and they may want to look first): a message says the host is back with N changes waiting; the strip offers **Review** and **Send all**. The review lists the changes oldest first with a tick each and, where the fresh mirror shows it (`Drift`: queue add/remove/move/skip, Watched, settings), what changed on the host since ("1 already in Tablet's queue", "Tablet already finished them", "Now off on Tablet"); changes the host has moved past completely start unticked. **Send N** sends the ticked ones in order, **Drop unticked** throws the rest away (Undo), **Look first** opens the host's Library and keeps everything waiting. Send all sends at once only when nothing looks stale, else opens the review. The host checks each as if tapped there and a refusal is said, never retried silently. Everything else says "Needs <host> connected". Rows touched show `cloud_upload` "waiting to send"; the strip says "N changes waiting" and its menu opens the same review. Drift guard: `Staging` decides every `Op` (two sets, checked by `OutboxTest`) and every `Act` (a `when` without `else`, so a new action doesn't compile until decided). Forget deletes the outbox with the mirror.
Why: User (2026-12-13): remote session state should stay available for read-only use, and operations that need the remote should be staged for sync; design doc approved ("all lgtm, apply all"). Then: "on reconnect, confirm with user if they want to apply x staged actions" (drift on the host to review first).
Deviation from the doc: staged changes are not applied to the mirror at once. The mirror is a read-only copy of the host's own tables, and writing guesses into it would show states the host may refuse; the rows' "waiting to send" mark and the strip's count say the same without that risk.
Self-check: no self-check: the outbox is per attached session and visible in the strip; `OutboxTest` covers staging decisions, order, persistence, Drop and restore, and the drift notes.
Supersedes: D-110's "actions say Not connected to <host>" for staged requests.

## D-125 · 2026-12-13
What: 0.7.11, refinement 6 of the approved Library and Saved UX doc ("other refinements"), plus the user's note on Saved's order. The filter takes Material's search bar shape; below 600 dp, Sort and Expand all move into the funnel menu (new `MenuPick` and `MenuAction` entries), and Filter syntax help moves there on all widths. The selection bar replaces the top bar while anything is selected. Ask-type notices share one banner slot (`BannerSlot`, key rejected > restore > interrupted, "Next notice (N more)"). The details pane is a standard bottom sheet (`DetailsSheet`, `closeDetails`). Tabular figures in the theme's title, body and label styles. Completed and Saved rows keep only an action on the right (relink), with the storage glyph inline on Completed. The scrub handle also on Completed and Saved. Saved places: attached first, then cards that are out, then other devices; within each, while filtering, the place with the best match first, as the Library ranks sections (`SavedFilter.orderPlaces`, user 2026-12-13: "float attached storage to top, then sort like library").
Why: Design doc approved 2026-12-13 ("all lgtm, apply all suggestions/refinements"); Saved order asked for by the user the same day.
Deviations: an attached place stays above an away one with a better match (only it opens on this device); offered to the user to switch to pure rank. The update and offline banners stay outside the slot (status, not asks). The Saved scrub bubble has no label yet (its items are not a flat list).
Self-check: no self-check: presentation only, nothing stored or run changes. `SavedFilterTest` covers the place order; `SessionParity` declares `closeDetails` and `offerUndo` (view).

## D-126 · 2026-12-14
What: 0.7.12. (1) Views keep their place: a `rememberSaveableStateHolder` keyed by session, account and view keeps each main view's scroll position, tabs and open folders while another view or Settings is shown. (2) Reach bar: the Library's and Saved's filter bars move to the bottom, above the download strip, with Sort, Expand all and the funnel beside the filter (Sort as an icon on all widths, replacing D-125's funnel Sort by on compact screens); Completed's totals, Clear completed, Sort, Expand all and funnel move from the list's top row and the top bar into a bar above the download strip. The bars rise above the keyboard. (3) No floating action button: Add torrent is a + in the Library's top bar (TorBox tab) and an item in the drawer; links from other apps still open the Add sheet. Rule in spec 14: nothing that stays on screen floats over a list; if unavoidable, bottom padding of its height + 8 dp.
Why: User (2026-12-14): scroll position should persist across views; Expand/Collapse and Sort are out of reach on a tablet held normally (bspp, ?ad); the Add torrent floater covered the last row's ⊕; be on guard against overlays making touch targets unreachable.
Self-check: no self-check: layout only; nothing stored or run changes. `SessionParity` unchanged (no new view model operations).
Supersedes: D-125's compact top bars (Sort by / Expand all in the funnel below 600 dp); D-097's extended FAB for Add torrent.

## D-127 · 2026-12-14
What: 0.7.15, auto-sorting refinement and Copy sort diagnostics. (1) Rule 3 (Audiobook) gets a fourth sign, numbered parts: three or more audio files, at least 80% of them, whose names are the same once numbers are set aside (`Fallout ( Expeditionary Force 13) - 01.mp3` … `- 54.mp3`); templates with fewer than 4 letters or only `Track`/`CD`/`Disc` and a number don't count. `chapter` joins the name tokens. (2) The rules get ids (`show-episode`, `show-series`, `audiobook`, `movie`, `other`; `Categorizer.Rule`). `Categorizer.explain` is now the detector: it records every measurement as a check (signal, value found, holds or not) and `classify` returns its category. (3) **Copy diagnostics** in the Sort into dialog and **Copy sort diagnostics** in the sorting group's long-press menu put plain text on the clipboard: version, UTC time, torrent name, id and key, the setting, stored and detected category, every rule's checks with ✓/✗ and values, a per-extension summary and the files with their sizes in bytes (over 120 files: first 80, a count, last 20).
Why: User (2026-12-14): an audiobook of 54 mp3 files wasn't sorted. Its parts average about 10 MB, under rule 3's 30 MB average, and it has no `.m4b` or token, so it fell to Other; chaptered MP3 books commonly split into many short files, while album tracks have different titles. The user asked for an easy way to copy a library item's sort facts so the rules are refined against real data, not guesses. Building the copy from the detector's own measurements means a new rule or signal shows up in it without a second list (the co-evolution rule).
Self-check: no self-check: the detector is pure and covered by `CategorizerTest`, which also fails when a rule is never measured, the copy misses a rule, or spec 17's rule ids differ from `Categorizer.Rule`; the copy is a read-only, per-torrent action.
Supersedes: D-066's rule 3 signs (adds one sign and one token).

## D-128 · 2026-12-15
What: 0.7.16. (1) History becomes a usage chart (spec 15): a segmented button Day · Week · Month · Year (24 hourly bars, 7 daily bars from Monday, daily bars, 12 monthly bars), ‹ title › to step a period (a horizontal swipe on the chart too; stops at today's period and the oldest download's), the total in large type, bars with two dashed gridlines. Tapping a bar selects that hour, day or month (others dim; title + "Whole period ×" chip; the total adds "of <period total>"); tapping it again or the chip shows the whole period. Long press opens the bar on the finer scale (Year's month → Month, a day → Day). The log shows what the chart shows, newest first, under hour, day or month headers (only month headers fold). A download counts, whole, where it finished. Replaces D-062's period chips, per-day chart and Year › Month › Week log. (2) The ⊕ of a partly queued or saved item is Material's filled `add_circle` in the primary colour (`ic_add_circle_filled`), not the outline in another colour.
Why: User (2026-12-14/15): make History like Android's network and battery usage charts, with a selectable time scale and clickable slices that load the detail below ("lgtm" to the mock-up). The partial ⊕ (primary #A3C9FF) and plain ⊕ (onSurfaceVariant #C3C6CF) are nearly equally light in the dark theme and looked alike; a filled disc differs by shape too ("I like A"). Splitting a download's bytes over its start–finish hours (shown in the mock-up) was dropped: the journal's start can include pauses, and counting each download where it finished keeps bars, totals and log in agreement.
Self-check: no self-check: presentation only; nothing stored, run or sent changes. `HistoryModelTest` covers windows, bars, time zones, slices, grouping and stepping. `SessionParity` unchanged (History stays Same; no new view model operations); no new setting (the scale is screen state, not a preference).
Supersedes: D-062's dashboard and log grouping; D-123's tinted (outline) partial ⊕.

## D-129 · 2026-12-15
What: 0.7.16. The Library's details sheet becomes an on/off choice kept on this device (`ViewPrefs`, `prefs:view/detailsSheet`, default on): ⓘ in the top bar (`TooltipToggle`: filled tonal while on) turns it on or off. While on, it follows the tapped row and opens at peek height (path and TorBox's facts on two short lines); drag the handle up or tap the peek line to expand (at most 60% of the screen, scrolling inside), down to return to peek; down from peek or × turns Details off, with Undo. Back collapses, then hides the sheet until the next tap without changing the choice. A row tap only expands and highlights. Saved's filter help moves from ⓘ to `help_outline`, so ⓘ means details or information only (one glyph, one meaning).
Why: User (2026-12-15): the details card takes a lot of the screen; it should be a respected user choice to show or hide it, kept until they toggle it again (?bspp, ?ms; mock-up "lgtm"). Material's standard bottom sheet with a peek height is the common pattern (Maps, Files); ⓘ is Android's usual Details icon. Double tap was not used: it delays every single tap and Android lists don't use it.
Deviation from the mock-up: no separate row in Settings. Like the Library's Categories and Completed's view, it is a view preference chosen on the view itself (`SettingsRegistry.internal`), and the toggle is always in the top bar.
Self-check: no self-check: a view preference; nothing run or sent changes. `SettingsSyncTest` covers the new stored value (listed as internal). `SessionParity` unchanged (no new view model operations; the preference is this device's own, also while attached).
Supersedes: D-125's "a tap on a row opens the details sheet; swipe down or × closes it".

## D-130 · 2026-12-16
What: 0.7.17, the first of four parts of the design "TBxDM: saved, sort, filter and details UX" (https://claude.ai/artifact/4W2J3v4vNjyaJ7tjdo9Jdu). (1) Snackbars: `TbSnackbarHost` makes every snackbar swipeable either way and 4 s long; Undo only where the item leaves the screen (swipe away in Transfers, Clear completed, Remove after the dialog, Move to top, Forget, Remove place, Archive delete, staged changes); none for ⊕ / ⊖ in the Library, skip, Watched or hiding Details; queueing says nothing unless some files were already queued. (2) ⓘ moves from the top bar to the end of the Library's reach bar; under 600 dp Expand all moves into the funnel's View section to make room. (3) Version labels in the Library and Transfers footers open About, as the drawer's does (`VersionLabel`, `LocalOpenAbout`). (4) Library section headers add "saved: N · size   queued: N · size" on a second line. (5) Sort: the button shows the current order's glyph; the menu lists all six orders (`SortMenuButton`, `librarySortOptions`). (6) Sorting captions: auto, auto + lock, set, kept, off; picking the detected folder in Sort into stores it as detected (`SOURCE_AUTO`). (7) Destination: every storage's `Download/torbox` shows as ⌂ (internal storage's name left out); a folder at the default's path reads "default" whether it follows the default or was picked (`Resolved.isDefault`), also for Transfers' not-default badge; the destination dialog adds "Default folder (follows changes)" (`FOLLOW_DEFAULT`). (8) Saved, Watched and History never lose rows to Transfers or Library clears; Download again keeps the old record until the new copy finishes, which then replaces it (`AccountLibrary.recordSaved`). (9) Views keep their place more reliably: closed sections and open groups are saved with each view, and the Library scrolls back to its top row's key (`KeepScrollAnchor`).
Why: User (2026-12-16): the Undo bar covers the part of the screen being used and can't be swiped away, while ⊕ / ⊖ already undo in place; non-swipeable popups are an antipattern. Saved is a catalog ("where does this file live now?"), History tracks metrics and Transfers tracks jobs, so clearing one must never touch the others. Sort state should be clear at a glance (MiXplorer's glyphs). "your choice" was misleading. `Internal (device) › torbox` is verbose, and a hand-picked default folder should read as default. Scroll position was sometimes lost between views: closed sections and folds were plain `remember` (lost, so the list changed under the saved index) and a lazy list restores only an index. Design approved "lgtm" 2026-12-16 with the term "attached" for reachability (part 2).
Self-check: no self-check: display, wording and view state only; the one data change (a download replacing a not-found record of the same file) is the self-repair rule D-086 already covers. Drift guards instead: `SnackbarRuleTest` (no direct `SnackbarHost`, no long or indefinite snackbars), `SortGlyphTest` (one glyph per order), `CatalogIndependenceTest` (only the database layer, the Saved controller and the session mirror delete saved, watched, journal or endpoint rows), `BreadcrumbTest` updated. `SessionParity`: `setSort` is a view operation. No new settings.
Supersedes: D-054's and D-123's Undo after queueing and ⊖; D-129's ⓘ in the top bar and Undo on hiding Details; D-123's captions "detected", "your choice", "fixed since first download", "auto-sorting off" and "default folder"; D-055's three-entry sort menu with ↑ / ↓; D-063's "Download again drops the stale record".

## D-131 · 2026-12-16
What: 0.7.18, part 2 of the design "TBxDM: saved, sort, filter and details UX". (1) Saved is a catalog: "attached" is the one term for reachability ("attached", "not attached", "another device" in Saved's headers and the Where it is sheet; "(N not attached)" in Library counts), replacing "here", "away" and "not inserted". (2) A copy missing from an attached place is "not found", with `help_outline` in the tertiary colour, in the Library, Saved and Completed; red `error` stays for downloads that need the user. `RowStatus.Lead.Missing` becomes `NotFound`, with `Part.notFound`. (3) The filter menu's Show section becomes facets with Any · Only · Hide: Saved, Attached, Watched, Queued, Not found (`LibraryFacet`, `Facets`, `FacetMode`, `MenuFacet` with a segmented button), replacing Hide saved and Hide watched; Show all clears them. (4) The Library's selection ⋮ gains Move to…, reusing Transfers' dialog for the files TBxDM can move (`movableSelection`, `movableIn`; `moveSelectedJobsTo` now leaves out finished files that aren't on attached storage), saying how many of the selection move. (5) A tap on a row's saved label opens "Where it is" (`WhereItIsSheet`): places, attached or not, counts, per-copy state for a file, Relink…, Move to…, Open in Saved (filtered to the item, `openInSaved`).
Why: User (2026-12-16): after a download, the saved path is a catalog that is expected not to be reachable all the time; reachability is state, not an error to resolve, and the relevant fact is whether the storage is attached. Filters should offer inverses (show or hide), so that "attached: only" picks the files a move can act on. "Attached" chosen over "online" (means internet in an offline-first app) and "available" (clashes with TorBox's cached/available); approved with the design "lgtm" 2026-12-16, with the Where it is sheet and the tertiary ? as recommended.
Self-check: no self-check: wording, colour and view filters; no stored data or run changes. `FacetsTest` covers each facet's rule and Any / Only / Hide; `RowStatusTest` updated. `SessionParity`: `setFacet`, `clearFacets`, `movableSelection`, `movableIn`, `selectOnly`, `openInSaved`, `takeSavedQuery` are view operations; `setHideSaved` and `setHideWatched` are gone. No new settings (facets aren't stored).
Supersedes: D-063's and D-123's Hide saved / Hide watched; D-063's "here / not inserted" and the red `!` for a missing saved copy (D-088's glyph table row "Problem that needs you" keeps `error` for downloads and self-checks only).

## D-132 · 2026-12-16
What: 0.7.19, part 3 of the design "TBxDM: saved, sort, filter and details UX". (1) The details sheet's peek shows controls instead of repeating the row: the destination and sorting pills (no captions, no TorBox names; a tap opens their dialogs) and the Watched toggle (`InfoPane(compact = true)`). (2) Expanded, the chips become one toolbar of icon actions with tooltips: Watched, Expand all below, Collapse all below, Remove from TorBox…. (3) Setting a destination on a folder or torrent can bring along the folders and files inside that have their own: the dialog shows "Also bring the N … inside", ticked by default, and their rules are removed with the change (`rulesInside`, `DestAsk.inside`, `Act.SetDestination.bringInside`, defaulting to false for older peers). (4) Storage names in the destination pill are short: the size when the name has one ("32 GB SD card" → "32G"), else the first word up to 8 characters (`Breadcrumb.shortName`).
Why: User (2026-12-16): screen space is at a premium, so the compact sheet shouldn't restate the highlighted row; it should allow toggling watched and changing the save destination of the selection, and setting a path on a parent should propagate to its children; `Internal (Device) › torbox` is too verbose. Approved "lgtm" 2026-12-16.
Deviation from the design: no stored short name per endpoint (the design's optional field). A derived short name needs no schema change, backup or session-sync change; a field can come later if derived names fall short.
Self-check: no self-check: layout and one dialog choice; the rule change goes through the existing destination path and its move question. `BreadcrumbTest` covers short names. `SessionParity`: `rulesInside` reads the session's rules. No new settings.
Supersedes: D-129's peek line (path and TorBox's facts) and D-123's action chips in the details pane.

## D-133 · 2026-12-16
What: 0.7.20, part 4 of the design "TBxDM: saved, sort, filter and details UX". (1) TBxDM's own release-name parser (`ReleaseName`, memoised): title, year, season(s) and episodes, episode title, resolution, source, codec, HDR or DV, audio and channels, group, edition, file type. Written for TBxDM; parse-torrent-title and the *arr apps were only a reference for which parts matter (no code copied; the *arr parser is GPL-3). (2) Names: Clean (default) or Raw in the Library's Sort menu, a view preference (`prefs view/cleanNames`, internal). (3) Clean names go through two templates, torrent and file (`NameTemplates`), and every parsed fact the template leaves out starts line 1 before TorBox's facts; a file row leaves out what its torrent's row above already shows. (4) Settings → Name display (new Display section, Device scope, `prefs view/nameTorrent`, `nameFile`): a template builder with variable and separator chips, Torrents · Files, and a live preview on the library's own names. (5) A Quality section in the filter menu: 2160p, 1080p, 720p, HDR with Any · Only · Hide, from the nearest name that says it.
Why: User (2026-12-16) asked for denser, cleaner names like AIOStreams / the *arr apps; approved with "lgtm", adding: clean names must never hide key semantic data (season and episode, resolution, source, codec, HDR, audio, group, year), the Clean/Raw choice goes in the Sort menu (Claude's advice), and Settings gets a variable/chip template builder.
Deviation from the design: the design's "at most 3 badges" became all left-out facts on line 1, wrapping, because the user's rule forbids hiding any. The parser isn't used by auto-sort yet: its rules (D-066, D-126) stay as they are until the parser has been tried on the user's library.
Self-check: no self-check: display and a view filter only; no stored data, download or session behaviour changes. `ReleaseNameTest` covers the parser on typical names; `NameDisplayTest` checks that no fact is hidden for any of several templates and that file rows badge only what differs; `FacetsTest` covers the quality facts. Settings: `nameDisplay` added to `SettingsRegistry`, the Settings and remote Settings screens and `22-settings.md` (`SettingsSyncTest`); `view/cleanNames` listed as internal. `SessionParity`: no new view model operations.
Supersedes: nothing; line 1 (D-123) gains the left-out facts in front.

## D-134 · 2026-12-17
What: 0.7.21 fixes 0.7.20's crash on launch. `NameDisplay`'s template pattern `\{([A-Za-z]+)}` left its closing brace unescaped. The JVM's `java.util.regex`, which the unit tests run on, reads a stray `}` as a literal; Android compiles patterns with ICU, which rejects it (`PatternSyntaxException` near index 14, thrown from `NameDisplay`'s static initializer on the Library's first draw). Its braces are escaped, as are those in `render`'s empty-bracket pattern and `ReleaseName.clean`'s character class. Rule (spec 11, Tests): regex literals escape `{` and `}` unless they form a `{n}`, `{n,}` or `{n,m}` quantifier, inside character classes too, and don't use `--` in a class (a set difference in ICU) or JVM-only classes such as `\p{javaLowerCase}`. `IcuRegexRuleTest` scans every regex literal in the app's sources (`Regex(…)`, `Pattern.compile(…)`, `.matches(…)`, `.toRegex()`) and fails the build on a hit.
Why: User's logcat from the emulator, 2026-12-17: 0.7.20 crashed on launch. JVM tests can't see ICU's stricter syntax, and the project has no instrumented tests, so a source scan is the guard that runs in CI.
Self-check: no self-check: a build-time rule, enforced by `IcuRegexRuleTest`; nothing stored, run or sent changes. `SessionParity` and settings unchanged.
Supersedes: nothing.

## D-135 · 2026-12-18
What: 0.7.22 recognises hosts by key, not address. (1) `DeviceIdentity`'s trust manager no longer calls `checkValidity()`: only the pinned fingerprint decides, in both directions and in the network scan's probe. New device certificates also end before 2050: the Android 14 phone's Keystore made one valid for 30 years (to 2056) that the tablet read as "expired at 1956" (a two-digit year, so 2056 became 1956); existing certificates keep working because their dates are no longer checked. (2) When the device answering at a host entry's address has another fingerprint (`HostMatch.isElsewhere`), the client no longer fails with "identity changed: forget it and pair again"; `Sessions` opens the paired entry with that fingerprint, its address updated, or an unpaired entry at that address, which pairs (`HostMatch.redirect`). The old entry stays. An unpaired entry that reaches an already paired device is removed in favour of that device's entry, so adding a known device by address no longer duplicates it. `GuestSender`'s one-off connections don't redirect: they say another device answers there.
Why: User (2026-12-18), log: `Certificate expired at Mon Dec 10 00:15:31 CST 1956` while attaching to the Bluetooth tether gateway (always x.x.x.1), now served by the new Android 14 phone instead of the old Android 11 one; any phone that shares its internet takes that address, so identity must not depend on it ("?bspp, network mac? ?ad ... dtrt"). Fingerprints already were the id (D-075), but Add session reused the old phone's entry by address, which then refused the new phone's key, and the date check turns clock drift into "expired" or "not yet valid". MAC addresses are not an option: Android hides them from apps since Android 10 and randomises them per network. Pinning a self-signed key and ignoring its dates is the usual pattern for device pairing (as in Syncthing).
Self-check: no self-check: connection handling only; nothing stored changes shape. `HostMatchTest` covers the matching rules. `SessionParity` unchanged (no view model operations or tables). No new settings.
Supersedes: D-075's refusal of a host whose fingerprint changed ("identity changed: forget it and pair again") and its implicit certificate date check.

## D-136 · 2026-12-18
What: 0.7.23. `Discovery.connect` falls back to the default route when binding the socket to the LAN fails, not only when connecting over it fails. The bind itself raises `EPERM` while SocksDroid's VPN is on (it doesn't allow apps to bypass it), and the exception escaped outside the existing fallback, so Attach showed "binding socket to network 175 failed: EPERM". The fallback is logged ("Can't bind to the LAN for <host> …").
Why: User (2026-12-18): attaching to the phone over Bluetooth tethering fails with SocksDroid on. Their `curl` test (2026-12-16 and 2026-12-18) shows the host answers directly over bt-pan with the VPN off, and that with the VPN on the connection leaves from the VPN's address (26.26.26.1). SocksDroid has no documented LAN-bypass route, only a per-app list.
Self-check: no self-check: connection handling only; nothing stored changes shape. No unit test: `Network.socketFactory` can't run on the JVM; the fallback is a try around one call.
Supersedes: D-076's note that the LAN-bound socket falls back only when the connect fails.

## D-137 · 2026-12-18
What: 0.7.24, show folders. (1) Inside `Shows/`, each show gets one folder: a single episode goes to `Shows/<show>/Season NN/` without TorBox's torrent folder, a season pack to `Shows/<show>/<torrent folder>/`. (2) Detected with the release-name parser (D-133) from the torrent's name or its main video's (a title and a season or episode); folder name `{title} ({year})`; a new show joins a folder in use with the same title. (3) Decided with the category: detected until the first file starts, then stored (`torrent_category` gains `show`, `showFlat`, `showSource`, `showRule`; schema 10, automatic migration; old rows read "none"). (4) Collect into show… (info pane's new show group, and the Library's selection): a folder-name template of `{tokens}` from the pattern's named groups and the parser, a live list of matches, and under Advanced the regular expression, prefilled from the detected title; "Keep as a smart folder" stores it (meta `show_rules`) so new matching torrents join; Not part of a show; Automatic. (5) Settings → One folder per show (`showFolders`, Session, remote). (6) Every place that works out a file's location goes through `Resolved.file`, which leaves the torrent folder out for a single episode; `Placement` is the one resolver both repositories build. (7) Queue backup version 5 and session sync carry it; `Act.SetShows` and `Act.SetShowFolders` for attached devices. (8) Copy sort diagnostics prints the show folder and why.
Why: User (2026-12-18): episodes aren't always added as a season pack, so single episodes each got their own folder under Shows; asked whether a folder name can be taken from S#E# names (yes, and it should), and for a way to collect torrents individually or by multi-select into a "smart" show folder with an editable regex, prefilled from auto-detection, and an editable folder name using the regex's capture groups as tokens. Claude's design (plain fields first, the regex under Advanced, season folders for single episodes, packs keep their folder, nothing started moves by itself) approved "lgtm" 2026-12-18.
Deviation from the proposal: the dialog has one name field, the folder-name template, instead of a show name and a folder name; the rendered template is the show's name. The season folder name (`Season NN`) is fixed, not part of the template.
Self-check: `show-folders` (Data): the setting, show folders in use, and each smart folder's pattern compiled by the device's own regex engine with a template its groups satisfy (user patterns can't be scanned by `IcuRegexRuleTest`). `ShowFoldersTest` covers layout, detection, joining, templates, patterns and stored choices. Settings: `showFolders` in `SettingsRegistry`, Settings, remote Settings, `22-settings.md`. `SessionParity`: new view model operations declared (`setShowFolders`, `showInfo`, `collectDraft`, `torrentNameOf`, `collectPreview`, `collectIntoShow`, `chooseShow`, `forgetShowRule`, `applyShowsFromSession`); `torrent_category` stays synced, meta adds `show_folders` and `show_rules`.
Also: every breadcrumb pill gets one height (28 dp). The user noticed (2026-12-18) that internal storage's ⌂ pill, which holds only glyphs, was shorter than the text pills; a minimum height fits one line of `labelLarge`, as Material keeps chips one height.
Supersedes: D-066's layout inside `Shows/` (every torrent in its own folder) for torrents whose show folder is decided after this version.

## D-138 · 2026-12-18
What: 0.7.25. (1) A storage line in Library and Transfers, above the move and download strips: per volume the downloads use, the free space, its size, what the queue still needs, and a slim bar; tertiary under 1 GiB left, error when the queue doesn't fit; tap opens the default folder chooser, long press shows each volume in full (`computeStorageUse`, `StorageUse`, `StorageLine`). (2) Completed's per-row path becomes a location line: Short (from the storage's glyph and ⌂, no file name, one line cut in the middle), Full, or Off, chosen in Completed's filter menu (`prefs view/location`); left out in the Folders view and when the row above is in the same folder; a tap shows the full folder with Copy path. The folder comes from the resolver (`completedFolders`), no longer from the journal's destination plus the TorBox path, so moved files and single episodes in season folders (D-137) show where they are.
Why: User (2026-12-18): the app should prominently show the destination storage's free space and usage in Library and Transfers; the full path on every Transfers row takes a lot of room for little benefit at a glance ("?bspp compression … toggle"). Claude's proposal (storage line; short location line with progressive disclosure) approved "lgtm" 2026-12-18.
Deviation from the proposal: the full path opens with a tap on the location line, not a long press, because a row's long press already selects it.
Self-check: `write-test` now also covers D-138: it already measures each download folder's free space against the queue's need, the figure the storage line shows. `StorageLineTest` covers the levels, bar shares, text and short locations. Settings: `view/location` listed as internal (a view preference). `SessionParity`: `refreshStorage` Adapted (the host's free space from `info`).
Supersedes: D-090's "→ destination/path" line on Completed rows.

## D-139 · 2026-12-18
What: 0.7.26, Organize Shows… in the Library's ⋮ (`OrganizeShowsDialog`, `organizeScan`, `organize`). It finds downloaded show torrents (finished or started files) that aren't in a show folder, groups them by the show folder they would get now (smart folders, then the detected title), and after review moves the ticked ones in: each torrent's show folder is stored as the user's, the files move through the usual move (progress, Cancel, Saved records follow), and folders left empty up to the old destination are removed (`PlannedMove.tidyUpTo`, `DestAsk.tidy`, `Act.SetShows.tidy`, false from older peers). Groups open Collect into show… to rename or change the pattern; torrents with no show in the name are listed for collecting by hand.
Why: User (2026-12-18): episodes downloaded before show folders, or while opted out, need a path into show folders after the user changes their mind. Claude's proposal (offline scan, review grouped by show, move on confirm, never automatic) approved "lgtm" 2026-12-18.
Deviation from the proposal: no button on Settings → One folder per show (a switch row); the action is in the Library's ⋮ only, which the ⋮ rule allows as an action on the view. Moves are copy, check and remove as every move in TBxDM, not renames, so the review states bytes rather than promising an instant move.
Self-check: `show-folders` now covers D-139 too: it counts Shows torrents that keep their own folder and points to Organize Shows…. No new unit test: the scan reads the database and the tidy-up the file system; the decisions they rely on (`ShowFolders.detect`, `ShowChoice`) are covered by `ShowFoldersTest`. `SessionParity`: `organizeScan` read, `organize` asks `setShows`. No new settings.
Supersedes: nothing.

## D-140 · 2026-12-19
What: 0.7.27, part 1 of the paths, rows and history design. Shared row and path pieces: Active rows have Completed's anatomy (size on line 2 instead of the full TorBox path, the location line under it, deduped against the row above); Saved shows each torrent's folder line (and a file's own when it differs); `PathLineText` draws every location line. Names and paths wrap, never an ellipsis. Gauges are one `Meter` on the 16 dp keyline (the download strip's and move strip's bars moved under their text). The show pill says why it has no folder ("not detected", "show folders off", "own folder", "kept as it was"), and a pre-schema-10 "none" is decided anew while nothing of the torrent has started (`hasStarted`, `TorrentCategoryEntity.legacyNone`, in `Placement.show` and `freezeCategory`). Diagnostics log viewer: pinned local date headers, local time of day and coloured level per line, long press for the stored line with Copy line (`LogView`). Every Copy says it worked (`Copy.text`: toast on API ≤ 32, the system's own confirmation on 33+). The ☰ drawer's stats line (queue, battery, free space), read on open and ⟳. Power shows time to full (Android's estimate) or ≈ time to empty at the current run's drain. Cancellations are no longer logged as errors (`catchingFailures`: storage line, Saved inference).
Why: User's UX notes and log of 2026-12-19; design doc "TBxDM: paths, rows and history UX (Dec 19)" (https://claude.ai/artifact/L8akyJfcXeiPqjLzW8rEEG) approved "everything lgtm, proceed" 2026-12-19, with changes: wrap instead of ellipsis; Active and Completed stay separate tabs (MEGA's pattern); battery time to full or empty; a drawer stats line read on demand. The user's log showed 13 "E Storage Couldn't read storage use: … cancelled" lines from `runCatching` inside `mapLatest`.
Deviation from the doc: Completed keeps its peak speed until Transfers gets the details sheet (part 4); the drawer stats of a remote session have no queue figure (the host's `info` carries none; its Transfers has it).
Self-check: no new self-check: these are display rules and a placement fix whose inputs are already covered by `show-folders`. Unit tests: `PartOneUxTest` (show reasons, legacy rows, Saved folder line, time to empty, drawer stats), `LogViewTest`, `CopyRuleTest` (guard). `SessionParity`: no new screen, operation or table; `completedFolders` renamed `jobFolders` (a read). No new settings: the Location mode (D-138) now applies to Active too.
Supersedes: D-138's "one line, cut in the middle" for the location line.

## D-141 · 2026-12-19
What: 0.7.28, part 2 of the paths, rows and history design: per-session history. (1) Table `download_session` (`SessionEntity`, schema 11, automatic migration): one row per network session of a file (start, end, bytes on disk at start and end, seconds, peak, outcome, profile). The runner (`DownloadRunner.attempt`) writes it once bytes arrive, checkpoints it every 60 s from its 1 s watch loop and closes it with the outcome (finished, paused, offline, retry, failed, switched; "running" if the app died); a session that fetched nothing leaves no row. (2) History's bars and big total hold bytes when they were fetched: each session's bytes spread evenly over its time (`HistoryModel.usage`, `bytesIn`); a file finished before sessions existed counts its final session over its time and the rest at its finish, as before. (3) The log is one line per file (`Root`: its journal entry and the sessions before it, or an unfinished file's sessions), with time spent and averages over all sessions; a multi-session line opens to its sessions (`runs`), merged when under 2 min apart unless paused, lines under 1 MiB folded. (4) Synced as stream `session` (history group); `UnionMirror` and `MirrorDao` carry it; ids carry the profile's ordinal like the journal's.
Why: User's UX notes (2026-12-19): how is a 400 MiB file downloaded over 3 sessions stored (only the final session was, D-059), the usage chart should distribute data over time, multi-session entries should be collapsible roots with totals, and how to keep jitter from adding noise. Their log showed an episode downloaded in 4 sessions of which only the last (about 15 MiB) was recorded. Design doc approved 2026-12-19 (see D-140).
Deviation from the doc: no separate 15-minute `usage` table; the chart spreads each session's bytes over its own time, which is the same figure without a second table, sync stream or backfill (a session is one steady download, and checkpoints keep its end current). No backfill of old journal entries: they count as before.
Self-check: no self-check: the rows record what the runner already shows, and their only consumer is History's display, whose logic `HistoryModelTest` covers (session linking, spread bars, the pre-sessions remainder, unfinished files, merging and folding). `SessionParity`: table `download_session` Same (stream `session`); no new screen or operation (`sessions` is a read). No new settings.
Supersedes: D-128's "a download counts, whole, in the hour, day and month it finished" for the bars and total; D-059's journal stays as it is.

## D-142 · 2026-12-19
What: 0.7.29, part 3 of the paths, rows and history design: tidy paths. (1) `TidyPaths.plan` gives each TorBox path of a torrent its path below the destination by the rules in `17-auto-sorting.md` → Tidy paths: a single episode's inner one-file folder goes, a one-file folder anywhere goes when the file's name starts with its name, a one-season pack's folder goes into `Season NN` when it only restates what every episode's name says, subtitle folders beside videos flatten (Shows, Movies), extras folders stay, and a step that makes two files meet is skipped for that torrent. (2) `Placement.tidy` feeds it to `Resolved.tidy`, which `below` and `file` read, so downloads, moves, the storage line, Saved and the breadcrumb agree. (3) Decided per torrent with the category: `torrent_category.tidy` (schema 12, automatic migration), set by `freezeCategory` (true when nothing has started); undecided rows are tidied only while nothing has started; queue backup version 6 carries it; synced with the row. (4) Tidy existing files… (was Organize Shows…) also lists torrents already in their show folder whose paths tidying would change and stores `tidy = true` for what it moves (`ShowChoice.tidy`). (5) Names: Settings section "Tidy paths" (Sort into…, One folder per show), "smart folders" are "show rules" in the UI, and with Clean names a file row's line 3 says its name on disk.
Why: User's UX notes (2026-12-19): smart folders leave intermediate path noise, apply parsimony; their log (Dec 18) showed single episodes keeping an inner folder named like the file after show folders. Design doc approved 2026-12-19 (see D-140).
Deviation from the doc: a kept pack folder sits directly in the show folder, not inside `Season NN` (the doc's example kept today's path for `ATLA S02 (2022, 720p)`; both a season folder and a pack folder would say the season twice). The breadcrumb shows a folder node's TorBox names rather than dimmed "tidied" pieces; only file nodes show their tidied path. Tidy existing files… covers Shows only; a one-file movie downloaded before stays in its folder. No setting to turn tidy paths off: the doc made it the one rule for paths.
Self-check: `show-folders` now covers D-142 too: how many torrents are tidied and how many keep TorBox's folders. `TidyPathsTest` covers the rules (the log's episode, kept and dropped pack folders, multi-season packs, one-file movies, extras, collisions). Settings: `autoSort` and `showFolders` move to section Tidy paths (`SettingsRegistry`, Settings, `22-settings.md`). `SessionParity`: no new screen, operation or table (`torrent_category` stays synced; `showInfo` gains `tidy`).
Supersedes: D-137's "a season pack keeps its torrent folder inside the show folder" when the pack folder only restates; D-139's name Organize Shows….

## D-143 · 2026-12-19
What: 0.7.30, part 4 of the paths, rows and history design. (1) Smart rename (`SmartRename.suggest`, rules in `17-auto-sorting.md` → Smart rename): an episode whose name lacks show, season or episode gets `{title} S{season}E{episode} {facts}-{group}`, keeping every release fact, and its subtitles, .nfo and pictures follow by stem or number. Stored per file in `file_name` (`FileNameEntity`, schema 13, automatic migration; a path "" row holds the torrent's decision, so it is asked once), read by `Placement` (`Resolved.renamed`) before Tidy paths, which then drops a pack folder whose facts moved into the names. Setting `smartRename` (Ask · Always · Never, Tidy paths section, meta `smart_rename`): Ask reviews old → new after a queue add on this device (`RenameDialog`: Rename N, Keep names, Not now); Always stores them at once and says so, and on a host also at `freezeCategory` for what attached devices queued. Only files not started are renamed. Queue backup version 7 carries the names; stream `name` syncs them. (2) Saved details sheet (`SavedDetailsSheet`) from a tap on a file row: Open (`ACTION_VIEW`), Open with… (`createChooser`), Share, Relink…, Forget; Share in the selection bar for several. `OpenFile` hands content:// URIs with a read grant: the app's FileProvider (`${applicationId}.files`, `root-path`) for plain paths, the SAF tree's document for cards written through SAF on API 29.
Why: User's UX notes (2026-12-19): prompt a smart rename showing old vs new where the path holds semantics (`../torbox/ATLA S02 (2022, 720p){/srt/1.srt,/1.mp4}` → `1.mp4 -> ATLA S02E01.mp4`, matching srt); Saved has no way to open a file ("open with" modal, intent?, or a details sheet). Design doc approved 2026-12-19 with Claude's picks: keep release facts in the name (`ATLA S02E01 720p.mp4`), a tap in Saved shows a details sheet with Open.
Deviation from the doc: the review comes right after the queue add rather than inside the queue confirmation (most adds have no confirmation); the details sheet in Library before queueing has no rename chip; Tidy existing files… doesn't rename files already on disk; the Saved sheet has no Move to… (moves follow Transfers' jobs: Library → Where it is → Move to…); Transfers gets no details sheet, so Completed keeps its peak speed on the row. Smart rename isn't a remote setting: it is set on the device that downloads.
Self-check: `show-folders` now covers D-143 too: the smart rename setting and how many files it renamed. No self-check for Open: it depends on other apps; failures say so on the spot. `SmartRenameTest` covers the user's example (names, subtitles with and without a language tag, the pack folder then tidied into Season 02), names left alone, unsure rows, collisions and bare numbers. Settings: `smartRename` in `SettingsRegistry`, Settings, `22-settings.md` (not remote). `SessionParity`: table `file_name` Same (stream `name`); `setSmartRename`, `applyRenames`, `keepNames`, `dismissRename` This device only (the review follows a queue add made here; an attached device's adds are renamed by the host's Always).
Supersedes: Saved's tap on a file not found opening Relink directly (D-131): it opens the details sheet, which has Relink….

## D-144 · 2026-12-19
What: 0.7.31, downloads start only when the user started them. The update's resume flag (D-060, D-061) also stores the build that paused (`APP_VERSION/run/commit`, `ResumeRule`); on the next real start the run resumes only if a different build is running, otherwise the flag is cleared with a log line and nothing starts (an install that failed without calling `installAbandoned` used to leave the flag set, so any later start resumed downloads). `RunState.ended` marks a run that ran to its end in this process; the host restarts a run for jobs waiting on another device (D-122) only then, so after an app restart (update, crash, reboot) a device attaching no longer starts downloads. Installs by apd or adb kill the app without the busy hook, so their downloads stay stopped until Start. tbdm's CLAUDE.md, README, `11-build-signing.md` and the release notes say `apd upgrade tbdm` instead of `apkdelta tbdm`.
Why: User (2026-12-19): on app restart, transfers start or restart only if they were running before and the update process paused them; never start transfers the user didn't initiate. apd replaced the `apkdelta` command (apd 0.9.0 on apkdelta `main`).
Self-check: no self-check: the rule acts once per start and writes its outcome to Diagnostics (filter "Update"); nothing on the device can drift from it. `ResumeRuleTest` covers the build comparison.
Supersedes: nothing (refines D-060, D-061 and D-122's restart on attach).

## D-145 · 2026-12-19
What: 0.7.32. Each storage place (endpoint) header in Saved collapses: a chevron at the left (the torrent rows' glyphs), a tap anywhere on the header folds it with its torrents and files, its divider stays. Open at first; the fold is kept like the torrents' (`rememberSavedFolds`, key `p:<id>`). Rename / Remove… moved from the header's tap to a ⋮ (Place options) at its right, so a tap does one predictable thing. The header's counts stay visible when folded. Expand all / Collapse all still act on torrents only. A fold persists while filtering, so a folded place hides its matches until opened; its header still shows its match counts.
Why: User's request 2026-12-19: each root storage header in Saved should be collapsible, with any UI changes (a toggle) that follow. Best practice used: one affordance for one action (chevron + whole-row tap, as in the rows below), the secondary actions behind a labelled ⋮, 48 dp+ targets, "Collapse"/"Expand" as the click label for screen readers.
Self-check: no self-check: pure display state. No test: the fold is a map lookup in Compose, the same mechanism as the torrent folds. `SessionParity`: no new screen or table; remote Saved shares the view.
Supersedes: D-063's "a tap on a place header opens Rename / Remove…".

## D-146 · 2026-12-19
What: 0.7.33, seamless updates. (1) `BootReceiver` calls `resumeAfterUpdate` on `MY_PACKAGE_REPLACED`, so the run an update paused resumes as soon as the new version is installed (same rules as D-144: only the update's own pause, only on a different build); the app's first start stays the fallback. (2) SoftFog Core 0.9.0 (submodule): silent installs through Shizuku (core D-014; the switch is on About's update card, where updates live, so no Settings row) and `PrepareUpdateReceiver` (core D-015), which apd calls before an adb install so this busy hook pauses the run, and after a failed one so it resumes. (3) The footer line with the version (`FooterLine`, tap opens About) on Saved and History too, so all four core views end the same way.
Why: User (2026-12-19): updating, particularly silently, should be seamless: if a file is downloading when an update comes along, TBxDM applies it, restarts and continues what was downloading; approved the recommendations (resume on replace, Shizuku in SoftFog Core, apd improvement) and the version footer on all core views.
Self-check: `install-updates` gains a line: silent install with Shizuku on or off and Shizuku's state. The resume itself has no self-check (D-144's reason: it acts once per update and logs its outcome under "Update").
Supersedes: D-060's resume "on the new version's first start" as the only trigger.

## D-147 · 2026-12-19
What: 0.7.34. Saved follows the Library's Names: Clean · Raw (D-133): torrent rows show the clean name with the left-out facts starting line 1, file rows their clean name badging only what the torrent row doesn't show, through the same templates (`SavedNames`). A file row whose name on disk differs from the name shown (clean name, or a smart rename, D-143) adds "saved: <name on disk>", so the row never hides the real file. Places stay the root sections, and folder lines keep showing each record's real path (D-140): Saved doesn't rewrite paths to what a tidy would make. The toggle stays in the Library's Sort menu (one view preference); the filter still matches TorBox paths.
Why: User (2026-12-19) asked whether Saved should apply the Library's smart/tidy names and paths per endpoint, keeping endpoints as the root sections; approved the advice: same Clean · Raw names, real folders under each endpoint so the user sees what a tidy would move, smart rename stays a queue-time step.
Self-check: no self-check: display only; no stored data, download or session behaviour changes. `SavedNamesTest` covers clean and raw names, badges relative to the torrent, and the name-on-disk line (clean names, smart renames). Settings: no new setting; `SettingsRegistry.internal`'s note for `view/cleanNames` says Saved follows it. `SessionParity`: no new screen, operation or table (Saved is already declared; the names are this device's view preference, as in the Library).
Supersedes: nothing (extends D-133 to Saved).

## D-148 · 2026-12-24
What: `android.yml` gets a `patches` job that adds bsdiff update patches from the 9 older dev builds to each new dev release, through koedx/apkdelta's reusable workflow; the job never has the signing key. The APK size report compares with the previous release's APK instead of its first asset, which is the R8 mapping (69 MB).
Why: Approved by the user (lgtm, 2026-12-24). A patch is 0.65 MB from the previous build and 1.0 MB from the oldest kept, where the range delta is 5.2 MB and the APK 5.4 MB (run 219).
Self-check: no self-check: CI only, the app is unchanged. The in-app updater ignores the patches, because their names don't match `tbdm-*.apk`.
Supersedes: nothing.
