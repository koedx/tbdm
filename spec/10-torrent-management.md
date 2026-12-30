# Torrent management

Adding torrents, removing them from TorBox, and the Archive of removed torrents (D-097 to D-100).

## Add torrent
- **+ Add torrent** is a + in the top bar of Library's TorBox tab and **Add torrent…** in the drawer (D-126; the drawer's item opens the Library first). Adding is rare, so it gets no floating button over the list (spec 14, Nothing floats over a list).
- Android opens TBxDM's Add sheet directly when you tap a `magnet:` link anywhere, open a `.torrent` file, or share either (or text holding magnets) to TBxDM. The activity is `singleTask`, so a link lands in the running app, on Library.
- The Add sheet is a modal bottom sheet:
  - one text field with a Paste button: magnet links and info hashes (40 hex characters, or 32 base32 characters), any mix, one per line or separated by spaces. Duplicates are kept once. The supporting line says what will be added first ("Ready: 2 magnets, 1 hash"), then anything skipped ("skipped, not a magnet or hash: \"foo\""); nothing is dropped silently. A magnet copied from a web page may hold raw spaces in its name (`dn=The Show 2020&…`): on the same line, words after a magnet that are neither a magnet nor a hash are part of it and are joined back with `%20` (D-121); words on a line of their own are still reported.
  - **Choose .torrent file** (the system file picker; files over 8 MiB or not starting like a bencoded dictionary are refused with the reason);
  - **Name (optional)**, only when exactly one item is in the sheet;
  - **Seeding on TorBox**: Auto, Yes, No (TorBox's `seed` 1, 2, 3).
- **Add** sends the items one by one to `createtorrent`, with "Adding i of N…", a progress bar and one result line per item: "Cached, ready to download" when TorBox already had it, "Added, TorBox is fetching it" (or TorBox's own wording), or "!" with TorBox's reason (for example an active-torrent limit). There is no up-front online check (offline-first): offline, the first item fails with "Can't reach TorBox" and the rest are not tried.
- Items that failed or were not tried stay in the text field (and the file stays picked), so Add again retries only those. Items that worked leave it.
- After any success the library refreshes once (after a refresh already running, if any).

## Torrent records and first-added dates
- TBxDM keeps a small record of each torrent of the account (`torrent_record`, `04-library-cache.md`), keyed like saved records by torrent key (info hash, else `id:<torrent id>`).
- **First added** is when the user first added the torrent: exact (UTC) when added through TBxDM; for torrents first seen in the library (added on the website or before 0.6.7), TorBox's `created_at` at first sight. It is never TorBox's `cached_at` (when anyone first cached it).
- A record keeps its first-added date through removal, archive and restore, and when the same torrent is added again later by any route. Library rows, the info panel and Sort → Date added use the first-added date; the info panel adds "added again <date>" when TorBox's date for the current copy differs, and "first cached by TorBox".
- The record also keeps the magnet the torrent was added with (only one carrying trackers), the `.torrent` file it was added from, or a magnet from TorBox (`mylist`'s `magnet` field or `exportdata`) when one is available.

## Copy magnet link and hash
- To add a torrent somewhere else, such as in another TorBox account: copy it here, switch account, paste it into Add torrent.
- From a torrent's expanded details sheet (the copy icon opens a menu with **Copy magnet link** and **Copy hash**), or from the selection bar's ⋮ for every torrent with a selected file: one per line, in the form the Add sheet accepts. The selection stays.
- The hash is TorBox's info hash, 40 lowercase hex characters. The magnet is the one in the torrent's record when there is one (it carries trackers), else `magnet:?xt=urn:btih:<hash>&dn=<name>`.
- Both read the cached library, so they work offline and on an attached session (copied to this device).
- A torrent without a usable hash is counted, not dropped silently: "Copy 2 of 3 hashes"; with none, the item is disabled and reads "(none known)".
- A magnet without trackers works if TorBox has the torrent cached (UNVERIFIED) or can find peers. A torrent from a private tracker likely needs its `.torrent` file.

## Remove from TorBox
- From a torrent's info panel (**Remove from TorBox…** chip), or for several torrents from the selection bar's ⋮ (**Remove N torrents from TorBox…**, offered only for torrents whose every file is selected).
- A dialog names the torrent (or the count), its files and size, says that files already saved on this device stay where they are, and how many queued files leave the queue. A torrent downloading right now can't be removed until downloads are paused; the dialog says so and its button is disabled.
- **Keep a copy in Archive** is ticked by default. Ticked, the button reads **Archive and remove**. Unticked, it reads **Remove permanently** (in the error colour) and the dialog says "TorBox deletes it from your account and TBxDM keeps nothing. This can't be undone."
- Online only. Removal calls `controltorrent` with `operation: delete`. When TorBox refuses, that torrent and those after it are not removed, nothing changes for them, and the message names the torrent and TorBox's reason.
- On success: with Archive, the record gets `archivedAt` (UTC) and a snapshot of the torrent's files (TorBox path and size); before removing, TBxDM asks TorBox to export the magnet when the record has neither magnet nor file (15 s, failure ignored). Without Archive, the record is deleted. Jobs not finished yet leave the queue; finished ones stay in Transfers → Completed until cleared there. The torrent leaves the cache, History and Saved keep their entries (keyed by info hash), and the library refreshes once.

## Archive
- Library has two tabs, **TorBox** and **Archive (N)** (a Material primary tab row under the top bar). The filter applies to both; in the Archive it matches torrent names and file paths.
- Archive rows mirror the TorBox tab's torrent rows: expand arrow, name; `12 files · 4.2 GiB`; `added: Mar 3, 2025 · archived: Dec 10` (year only when not the current year), plus "hash only" when neither a magnet nor a `.torrent` was saved. Expanding lists the files with their sizes (read-only: nothing can be queued from the Archive). A failed restore adds "! Last restore: <reason>".
- A header line shows the count ("3 of 12 archived" while filtering) and the sort: Archived (default, newest first), First added, Name, Size; tapping the active field reverses it (Google Drive's pattern, as in the TorBox tab). Ties sort by name.
- Each row's **Restore** button uses Material's `unarchive` icon, not ⊕, which means "add to queue" in Library (one glyph, one meaning). Row ⋮: **Restore to TorBox…**, **Copy magnet**, **Delete from Archive…**.
- The Archive works offline; Restore needs the network.

## Restore
- Restore asks first: name, files and size; how it will be added ("from its saved .torrent file", "from its saved magnet link", or "Only its info hash is saved: this works if TorBox still has it cached"); and that it keeps its first-added date.
- It then runs the add flow with the saved `.torrent`, else the saved magnet, else a magnet built from the info hash and name. A spinner replaces the row's Restore button meanwhile.
- When TorBox accepts it, the entry leaves the Archive at once (its record becomes live again, same first-added date) and the library refreshes. When TorBox refuses, it stays with the reason on the row.
- An archived torrent that reappears in the library by any route (re-added on the website, say) leaves the Archive on that refresh, keeping its first-added date.
- **Delete from Archive…** asks first ("TBxDM forgets its files, info hash and dates") and offers Undo afterwards.

## Archive file
- `archive-<account id>.json` in the backup folder (`08-downloads.md`: internal storage's, and the default destination's when that is elsewhere) holds every archived torrent (name, info hash, size, first added and by whom, archived at, magnet, `.torrent` as base64, cached at, files), pretty-printed so a person can read it. It is written atomically (temp file, fsync, rename) after each change to the Archive; a failed write is logged in Diagnostics, never fatal. At start a missing or unreadable copy is written again while the Archive holds anything. The import offer takes the newest copy, also from other mounted storages' `Download/torbox`. It is created with the first archived torrent and rewritten (possibly empty) after every later change, so it never offers torrents restored or deleted since.
- When this account's Archive is empty and the file holds entries (a reinstall, cleared app data, a new device), the Archive tab offers "Archive file from <date>: N torrent(s)" with **Import** and **Not now**. Import never replaces a torrent that is live in TorBox.
