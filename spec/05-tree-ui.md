# Tree UI

## Rows (D-055)
- Left: the expand state of a folder or torrent, Material's `chevron_right` (collapsed) or `expand_more` (expanded), always shown; files leave the same space so names line up (D-057). Then the queue slot: `#3`, the queue number of the file (or of the first file below a folder that is still to download; finished and skipped jobs have no number, D-089); tapping it opens the reorder dialog (Move to top, Move to bottom, position; a folder's queued files move together).
- Line 1 ends with the Watched eye (`visibility`) when the file, or every file below, is watched (an outlined eye when some are); watched rows are dimmed (`16-saved.md`).
- Each row is a list item: the name is its headline, lines 2 and 3 its supporting text.
- Line 2: TorBox's facts, `12 files · added: Dec 3 · cached: Nov 30 · 4.2 GiB`; a date shows its year only when it isn't the current year. Line 3, only when something applies, says what TBxDM is doing with it in words, never glyphs (D-087): `queued: 3 files · 1.1 GiB left · 42%`, `saved: 5 files · 1.9 GiB (2 away)`, `missing: 1 file` (in the error colour). Each piece wraps to the next line whole, never cut. A file reads `queued`, `queued · 42%`, `paused · 42%` (likewise downloading, skipped, needs attention), `saved`, `saved on 32 GB SD card` or `missing on 32 GB SD card`.
- The row keeps 12 dp from both screen edges, so the expand arrow and ⊕/⊖ stay clear of the back gesture (D-060).
- Right, 12 dp from the screen edge (clear of the back gesture, D-060): ⊕ adds to the queue, ⊖ removes (quarter turn + crossfade). A file is added at once; its removal offers Undo, except a partly downloaded file (or the one downloading now), which asks first (D-057). Settings → Gestures turns each swipe off (D-115). A folder or torrent always asks first (counts, size, files already queued keep their places; removal names partly downloaded files). When every file below is saved (here or away, `16-saved.md`), the offline badge (`offline_pin`) replaces the button, with a small `cloud_off` mark when some copies are away; a small outlined badge marks a partly saved folder. A file whose saved copy is missing shows `!` instead, which opens Relink. Line 3 adds `(2 away)` and `missing: 1 file` to folders, and `saved on 32 GB SD card` or `missing on …` to files.
- The background fill shows only while something is partly downloaded; at 100% it goes and the badge shows, so a fill never looks like a selection.
- No checkboxes. Long press starts selecting (or toggles a row); while anything is selected, a tap toggles a row, and Back or × clears. Selected rows are tinted (partly selected folders lighter).
- Every torrent is a root row. Line 1: checkbox, expand arrow, name. Long names wrap, aligned under the name, and are never cut off. Line 2 (secondary colour): files · date added · total size.
- Sub-folders before files, numeric-aware natural sort (1 < 02 < 2 < 10).
- **Categories** filter chip (D-091), beside Hide saved and Hide watched: the roots split into sections Audiobooks, Movies, Shows, Other: A to Z, with Other last as the catch-all (D-120, was Shows first), empty ones hidden. A torrent's category is its sorting folder (`17-auto-sorting.md`) when one is stored, else what the rules detect from its files; "No sorting folder" goes under Other. Each section has a sticky header (pinned while its section scrolls) with `›`/`⌄` and counts, `Shows · 12 torrents · 340 files · 1.2 TiB`; tapping it folds or opens the section. Sort applies inside each section; while filtering, sections stay, rows keep the ranked order and counts cover what is shown. The chip's state is kept per profile and is on until the user turns it off (D-120).
- Roots sort by Name, Date added or Size from the Sort icon's menu (Google Drive's pattern): the active field shows ↑ or ↓; tapping it again reverses it; another field starts in its natural direction (A–Z, newest, largest). Ties sort by name.
- Expand or collapse a node; expand everything below a node. The top bar's Expand all / Collapse all toggle (D-119, Material `unfold_more` / `unfold_less`, after Sort) opens every torrent and folder of the tree as shown, or closes them all; it offers Collapse all while anything is open.
- The whole row is the touch target (at least 48 dp tall). Tapping the row focuses and expands it. Tapping the checkbox, or long-pressing the row, selects or deselects it.

## Times
- Every time or date the UI shows (date added, last refresh, last update check, queue backup time, rate-limit reset) is in the device's time zone and locale (D-045). Stored values stay UTC.

## Selection (D-052)
- Select first, then act. Checkboxes change only a working selection kept in memory; nothing is queued, removed or changed by selecting.
- Tri-state checkboxes: all files below selected, some, none. A folder's checkbox selects every file below it, or deselects them all when all are selected; sub-folders and files can then be changed one by one.
- Selecting while filtered affects only the visible files. The selection survives scrolling, collapsing and changing the filter.
- While anything is selected, a command bar sits above the download strip: × (clear), "N selected · size", Select all (shown), ⋮ (Invert shown, Skip, Clear selection), and the labelled actions **Add to queue** and **Remove from queue**.
- Add to queue appends the selected files not yet queued, in tree order, then clears the selection; the message says how many were added and already queued and offers Undo.
- Remove from queue asks once with counts (D-033), then removes them; the message offers Undo, which puts the jobs back, with their states, at the end of the queue.
- Skip marks the selected unfinished jobs Skipped (Undo restores their states).

