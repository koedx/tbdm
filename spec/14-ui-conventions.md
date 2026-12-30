# UI conventions

Standard Material 3 patterns ("bspp": best practice, standard patterns) for icons and placement, applied the same way on every screen (D-051). A screen breaks one only for a reason recorded in `decisions/`.

- Top app bar: back arrow (←) at the top left of sub-screens; actions as icons at the top right; the overflow menu (⋮) always last.
- A bottom navigation bar switches the four main views: Library, Transfers (N pending), History, Saved. Back from another view returns to Library. The mini-player (download strip: name, %, speed, time left, Pause/Resume) sits above it in Library and Transfers.
- Library actions, left to right: Sort (menu with direction) (menu, current option ticked), Refresh (a spinner while it runs), ⋮ (Speed limit).
- **Settings** is the last item of the ☰ drawer (`22-settings.md`, `18-sessions.md`, D-115), as in Gmail and Drive; Transfers and History have no ⋮. An ⋮ menu holds actions on the current view; a setting appears there only as a registered quick action (Speed limit).
- Icons are Material icons (vector drawables in `res/drawable`, Apache 2.0). Every icon button has a content description and shows its label as a tooltip on long press.
- Touch targets are at least 48 dp. Every tappable element shows Material's ripple (state layer) when pressed; actions that take time also change visibly ("Checking…", a spinner, a progress bar).
- Long press on a list row starts selection; while selecting, a tap toggles a row. Every long-press action is also reachable without a long press, except the Start button's tools menu (`13-diagnostics.md`).
- Verbs that change data (Add to queue, Remove from queue) are labelled buttons, not icons alone.
- Search and filter fields: search icon at the start; clear (×) and help (`help_outline`, D-129) at the end.
- Short help, option lists and forms (Add torrent) open in a bottom sheet; questions that need an answer open a dialog. A screen's creating action goes in its top bar and the drawer, never a floating button over a list (D-126; Library: + Add torrent).
- Times shown are in the device's time zone and locale (D-045).

## Glyphs (D-088, D-106)
Glyphs are welcome where they make a screen quicker to scan or save space (glanceability, information density), as long as each is consistent and unambiguous: a glyph means one thing everywhere, and a thing has one glyph everywhere. A new glyph, or a new use of one, goes into this table first. Words are used where a glyph would be ambiguous or where no glyph fits ("queued", "finished: Dec 7"). Icons carry their word as the accessibility label. The text glyphs whose download-state meanings were retired (✓ saved or finished, ↓ queued, ✗ failed) are kept out of UI strings by `GlyphRuleTest` until the table gives them a new, single meaning.

