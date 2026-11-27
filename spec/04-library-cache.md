# Library cache

## Storage
- Room database, one per profile, so switching profiles never mixes libraries.
- Tables: `torrent`, `file` (relative path, indexed), `mark`, `queue_item` (file id, position), `meta` (last refresh UTC, account id).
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
