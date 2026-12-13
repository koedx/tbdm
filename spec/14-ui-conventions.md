# UI conventions

Standard Material 3 patterns ("bspp": best practice, standard patterns) for icons and placement, applied the same way on every screen (D-051). A screen breaks one only for a reason recorded in `decisions.md`.

- Top app bar: back arrow (←) at the top left of sub-screens; actions as icons at the top right; the overflow menu (⋮) always last.
- A bottom navigation bar switches the four main views: Library, Transfers (N pending), History, Saved. Back from another view returns to Library. The mini-player (download strip: name, %, speed, time left, Pause/Resume) sits above it in Library and Transfers.
- Library actions, left to right: Sort (menu with direction) (menu, current option ticked), Refresh (a spinner while it runs), ⋮ (Speed limit).
- **Settings** is the last item of the ☰ drawer (`22-settings.md`, `18-sessions.md`, D-115), as in Gmail and Drive; Transfers and History have no ⋮. An ⋮ menu holds actions on the current view; a setting appears there only as a registered quick action (Speed limit).
- Icons are Material icons (vector drawables in `res/drawable`, Apache 2.0). Every icon button has a content description and shows its label as a tooltip on long press.
- Touch targets are at least 48 dp. Every tappable element shows Material's ripple (state layer) when pressed; actions that take time also change visibly ("Checking…", a spinner, a progress bar).
- Long press on a list row starts selection; while selecting, a tap toggles a row. Every long-press action is also reachable without a long press, except the Start button's tools menu (`13-diagnostics.md`).
- Verbs that change data (Add to queue, Remove from queue) are labelled buttons, not icons alone.
- Search and filter fields: search icon at the start; clear (×) and help (ⓘ) at the end.
- Short help, option lists and forms (Add torrent) open in a bottom sheet; questions that need an answer open a dialog. A screen's main creating action is an extended floating action button at the bottom right (Library: + Add torrent).
- Times shown are in the device's time zone and locale (D-045).

## Glyphs (D-088, D-106)
Glyphs are welcome where they make a screen quicker to scan or save space (glanceability, information density), as long as each is consistent and unambiguous: a glyph means one thing everywhere, and a thing has one glyph everywhere. A new glyph, or a new use of one, goes into this table first. Words are used where a glyph would be ambiguous or where no glyph fits ("queued", "finished: Dec 7"). Icons carry their word as the accessibility label. The text glyphs whose download-state meanings were retired (✓ saved or finished, ↓ queued, ✗ failed) are kept out of UI strings by `GlyphRuleTest` until the table gives them a new, single meaning.

| Meaning | Glyph | Where |
|---|---|---|
| Saved (offline copy, every file) | `offline_pin`, filled, tertiary | Library, Completed, Saved |
| Partly saved | `offline_pin`, outlined, small | Library |
| Saved, not on this device now | small `cloud_off` on the badge | Library, Completed, Saved |
| Problem that needs you: a missing file, a failed self-check | `error` (!), error colour | Library, Completed, Saved, Self-check |
| Self-check passed | `check_circle`, primary | Self-check |
| Self-check: worth a look | `warning`, tertiary | Self-check |
| Information only | `info`, muted | Self-check |
| Watched / partly watched | `visibility` / outlined | Library |
| Queued, finished, paused, skipped | none: words | everywhere |

Actions are not states: ⊕/⊖ (add to and remove from the queue), the filter chip's check, sort arrows, + (Add torrent), `unarchive` (Restore from the Archive, D-100; never ⊕, which is Add to queue), `delete` (the Remove from TorBox dialog's icon).
