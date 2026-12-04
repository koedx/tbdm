# Tree UI

## Rows
- Every torrent is a root row. Line 1: checkbox, expand arrow, name. Long names wrap, aligned under the name, and are never cut off. Line 2 (secondary colour): files · date added · total size.
- Sub-folders before files, numeric-aware natural sort (1 < 02 < 2 < 10).
- Roots sort alphabetically or newest first. The toggle reads "alpha ⇄ new (now: X)".
- Expand or collapse a node; expand everything below a node.
- The whole row is the touch target (at least 48 dp tall). Tapping the row focuses and expands it. Tapping the checkbox marks it.

## Times
- Every time or date the UI shows (date added, last refresh, last update check, queue backup time, rate-limit reset) is in the device's time zone and locale (D-045). Stored values stay UTC.

## Marking
- Tri-state checkboxes: marked, partly marked, unmarked. Marking a folder marks every file below it; sub-folders can then be unmarked.
- Marking while filtered affects only the visible files.
- Order of marking is queue order (`07-queue.md`).

## Download progress in the tree
- A download strip sits above the footer whenever files are queued or a run is active: one line of state ("File i/N · name", "% · speed · time left", or "Paused · N left"), a progress bar while a file downloads, and one button (Start, Pause or Resume). Tapping its text opens the queue screen.
- While a file downloads, its row's background fills from the left in proportion to the bytes done, behind the text. The fill is a light tint of the primary colour, so text contrast stays readable.
- A folder or torrent row shows the progress of its queued files: bytes on disk ÷ total size of its queued files (files not queued don't count), as a lighter fill and as text (D-035). Values come from the database, so scrolling never touches the disk.
- Each file row shows its job state: queued, % on disk, completed, paused, skipped or needs attention.
- The percentage is also shown as text on line 2 and exposed to accessibility services, so progress never depends on colour alone.

## Dashboard (0.4.2, D-036)
- One main screen with a segmented button: **Library | Queue**. Both use the same row style; the filter and sort stay.
- Selecting a row turns the bottom strip into a contextual command bar: queue or remove, pause or resume this item, move to top, destination, expand all. Long press opens a menu with the same actions.
- The info panel above it has tappable fields: Destination (where and why: "default" or "set on Season 1"; opens the picker with a scope choice: this item only, this folder and everything below, reset to inherited), Status (state, position, %, bytes), Free space at that destination against what is still needed.

## Info pane and footer
- Bottom info pane: full path of the focused node, counts and sizes, and contextual actions. For a torrent it also shows the date added to the account and, separately, the date TorBox first cached it (`cached_at`). Only the date added is used for sorting. Actions are atomic chips (an action is never split from its label when wrapping).
- The info pane has a "Saves to:" field: where this item goes and why ("default folder", "set here", "set on Season 1", "set on the torrent"). Tapping it opens the destination dialog (`09-storage.md`).
- Footer: all: N torrents · N files · total size │ queue: N files · size │ destination folder.
- The HUD shows `APP_VERSION` and `REVISION_DATE` together.

## Torrent actions
- From a torrent row's actions: **Delete from TorBox** (`10-torrent-management.md`).
- The top app bar has **Add torrent** (`10-torrent-management.md`) and the profile dropdown (`03-accounts-onboarding.md`).
