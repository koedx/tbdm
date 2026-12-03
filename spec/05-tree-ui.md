# Tree UI

## Rows
- Every torrent is a root row. Line 1: checkbox, expand arrow, name. Long names wrap, aligned under the name, and are never cut off. Line 2 (secondary colour): files · date added · total size.
- Sub-folders before files, numeric-aware natural sort (1 < 02 < 2 < 10).
- Roots sort alphabetically or newest first. The toggle reads "alpha ⇄ new (now: X)".
- Expand or collapse a node; expand everything below a node.
- The whole row is the touch target (at least 48 dp tall). Tapping the row focuses and expands it. Tapping the checkbox marks it.

## Marking
- Tri-state checkboxes: marked, partly marked, unmarked. Marking a folder marks every file below it; sub-folders can then be unmarked.
- Marking while filtered affects only the visible files.
- Order of marking is queue order (`07-queue.md`).

## Download progress in the tree
- A download strip sits above the footer whenever files are queued or a run is active: one line of state ("File i/N · name", "% · speed · time left", or "Paused · N left"), a progress bar while a file downloads, and one button (Start, Pause or Resume). Tapping its text opens the queue screen.
- While a file downloads, its row's background fills from the left in proportion to the bytes done, behind the text. The fill is a light tint of the primary colour, so text contrast stays readable.
- The folders and torrent above the current file fill to the same fraction in a lighter tint, so the file is easy to find when collapsed.
- The percentage is also shown as text on line 2 and exposed to accessibility services, so progress never depends on colour alone.

## Info pane and footer
- Bottom info pane: full path of the focused node, counts and sizes, and contextual actions. For a torrent it also shows the date added to the account and, separately, the date TorBox first cached it (`cached_at`). Only the date added is used for sorting. Actions are atomic chips (an action is never split from its label when wrapping).
- Footer: all: N torrents · N files · total size │ queue: N files · size │ destination folder.
- The HUD shows `APP_VERSION` and `REVISION_DATE` together.

## Torrent actions
- From a torrent row's actions: **Delete from TorBox** (`10-torrent-management.md`).
- The top app bar has **Add torrent** (`10-torrent-management.md`) and the profile dropdown (`03-accounts-onboarding.md`).
