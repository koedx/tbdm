# Saved (D-063)

The Saved view (navigation bar, D-055) answers "where are my offline copies?". A file is **saved** when TBxDM recorded a finished copy at a known place; it is **visible** when the app can see that copy now. Saved changes only through the user or a finished download; visible is re-checked and never erases saved, so a swapped SD card never makes files look lost.

## Storage endpoints
- An endpoint is one place the user keeps files, with a name the user chose: "Internal (Score 7T)", "32 GB SD card", "Alice's tablet". Table `endpoint` (schema 5).
- A volume endpoint is a storage volume of this device, identified by its volume id: `primary` for internal storage, the card's id for an SD card (`/storage/1A2B-3C4D`). Android gives each card its own id, so the same card is recognised when it comes back. Its root is the volume's top folder; saved paths are below it, so a card mounted at another path still matches.
- Internal storage becomes an endpoint on first start, named "Internal (<device model>)". A card becomes one the first time a download finishes on it, a saved file is found on it, or a destination is set on it; it starts with a suggested name ("SD card 1A2B-3C4D") and TBxDM asks for a name once (a dialog in the Library and the Saved view). "Keep this name" ends the asking too.
- Another device is an endpoint TBxDM can never see (`volumeId` null), added from Saved → ⋮ → Add another device. Files saved there are always "away", which is expected.
- Endpoints can be renamed, and removed with their records (asked first; files are never touched).

