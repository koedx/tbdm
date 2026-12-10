# Library cache

## Storage
- Room database, one per profile, so switching profiles never mixes libraries.
- Tables: `torrent` (with `created_at` = added to this account, and `cached_at` = first cached by TorBox), `file` (relative path, indexed; key = torrent id + file id, since file ids restart at 0 per torrent), `queue_item` (torrent id, file id, position 1..N, plus path and size so a vanished file can still be shown), `meta` (last refresh UTC).
- A file is marked exactly when it is in `queue_item`; there is no separate mark table.
- Schema 3 (0.4.0) adds to `queue_item` the job state, its reason, bytes on disk and the time of the last change, and a `destination_rule` table (torrent id, relative path of a folder or file or empty for the torrent, destination path). Migration 2 → 3 is automatic.
- Schema 7 (0.6.7) adds `torrent_record` (D-097): per torrent key (info hash, else `id:<torrent id>`) the name, size, file count, first added (UTC) and how it is known (`tbdm` or `torbox`), the magnet or `.torrent` it was added with, TorBox's last id and `cached_at`, and for archived torrents `archivedAt` (UTC), a JSON snapshot of the files and the last restore error (`10-torrent-management.md`). Each refresh creates records for torrents seen for the first time and updates known ones; unchanged ones are not rewritten. Migration 6 → 7 is automatic.
- Schema JSON is committed under `app/schemas/`. Each new version adds an automatic migration, so an update never wipes the cache or the queue.
- The UI observes Room through Kotlin Flow, so screens update when rows change.
- API JSON is parsed with kotlinx.serialization.

## On launch
- The tree is drawn from the cache immediately; launch never waits for the network.
- If online, a refresh starts in the background. A thin progress bar under the top app bar shows "Refreshing library…".
- When the refresh ends, the bar disappears. A snackbar says what changed ("3 new torrents, 1 removed") or "Library up to date". If the refresh fails, the snackbar says why ("Offline, showing cache from 2026-11-27T05:10Z").
- A manual refresh action (pull to refresh, plus a toolbar button) forces `bypass_cache`.

## Refresh rules
- A refresh replaces the profile's library rows in one transaction, after every page has arrived. A half-finished refresh changes nothing.
- Marks and queue items survive a refresh by file id. Queue items whose file disappeared are flagged "no longer on TorBox" and kept until the user removes them. They are never dropped silently.
