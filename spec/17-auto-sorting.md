# Auto-sorting (D-066)

With auto-sorting on, each torrent's folder goes under a sorting folder, `Shows/`, `Movies/`, `Audiobooks/` or `Other/`, between its destination and the torrent folder:

`<destination>/<Shows|Movies|Audiobooks|Other>/<torrent folder>/<sub-folders>/<file>`

The destination is normally a storage's TBxDM root, `<volume>/Download/torbox` (D-067), so a card gets `<card>/Download/torbox/Movies/…`.

The destination is the default folder or the folder of a destination rule (`09-storage.md`); the sorting folder is added below either. Every place that works out a file's location (download run, preflight, reconcile scan, inference, Saved on…, moves) goes through the same resolver, so they always agree.

## Setting
- Settings → **Sort into Shows, Movies, Audiobooks**, a switch. On by default (user answer, 2026-12-07). Stored per library in the `meta` table (`auto_sort`, absent = on).
- The setting only affects torrents whose category is not decided yet. Turning it off or on never moves a file.

## When the category is decided
- Until a torrent's first file starts downloading, its category is detected anew from TorBox's file list (or is "no sorting folder" while the setting is off), so the info pane can show what will happen.
- Right before the run starts the torrent's first file, the category is stored for good (`source` `auto`). From then on its files stay where they are, whatever the setting or later file lists say.
- The user can choose a category in the info pane at any time (`source` `user`). If files of the torrent are already started or finished, the usual **Move them / Leave them** question follows (as for destination changes, `09-storage.md`).
- Stored in table `torrent_category` (schema 6) by torrent key (info hash, else `id:<torrent id>`), so it survives a torrent being re-added; carried in the queue backup (version 4).

## Files from before auto-sorting
Nothing already on disk moves or downloads again because auto-sorting arrived:
- Once per library (meta `categories_seeded`), torrents with a completed or partly downloaded job, a file or sidecar at the unsorted place, a saved record or a journal entry are stored as **no sorting folder** (`source` `kept`).
- Inference (`16-saved.md`) also looks at the unsorted place for torrents not decided yet; a complete file found there keeps its torrent unsorted.
- An interrupted download found at the unsorted place keeps its torrent unsorted when it is queued.
- Restoring a queue backup older than version 4 keeps its torrents unsorted.

## Rules
First match wins. They run on TorBox's file names and sizes, since media metadata exists only after a download. Names are compared in lower case with dots, underscores, dashes and runs of spaces read as one space.

1. **Show** (`show-episode`): an episode token in a video file name (`S01E02`, `s1e2`, `S01.E02`, `1x02`, `Episode 3`, `Ep 03`), or a season token in a folder name (`Season 1`, `S01`).
2. **Show** (`show-series`): three or more video files whose names share at least 4 characters before a number and differ in that number (`Show 01 …`, `Show 02 …`, `Show 03 …`).
3. **Audiobook** (`audiobook`): no video files, at least 80% of the bytes in audio files (`.m4b`, `.mp3`, `.m4a`, `.flac`, `.opus`, `.aac`), and any one sign:
   - an `.m4b` file;
   - a name token (`audiobook`, `unabridged`, `narrated by`, `read by`, `chapter`);
   - audio files over 30 MB on average (about 40 minutes at typical audiobook bitrates; music tracks are 3–6 minutes);
   - numbered parts (D-127): three or more audio files, at least 80% of them, whose names are the same once numbers are set aside (`Fallout ( Expeditionary Force 13) - 01.mp3` … `- 54.mp3`). Album tracks have different titles, so they don't match; templates with fewer than 4 letters or only `Track`, `CD`, `Disc` and a number (`01.mp3`, `Track 01.mp3`) don't count.
4. **Movie** (`movie`): one video file holds at least 70% of the torrent's bytes.
5. **Other** (`other`): nothing above matched.

- Video files: `.mkv`, `.mp4`, `.avi`, `.m4v`, `.mov`, `.wmv`, `.ts`, `.m2ts`, `.webm`, `.mpg`, `.mpeg`, `.flv`, `.vob`.
- Samples and extras are ignored by the video rules: a `sample` token in the file name, or a folder named Sample(s), Extra(s), Featurette(s), Trailers, Bonus, Behind the scenes or Deleted scenes.
- Tokens such as `(2024)`, `1080p` or `x265` don't decide the category; `1920x1080` is not an episode token.
- A collection of three or more numbered films (`Film 1`, `Film 2`, `Film 3`) counts as a show by rule 2; the user can change it in the info pane.
- `Categorizer` in `data/Category.kt` is pure and covered by `CategorizerTest`. The ids above are `Categorizer.Rule`'s; the test fails when this list and the enum differ.

## Copy sort diagnostics (D-127)
When a torrent lands in the wrong sorting folder, the user copies what the rules saw and pastes it into a chat, so the rules are refined against real file lists rather than guesses.
- Where: **Copy diagnostics** in the **Sort into** dialog, and **Copy sort diagnostics** in the sorting group's long-press menu (beside Copy path). A snackbar confirms the copy.
- What: plain text headed by the app version and the time in UTC with `Z`; the torrent's name, id and key; the auto-sorting setting; the stored category with its source and time, or none; the detected category and the rule that decided; every rule in order with each signal it measured, `✓` or `✗` and the value found (counts, shares, averages, the matched name or template); a summary per extension; then every file as `bytes<TAB>path` (over 120 files: the first 80, a count, the last 20).
- Co-evolution: the text is built from `Categorizer.explain`, the same function that decides the category, which records each measurement as it is made. A new rule or signal is added there as a check and appears in the copy with no second list to update. `CategorizerTest` fails when a rule is never measured, when the copy misses a rule, or when this spec's rule ids differ from the code's.
- Works the same on an attached session: it reads the session's library (`SessionParity`: `sortDiagnostics`, Same).
- Read-only: nothing changes and nothing is sent anywhere until the user pastes it.

## Info pane
- The breadcrumb (D-123, `05-tree-ui.md`) shows the full folder, its sorting folder as its own group.
- The sorting group's caption names the reason (D-130): "auto" (detected, decided when the first file starts), "auto" with a lock (fixed at the first download), "set" (the user picked another folder), "kept" (downloaded before auto-sorting) or "off". Picking the detected folder in Sort into stores it as detected and fixed, not as the user's own. A tap opens **Sort into** with Shows, Movies, Audiobooks, Other and No sorting folder; the detected one is marked "(detected)".
- Choosing a destination folder in the info pane picks the folder above the sorting folder; the sorting folder stays.