## Download progress in the tree
- A download strip sits above the footer whenever files are queued or a run is active: one line of state ("File i/N · name", "% · speed · time left", or "Paused · N left"), a progress bar while a file downloads, and one button (Start, Pause or Resume). Tapping its text opens the queue screen.
- While a file downloads, its row's background fills from the left in proportion to the bytes done, behind the text. The fill is a light tint of the primary colour, so text contrast stays readable.
- A folder or torrent row shows the progress of its queued files: bytes on disk ÷ total size of its queued files (files not queued don't count), as a lighter fill and as text (D-035). Values come from the database, so scrolling never touches the disk.
- Each file row shows its job state: queued, % on disk, completed, paused, skipped or needs attention.
- The percentage is also shown as text on line 2 and exposed to accessibility services, so progress never depends on colour alone.

## Transfers (D-036, D-053, D-059)
- The Transfers view (navigation bar, D-055) has two tabs, **Active (N)** and **Completed (N)** (Material tabs: two sets of the same kind). Selection belongs to one tab: switching tabs clears it, so an action never reaches the other tab's jobs. A Select all icon in the top bar selects every job in the open tab.
- **Active:** jobs still to download in queue order, numbered, with the same progress fill as the library (bytes on disk behind the text, live for the current file), then skipped jobs under "Skipped (N)". No checkboxes: a long press selects, then a tap toggles; without a selection a tap opens "Move or remove" (position field). Each job to download has a drag handle (≡): drag to reorder; the queue is written once, on release. Problems of the last run are listed at the top.
- Active command bar (while jobs are selected): × clear, "N job(s) selected", **Move to top** (keeps their order; Undo restores positions), **Remove from queue** (asks once; Undo), ⋮ Skip, Download again (unskip), Clear selection.
- Swipe a job right to Skip it (Download again when skipped), left to remove it at once; the message offers Undo. A partly downloaded job (or the one downloading now) asks first instead (D-057). Settings → Gestures turns each swipe off (D-115). The background under the row names the action.
- **Completed:** finished jobs. Each shows name, size, then `finished: Dec 7, 3:12 AM · 4 min · avg 2.1 MiB/s · peak 3.4 MiB/s` from the download journal (`08-downloads.md`), and `→` the folder it was saved in. A file that was paused and resumed adds "resumed (last session 1.2 GiB)": the speeds cover the last session only. A file found complete on disk (no download) reads "found complete on disk". A saved file shows the offline badge on the right, a missing one `!` (Relink), as in the Library (D-088).
- **Completed views** (D-090), kept per profile; default: flat, newest finished first, no sections.
  - **Sort** icon in the top bar while Completed is open (the Library's pattern): Finished (newest first) or Name (A–Z); the active field shows ↑ or ↓ and tapping it again reverses it. Ties sort by name.
  - **Folders** filter chip: files sit under their torrent and sub-folders, with `›`/`⌄`, sub-folders before files. A folder line shows `4 file(s) · 9.1 GiB · finished: Dec 7, 3:12 AM` (its newest file); folders sort by that time or by name, and the same order applies inside them. Tapping a folder folds it.
  - **Categories** filter chip: sections Audiobooks, Movies, Shows, Other (as in the Library), each with a sticky header `Movies · 3 torrents · 7 files · 41 GiB`; tapping it folds the section. Works with Folders on or off. A summary row shows the count and total size with **Clear completed**; swipe left clears one; the command bar offers **Clear from Transfers**. Clearing removes jobs from Transfers at once with Undo (no dialog: nothing is lost); files stay on disk and the journal keeps them for History.
- The selection is shared by both views: files selected in the Library are selected jobs in the Queue, and the reverse.
- The selection command bar (above) is shared by both views; the Queue view adds pause or resume, move to top and destination for the selected jobs.
- The info panel above it has tappable fields: Destination (where and why: "default" or "set on Season 1"; opens the picker with a scope choice: this item only, this folder and everything below, reset to inherited), Status (state, position, %, bytes), Free space at that destination against what is still needed.

## Info pane and footer
- Bottom info pane: full path of the focused node, counts and sizes, and contextual actions. For a torrent it also shows the date added to the account and, separately, the date TorBox first cached it (`cached_at`). Only the date added is used for sorting. Actions are atomic chips (an action is never split from its label when wrapping).
- The info pane has a "Saves to:" field: where this item goes and why ("default folder", "set here", "set on Season 1", "set on the torrent"). Tapping it opens the destination dialog (`09-storage.md`).
- Footer: all: N torrents · N files · total size │ queue: N files · size │ destination folder.
- The HUD shows `APP_VERSION`, the CI run and `REVISION_DATE` together: `v0.6.1 (70) · 2026-12-10`, `(local)` for a local build. It is on the Library and Transfers footers and onboarding, so the install is identifiable without opening About; About keeps the commit (D-078).

## Torrent actions
- From a torrent's info panel: **Remove from TorBox…**; from the selection bar's ⋮ for whole torrents (`10-torrent-management.md`).
- **+ Add torrent** is the extended floating action button of Library's TorBox tab (`10-torrent-management.md`). Library's tabs are **TorBox** and **Archive (N)**.
- A torrent's "added:" date is when the user first added it (D-098); the info panel shows TorBox's date for the current copy when it differs.
