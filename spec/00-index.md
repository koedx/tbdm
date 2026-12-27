# tbdm (TBxDM) — spec index

Spec version: 0.5.37 · Revision date: 2026-12-26

The app tracks `APP_VERSION` (semantic) and `REVISION_DATE` (ISO date) as two separate constants and shows both together in the HUD, with the CI run number (D-078). The line above is the spec's own version, not the app's.

Each topic file states the **current design only** and is edited in place. History lives in `decisions/` (one file per decision, never edited; up to D-148 in `decisions.md`). Anything not yet confirmed is marked UNVERIFIED where stated and listed in `status.md`.

TBxDM is the Android successor to tbx (fish function + Python Textual TUI). It browses your TorBox library as a tree, filters it with ranked fuzzy search, lets you mark files or folders into a reorderable queue, and downloads them one at a time with resume.

| File | Topic |
|---|---|
| `01-target-devices.md` | Tablet and other Android versions the app must run on |
| `02-torbox-api.md` | Endpoints, fields, auth, limits (largely UNVERIFIED) |
| `03-accounts-onboarding.md` | First run, API key storage, account profiles, Settings |
| `04-library-cache.md` | Room cache, refresh on launch, offline behaviour |
| `05-tree-ui.md` | Tree rows, sorting, marking, info pane, footer, progress fill |
| `06-filter.md` | Ranked fuzzy matching (fzf port) and tree ranking |
| `07-queue.md` | Queue order, reordering, queue screen |
| `08-downloads.md` | Engine, resume, sidecars, interrupted-download scan, preflight |
| `09-storage.md` | Storage access, SD card through SAF, volumes check, destination folder |
| `10-torrent-management.md` | Adding torrents, removing them, the Archive and restore, first-added dates |
| `11-build-signing.md` | Toolchain, CI, signing, permissions, versioning |
| `12-updates.md` | In-app updater, About and changelog from softfog core: what tbdm configures |
| `13-diagnostics.md` | The app's own log, verbosity, Diagnostics screen, Start button tools |
| `15-history.md` | History view: usage chart (Day, Week, Month, Year; tap a bar, long press to drill in) and the log of what it shows |
| `16-saved.md` | Saved view: storage endpoints, saved vs visible, relink, Watched, catalog status (attached, not found), Where it is, the Library's filter facets |
| `17-auto-sorting.md` | Auto-sorting into Shows, Movies, Audiobooks and Other: setting, when a torrent's category is decided, rules, show folders, show rules and tidy paths |
| `18-sessions.md` | Sessions: hosting, pairing, attaching from another TBxDM, the ☰ drawer (edge swipe, items), the same screens for a host, sync, drift guard |
| `19-private-jobs.md` | Private jobs: link mode and lent keys, encrypted blobs, unpacking, the bundle key (decided, not built) |
| `20-power.md` | Battery use: 1 MiB writes, update pace by screen state, battery saver, per-run power records |
| `21-self-check.md` | Self-check: the checks, what each covers, fixes, remote run, the co-evolution rule |
| `22-settings.md` | Settings screen: sections and rows, setting scopes (session or device), the registry and its sync test, attached sessions |
| `14-ui-conventions.md` | Standard icon, placement and feedback patterns used on every screen |
| `decisions/` | One file per decision since 2026-12-26, `<UTC>-<slug>.md`, never edited |
| `decisions.md` | The older decisions, D-001 to D-148 (closed) |
| `status.md` | UNVERIFIED claims and open questions |

## Phases
- v0.1 (built, app v0.0.1 to v0.0.5): API client, Room cache, onboarding and key storage, tree browsing (offline from cache), lazy refresh, HUD with version. CI builds and signs.
- v0.2: filter (fzf port with tests against real fzf rankings), marking, queue screen.
- v0.3: download engine, resume, sidecars, interrupted-download scan, preflight, progress fill in the tree.
- v0.3.5: volume interface (plain files and SAF), Settings → Storage volumes check.
- v0.4.0: cache schema 3 (job state, bytes on disk, destination rules), jobs that stay until removed, reconcile scan, folder progress, queue backup.
- v0.4.1: direct SD card writes with All files access on API 30+ (D-040).
- v0.4.2: fix for the 0.4.0/0.4.1 startup crash.
- Next, in this order (version numbers are given when built): destination rules, picker, info panel fields, moving files; the Library | Queue dashboard, command bar, long press, swipe, drag, speed cap; add and delete torrents, accounts in Settings; then polish. The in-app updater (`12-updates.md`) comes first, as 0.4.3.
- v0.6.0: sessions (D-074..D-077): host this session, pair and attach from another TBxDM, Sessions drawer, remote Transfers, Library and Diagnostics. Built before the multi-account work at the user's request.
- v0.7.0: an attached session shows the same screens as this device, from a synced mirror (D-110..D-113); v0.7.1 brings the remaining actions.
- v0.7.2: ☰ opens by an edge swipe and holds Storage, TorBox account, Diagnostics, Updates and Settings; Settings → Gestures (D-115); update the host from an attached device (D-116).
- v0.7.3: SoftFog Core 0.8.0, TBxDM reopens itself after an in-app update where Android allows, with a pop-up notification otherwise (D-117).
- v0.7.4: several TorBox accounts with one queue, the account switcher and markers; Add account and Remove in Settings → TorBox accounts (D-080, D-118).
- v0.7.5: a session's screens follow a new attach (no frozen progress), host version and mismatch warning in the session strip, Expand all / Collapse all, version footer in ☰, Add account in the account switcher (D-119).
- Next, in this order (D-084): Guest and Viewer roles with private jobs (`19-private-jobs.md`); then polish (outbox for adds made while detached, pulling private blobs over the session).
