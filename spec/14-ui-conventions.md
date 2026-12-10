# UI conventions

Standard Material 3 patterns ("bspp": best practice, standard patterns) for icons and placement, applied the same way on every screen (D-051). A screen breaks one only for a reason recorded in `decisions.md`.

- Top app bar: back arrow (←) at the top left of sub-screens; actions as icons at the top right; the overflow menu (⋮) always last.
- A bottom navigation bar switches the four main views: Library, Transfers (N pending), History, Saved. Back from another view returns to Library. The mini-player (download strip: name, %, speed, time left, Pause/Resume) sits above it in Library and Transfers.
- Library actions, left to right: Sort (menu with direction) (menu, current option ticked), Refresh (a spinner while it runs), ⋮ (Speed limit, Sort into Shows, Movies…, Download location…, Storage volumes, Diagnostics, About).
- Icons are Material icons (vector drawables in `res/drawable`, Apache 2.0). Every icon button has a content description and shows its label as a tooltip on long press.
- Touch targets are at least 48 dp. Every tappable element shows Material's ripple (state layer) when pressed; actions that take time also change visibly ("Checking…", a spinner, a progress bar).
- Long press on a list row starts selection; while selecting, a tap toggles a row. Every long-press action is also reachable without a long press, except the Start button's tools menu (`13-diagnostics.md`).
- Verbs that change data (Add to queue, Remove from queue) are labelled buttons, not icons alone.
- Search and filter fields: search icon at the start; clear (×) and help (ⓘ) at the end.
- Short help, option lists and forms (Add torrent) open in a bottom sheet; questions that need an answer open a dialog. A screen's main creating action is an extended floating action button at the bottom right (Library: + Add torrent).
- One glyph, one meaning (D-100): a glyph used for one action or state is never reused for another (⊕ is Add to queue, so Restore uses `unarchive`), and one state never shows two different glyphs.
- Times shown are in the device's time zone and locale (D-045).