## Saved records
- Saved, Watched and History are their own records (D-130): Transfers tracks jobs, History what was downloaded, Saved where copies live. Clearing Transfers, removing jobs or a torrent, runs and refreshes never delete a saved record, a Watched mark or a History entry; only the user's Forget, Remove (a place) and Clear watched do. `CatalogIndependenceTest` keeps any other code from deleting those rows.
- Table `saved_file` (schema 5): endpoint, path below its root, the torrent key and TorBox path of the file, last known torrent and file ids, size, finished-at time (UTC), and source: `download`, `found` or `marked`; since schema 14 its fingerprint.
- **Fingerprint** (`Fingerprint`): from 128 KiB up the OpenSubtitles hash (`os:` + the size plus the first and last 64 KiB as little-endian 64-bit sums, two short reads for a file of any length), below that `sha256:` of the whole file. Taken when a file finishes, is found or marked; records without one get it in the background when Saved is checked and the copy is here. For a record that has none, TorBox's own (`opensubtitles_hash`, `file.osHash`, given for videos; equal to ours on the 3 files compared, 2026-12-30) is used. It tells files apart; it doesn't prove a file is undamaged. Carried in the queue backup (version 8).
- The torrent key is the info hash (lowercase), else `id:<torrent id>`. Records match library files by torrent key and TorBox path, so a re-added torrent still matches.
- A finished download records its copy at once (the download run, after Completed). When another record of the same file points at a storage that is attached but no longer holds the copy (Relink's Download again), that record becomes the new one instead of staying behind (D-130, the self-repair rule below). A file found complete by a run is recorded as `found`.
- **Inference:** a library file with no record counts as saved, here, when a file with the same name and size and no `.tbdm` sidecar is at its resolved destination. The check runs in the background after each library refresh and after the reconcile scan (start, destination or rule change, end of a run), never while scrolling, and creates the record (`found`), so a later card swap keeps it saved.
- **Saved on…** (Library selection ⋮): marks copies made outside TBxDM. On a volume this device can see, each file is looked up by name and size (its destination first, then the whole volume) and only found ones are recorded; on another device or a card that is out, files are recorded at their TorBox path and show as away. Undo offered.

## Rows (D-140)
- Each torrent under a place shows its folder line under its name: from the storage's ⌂ (`Download/torbox`), then the folders, wrapped, never cut; a tap shows the full path with Copy. A file in another folder than most of its torrent's (moved, relinked) shows its own line. The folder comes from the record's path, so it shows for a storage that isn't attached too.

## Names (D-147)
- Saved follows the Library's **Names: Clean · Raw** (`05-tree-ui.md`, D-133, the same `prefs view/cleanNames` and templates): with Clean, a torrent row shows its clean name with the facts left out starting line 1, and a file row its clean name, badging only what its torrent's row doesn't show (`SavedNames`, unit-tested). The choice stays in the Library's Sort menu; Saved has none of its own.
- A file row never hides its name on disk: when the name shown differs from it (a clean name, or a smart rename, D-143), a line says "saved: <name on disk>", wrapping. The details sheet shows the name on disk.
- Only names change. Places stay the root sections, and the folder lines show each record's real path, so Saved shows where files are, never where Tidy paths would put them; Tidy existing files… (`17-auto-sorting.md`) is where a move is reviewed. The filter still matches TorBox paths.

## Details sheet (D-143)
- A tap on a file row (nothing selected) opens its details sheet: name, size, how and when it was saved, the folder line (full path, tap for Copy) and where it is in words. Actions: **Open** (`ACTION_VIEW` with the file's type: Android's default app for it, or its own picker when there is none), **Open with…** (always the chooser, `Intent.createChooser`), **Share** (`ACTION_SEND`), **Relink…** for a copy not found, **Forget**. Open and Share need the copy here: a card that's out, another device or an attached session's host says where to open it instead.
- With records selected, the selection bar adds **Share** (`ACTION_SEND_MULTIPLE`) for the selected copies that are here.
- Files go to other apps as content:// URIs with a one-off read grant (`OpenFile`): through the app's FileProvider (`${applicationId}.files`, the whole file system, as downloads live on any storage) for plain paths, or as the granted folder's document on a card written through SAF (API 29). No app for the type, or a file the app can't reach, says so (never silent). UNVERIFIED on the devices: SAF document URIs handed to video players on API 29.

## States
Saved is a catalog (D-131): it answers "where does this file live now?", and a copy that can't be reached is a status, not an error. **Attached** is the one word for reachability everywhere (not "here", "online" or "available"): a place is attached, not attached (a card that is out) or another device, and a file inherits its place's state. Only a copy missing from an attached place is news, shown as "not found" in the tertiary colour with `help_outline`; red stays for downloads that need the user (Transfers, `08-downloads.md`).
| State | Meaning | Shown as |
|---|---|---|
| Saved, attached | On a mounted endpoint, file found with the right size | Library line 2: solid storage glyph, "saved · Internal" (D-123) |
| Saved, not attached | Endpoint not mounted (card out) or another device | Library line 2: hollow `sd_card` or `devices`, "saved · 32 GB SD card"; a folder's count says "(2 not attached)" (D-123, D-131) |
| Not found | Endpoint attached, file gone or a different size | `help_outline` (?), tertiary, "not found · 32 GB SD card"; tap opens the details sheet with Relink… (D-131, D-143; was a red `!`) |

- A file's best copy counts: here before away before missing. A completed job whose record isn't written yet counts as saved.
- Visibility is checked on IO for every record: when records or endpoints change, when the Saved view opens, and from its refresh icon. Mounted volumes come from `StorageManager.storageVolumes`.

## Moves keep records linked
- Every file move TBxDM makes (Transfers → Move to…, a default-folder change, a destination or sorting-folder change in the info pane) goes through one routine that moves the file, the sidecar of a partial one and the saved record of a finished one together (D-086). The record keeps its torrent key, size, finish time and source; only its endpoint and path change. A move to a card makes that card an endpoint as usual.
- A move the app makes never leaves a `!` behind in the Library, Transfers or Saved. Any new code that moves or renames a file must use that routine, never `FileMover` directly.
- Self-repair: the inference scan (after a refresh, the reconcile scan, a move or a run) also checks files that already have records. When a file sits complete, with no sidecar, at the place TBxDM resolves for it, no record points there, and one of its records is missing, that record moves there. This heals records left behind by moves before 0.6.4 or by a move cut short. It never touches files and never creates a second record.

## Relink
- The `!` opens a bottom sheet: **Moved to…** lists the endpoints mounted here; **Find it…** opens Android's folder picker; **Download again** queues the file; the stale record stays until the new copy finishes and then becomes its record (D-130); **Forget** drops the record (never a file).
- Moved to… looks in the recorded folder on that volume, then the whole volume; Find it… looks in the chosen folder and below. Both match by name (TorBox's, or the one it was saved under) and size, then, if none matches, by content: files of the same size are read for their fingerprint. They skip hidden folders and the volume's `Android` folder, go at most 8 levels deep and stop after 50,000 entries.
- **Saved somewhere this device can't see** (D-064): lists other devices and cards that are out, plus "Another device…" to name a new one; the record moves there and shows as away. Nothing is checked or downloaded.
- A completed job whose file is not found stays completed and opens the same sheet from its `help_outline` in Transfers → Completed (`08-downloads.md`), in the tertiary colour (D-131).
- After a relink, if other files of the same torrent are missing, TBxDM offers to look for them in the same folder ("rebase"): "Relink 5 more?".
- Relink is the usual term (Lightroom, Premiere, iTunes).

## Saved view
- Top bar: "Saved", subtitle "N files · size · M place(s)"; refresh icon (check again, spinner while checking); ⋮ → Add another device.
- Header text: "Where your offline copies are. Mark where files live so you know what's available without downloading again."
- Endpoints as sections: those mounted here first, then cards that are out, then other devices; within each tier A to Z, or, while filtering, the place with the best match first, as the Library ranks its sections (D-125). An attached place stays above an away one with a better match, since only it opens here (`SavedFilter.orderPlaces`, unit-tested). Each header shows the name, "attached / not attached / another device" (D-131), files, bytes and "N not found"; a tap folds or unfolds the place with everything under it (chevron on the left as on the torrent rows, open at first, kept like the torrents' folds; D-145), and its ⋮ opens Rename / Remove…. Expand all / Collapse all act on the torrents only, never on places.
- Under each, torrents (collapsed at first, natural order; the top bar's Expand all / Collapse all toggle opens or closes every one, D-119) with file count, bytes and "not found: N"; expanded, each saved file with size, state ("found", "on <place>", "not found") and source ("found on disk", "marked by you").
- A filter field under the top bar (D-121), the Library's fzf syntax and ⓘ help (`06-filter.md`), matches each file's TorBox path. While it is set, only matching files show, their torrents open, torrents within a place follow their best match and files their rank, places without a match are left out, and the field says "N matching files · selecting affects only these". The query is kept while the view is open (not stored).
- Long press selects (torrent rows select all their files); the command bar offers **Forget** with Undo.
- The download strip and navigation bar sit at the bottom, as in every view.

## Watched
- A mark per file, kept until the user clears it: nothing clears it automatically, including deleting the file or re-adding the torrent. Never asked on completion ("Mark watched?" is never shown, user answer 2026-12-07).
- Set or cleared from the Library selection bar (⋮ → Mark watched, Clear watched) and the info pane (one chip that toggles); Undo offered. Both act on the selection (D-121): while files under the info pane's item are selected, its chip marks or clears only those and says "(3 selected)"; with none selected it acts on the whole item.
- Shown on the status line (D-123): the `visibility` eye with "watched", or for a folder "watched: all" (filled) or "watched: 4 of 10" (outlined). A watched row's title turns `onSurfaceVariant`, so unwatched ones stand out.
- Table `watched` (schema 5), keyed by torrent key and TorBox path, so it survives a re-add.

## Library filters
- In the filter menu (the funnel at the end of the filter field, D-123), section Show: one row per facet with **Any · Only · Hide** (D-131, replacing Hide saved and Hide watched): **Saved** (attached or not, or finished with its record not yet written), **Attached** (saved on storage that is attached and holds it, so it can be opened or moved now), **Watched**, **Queued** (a job still to download) and **Not found**. The facets come from one registry (`LibraryFacet`, `FacetsTest`) that the menu, the hidden count and Show all share. While any is not Any, the funnel has a dot and the field says "N hidden by filters · Show all"; Show all (in the field and the menu) sets every facet back to Any. Folders and torrents left empty go too. Saved: Hide plus Watched: Hide leaves the next things to fetch; Attached: Only leaves what can move. Select all and Invert act only on what is shown. Facets are kept while the app runs, not stored. Section **Quality** (D-133) has the same rows for **2160p**, **1080p**, **720p** and **HDR** (HDR10, HDR10+ or Dolby Vision), read from the release name: the file's own, else the nearest folder or torrent name that says it; Show all sits at its end.
- **Move to…** in the Library's selection ⋮ (D-131): moves the selected files TBxDM has a download of (unfinished, or finished with its copy found on attached storage) through Transfers' Move to… (D-070); the dialog says "Move 4 of 10 selected to…" and why the rest stay.
- **Where it is** (D-131): a tap on a row's saved label opens a sheet listing each place holding copies of the item's files, attached or not, with counts and, for a file, each copy's path and state. Relink… on a copy not found; Move to… when something can move; Open in Saved opens Saved filtered to the item's name. It changes nothing by itself.
- Later, with metadata: genre and length filters join the same menu.

## Backup
- The queue backup file (`08-downloads.md`, version 3) also holds endpoints, saved records and Watched marks. When the database has none of those, a backup holding them is offered by the restore banner; restoring merges (records already present stay).