| Meaning | Glyph | Where |
|---|---|---|
| Saved on internal storage | phone (`ic_phone`), solid, tertiary | Library line 2, Saved, breadcrumb (D-123) |
| Saved on an SD card that is attached / not attached | `sd_card`, solid tertiary / hollow muted | Library line 2, Saved, breadcrumb (D-123) |
| Saved on another device | `devices`, muted | Library line 2, Saved (D-123) |
| Saved on several kinds of place (visible / all away) | `offline_pin`, solid / outlined | Library line 2 (D-123) |
| Saved, in rows not yet on the new anatomy | `offline_pin` badge, small `cloud_off` when away | Completed, Saved records (until 0.7.11) |
| Problem that needs you: a download that needs attention, a partial file not found, a failed self-check | `error` (!), error colour | Library, Transfers, Self-check |
| A saved copy not found on attached storage (the catalog's status, not an error) | `help_outline` (?), tertiary | Library line 2, Completed, Saved, Where it is (D-131) |
| Self-check passed | `check_circle`, primary | Self-check |
| Self-check: worth a look | `warning`, tertiary | Self-check |
| Information only | `info`, muted | Self-check |
| A change waiting for a session's host | `cloud_upload`, muted, before "waiting to send" | Library line 2, session strip (D-124) |
| Watched / partly watched | `visibility` / outlined, before "watched" on line 2 | Library (D-123) |
| Queued, finished, paused, skipped | none: words | everywhere |
| A storage's TBxDM folder, `Download/torbox` (a default location) | `home` (⌂) in the destination pill | breadcrumb (D-130) |
| Sorting folder fixed at the first download | `lock`, small, after the caption "auto" | breadcrumb (D-130) |
| Sort order (the current one on the Sort button, each order in its menu) | `AZ`, `ZA`, `update` (newest), `history` (oldest), `sort` (largest), `sort` mirrored (smallest) | Library reach bar (D-130) |

Partly saved is no longer a glyph: it reads as the filled ⊕ (D-128) and line 2's "of N" counts (D-123). Actions are not states: ⊕/⊖ (add to and remove from the queue; ⊕ as a filled primary disc when partly queued or saved, D-128), `filter_list` (the filter menu, D-123), the filter chip's check, sort arrows, + (Add torrent), `unarchive` (Restore from the Archive, D-100; never ⊕, which is Add to queue), `content_copy` (Copy magnet link or hash), `delete` (the Remove from TorBox dialog's icon).

## Filter menu and scrub handle (D-123)
- Filter options live in a funnel (`filter_list`) menu at the end of a view's filter field or summary row, not in a chip row: checkable items under section titles, **Show** for filters that hide things and **Group** for layout (by category, by folder). The menu stays open while items change. While a Show item hides something, the funnel carries a dot and the view says "N hidden by filters · Show all". Library and Completed use it.
- Long lists (taller than three screens) get the scrub handle (`05-tree-ui.md`): Library, Completed (bubble: the section) and Saved (no bubble).

## Screen chrome (D-125)
- **Filter as a search bar**: the view's fzf field takes Material's search bar shape (filled, fully rounded, no outline). Its end holds Clear (while typing), Sort, Expand all / Collapse all and the funnel menu; the funnel's **View** section ends with **Filter syntax help** (the Library; Saved keeps the help icon).
- **Reach bar (D-126, supersedes D-125's compact top bars)**: controls used while browsing sit at the bottom, in thumb reach on a tablet held in both hands (Material's large-screen guidance; why phone browsers moved the address bar down). Library and Saved: the filter bar above the download strip. Completed: a bar with the totals, Clear completed, Sort, Expand all and the funnel. The bar rides up above the keyboard (`imePadding`). The top bar keeps what is rarely touched: drawer, account, battery saver, Add torrent, refresh, ⋮.
- **Snackbars (D-130)**: every snackbar is short (4 s) and can be swiped away either way (`TbSnackbarHost`; `SnackbarRuleTest` keeps screens from using Compose's own host or long durations). Undo is offered only when the item leaves the screen, so nothing in place can reverse it: swiping a job away in Transfers, Clear completed, removing jobs after the Remove dialog, Move to top, Forget, Remove a place, deleting from the Archive, dropping staged changes. Actions the same control reverses in place offer none: ⊕ / ⊖ in the Library, skip and Download again, Watched, and hiding Details.
- **Nothing floats over a list (D-126)**: no element that stays on screen may cover a list's rows or their touch targets; there are no floating action buttons. If an overlay can't be avoided, the list gets bottom padding of the overlay's height + 8 dp so its last row scrolls clear. Transient elements (snackbars, the scrub handle while scrolling) are the only exception.
- **Views keep their place (D-126)**: switching between Library, Transfers, History and Saved (or into Settings and back) keeps each view's scroll position, tab and open folders, per session and account (`rememberSaveableStateHolder` in `MainActivity`). Everything that changes which rows a list holds is saved with the view too: the Library's closed sections, Saved's and History's open groups, Completed's closed sections and folders (D-130). A lazy list saves only an index, so the Library also keeps the key of its top row and scrolls back to it (`KeepScrollAnchor`, D-130). An app restart starts at the top.
- **Contextual selection bar**: while anything is selected, the selection bar replaces the top bar (Files and Gmail's pattern), tinted secondary container, under the status bar. Back clears the selection.
- **One banner slot**: notices that need the user (TorBox rejected the key, restore from backup, interrupted downloads, in that order) share one slot; only the most urgent shows, with "Next notice (N more)" under it to step through the rest. None is hidden silently. The offline banner and SoftFog's update banner stay apart (they are status, not asks).
- **Details as a bottom sheet**: the Library's details pane is a standard (non-modal) bottom sheet: rounded top, drag handle, ×, with peek and expanded heights; the list above stays usable. ⓘ (`info`) in the top bar turns Details on or off and the choice is kept (D-129); ⓘ means details or information only, help is `help_outline`.
- **Tabular figures**: the app's title, body and label styles use tabular figures (`tnum`), so sizes, percentages, speeds and counts don't shift as they change, and columns of numbers line up.
- **Right edge = action only** also on Completed and Saved rows: relink (`error`) when a file is missing; saved state is on the status line (Completed: the storage glyph before the stats; Saved: the place header's glyph and "here" / "on <place>").
- **Names and paths wrap (D-140)**: a file name, folder or path is never cut with an ellipsis; it wraps (paths between folders). A file's name and where it is are basic facts the user shouldn't have to dig for. Counts and labels in one-line bars may still be cut.
- **Gauges (D-140)**: every bar that measures something (download and move progress, storage use) is `Meter`: 4 dp, rounded, surfaceVariant track, inset to the 16 dp text keyline, so stacked gauges share a left edge.

## Bar style (20261230T2158Z-pill-bar-style)
Settings → Display → **Bar style** chooses the look of the bars at the bottom, this device's own (`LocalBars`): **Standard** (default) is Material's navigation bar and the search bar with its actions inside, as described above. **Pill** shows the same views and actions this way:
- **Navigation** (`PillNavBar`): the four views in a pill; ☰ (with its badge) stands as a round button at its left and + (Add torrent) at its right, on every view. Both leave the top bar, so neither is there twice. + opens the Library with the Add sheet.
- One highlight slides from the last view to the current one in 300 ms; with animations off in Android it jumps. Transfers has the number still to download as a badge, and "Transfers, 5 to download" for screen readers.
- **Names**: on the current view only, or on all (switch in the same dialog) from 580 dp of width; under 400 dp none. Larger text needs as much more width (`PillNames`).
- **Reach bar** (`ReachFilterBar`, one component for Library and Saved in both styles): round buttons; Search grows into the field and takes the keyboard. While typing, the field has the row to itself and stands right above the keyboard: the lines, download strip and navigation under it make room. When typing ends, a field with text stays beside the buttons, so a filter that hides rows is never out of sight; an empty one becomes the button again. × and Back empty and close it.
- Completed's reach bar has its Sort, Expand all and funnel as round buttons too.
- Pill and buttons stand on the bar, not over the list (D-126). Their colour (`pillColor`) is apart from the bar's in light and dark.

A new action in a bottom bar goes through these components, so that it shows in both styles.

## Feedback (D-140)
No silent actions: every action shows that it worked or why it didn't. **Copy** goes through `Copy.text`: on Android 12L and lower a short toast says what was copied ("Copied 412 log lines"); on Android 13 and later Android shows its own confirmation and a second one would duplicate it (Android's copy-and-paste guidance). A failed copy (too large for the clipboard) says so and points to Share. `CopyRuleTest` keeps screens from writing to the clipboard directly.

