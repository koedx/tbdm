# tbdm (TBxDM) — spec index

Spec version: 0.2.0 · Revision date: 2026-12-01

The app tracks `APP_VERSION` (semantic) and `REVISION_DATE` (ISO date) as two separate constants and shows both together in the HUD. The line above is the spec's own version, not the app's.

Each topic file states the **current design only** and is edited in place. History lives in `decisions.md` (append-only). Anything not yet confirmed is marked UNVERIFIED where stated and listed in `status.md`.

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
| `09-storage.md` | Storage access and destination folder |
| `10-torrent-management.md` | Adding and deleting torrents |
| `11-build-signing.md` | Toolchain, CI, signing, permissions, versioning |
| `decisions.md` | Append-only dated decision log |
| `status.md` | UNVERIFIED claims and open questions |

## Phases
- v0.1 (built, app v0.0.1 to v0.0.5): API client, Room cache, onboarding and key storage, tree browsing (offline from cache), lazy refresh, HUD with version. CI builds and signs.
- v0.2: filter (fzf port with tests against real fzf rankings), marking, queue screen.
- v0.3: download engine, resume, sidecars, interrupted-download scan, preflight, progress fill in the tree.
- v0.4: add torrent screen, delete torrent, account profiles.
- v0.5: polish.
