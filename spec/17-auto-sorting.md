# Auto-sorting (D-066)

With auto-sorting on, each torrent's folder goes under a sorting folder, `Shows/`, `Movies/`, `Audiobooks/` or `Other/`, between its destination and the torrent folder:

`<destination>/<Shows|Movies|Audiobooks|Other>/<torrent folder>/<sub-folders>/<file>`

Inside `Shows/`, a show's torrents share one show folder (D-137, below): `Shows/<show>/<season pack folder>/…`, and a single episode `Shows/<show>/Season NN/<file>`.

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

## Show folders (D-137)
Episodes are often added one torrent at a time. Show folders collect a show's torrents into one folder inside `Shows/`, so single episodes and season packs of the same show sit together, as media servers (Jellyfin, Plex, Kodi) expect.

- Setting: Settings → Downloads → **One folder per show**, a switch, on by default. Stored per library in meta `show_folders` (absent = on). Like auto-sorting, it only affects torrents whose show folder isn't decided yet; turning it off or on never moves a file.
- Layout: a **single episode** (one main video, an episode in its name) goes to `Shows/<show>/Season NN/` without TorBox's torrent folder (its subtitles and other files go along, sub-folders kept); a **season pack** goes to `Shows/<show>/`, its episodes in `Season NN` by Tidy paths (below); with paths not tidied, or episode names that don't say their episode, it keeps its torrent folder there. Samples and extras don't count as main videos.
- Detection: from the torrent's name, else its main video's name, with TBxDM's release-name parser (D-133): a title of at least two letters and a season or episode. Else, for a pack whose own name has no season (`Breaking Bad Complete Series`), the title its episodes' names agree on; videos that name no episode are left aside unless they are most of them. A site's name in front (`www.UIndex.org - `, `[ Torrent911.com ] `) is left out before parsing, here and in Clean names; show rules see the whole name. The folder name is `{title} ({year})`, the year left out when the name has none. A new show joins a show folder already in use with the same title (letters and digits, case ignored) when there is exactly one and their years don't differ, so `Severance.S02E04` joins `Severance (2022)`. Characters an SD card's file system refuses (`\ / : * ? " < > |`) are dropped. When nothing is found the torrent keeps its own folder in `Shows/`, as before.
- When it is decided: with the category. Until a torrent's first file starts, its show folder is detected anew; right before, it is stored for good with the category (`torrent_category.show`, source `auto`). A category the user picks in Sort into fixes the show folder at once. Rows from before show folders (schema 9) read "none", so nothing already sorted moves.
- **Collect into show…**: from the show group in the info pane, or the Library's selection (⋮, for the torrents of the selected files). The dialog has the show folder's name as a template of `{tokens}` (chips: the pattern's named groups, plus `{title}`, `{year}`, `{season}` from the parser), a live list of the picked torrents and every other torrent the pattern matches, each with the folder it gets (a match already started says it stays where it is), and under **Advanced** the pattern, a regular expression. The pattern starts from the detected title (`(?i)^(?<title>The[ ._-]+Office)(?:…(?<year>…))?(?:…S(?<season>…))`); a show rule a picked torrent already uses, or one that matches it, is opened for editing instead. A pattern that doesn't compile, or a name with a token the pattern lacks, is shown as an error. **Collect** puts the picked torrents in (where the pattern doesn't match one, into the folder shown), stored as the user's (`set`).
- **Show rules** (called smart folders before 0.7.29, D-142): with "Keep as a show rule" ticked (default), the pattern and template are kept (meta `show_rules`, JSON) and checked before detection for every torrent whose show folder isn't decided yet, in the order they were made; the first match wins. A show rule that doesn't compile on the device is skipped. **Forget this show rule** under Advanced removes it; torrents it placed keep their folder.
- **Not part of a show**: the torrent keeps its own folder in `Shows/` (stored as the user's). **Automatic**, offered once the user chose: detected again.
- Files already started or finished get the usual **Move them / Leave them** question for every change (`09-storage.md`).
- **Tidy existing files… (D-139, D-142; was Organize Shows…)**, in the Library's ⋮: brings episodes downloaded outside show folders (before show folders, with Not part of a show, sorted before auto-sorting, or with show folders off) into them. It looks, offline, at torrents with finished or started files that are shows (stored as Shows, or detected so from their files) and not in a show folder, and works out each one's show folder now (show rules, then the detected title, joining folders in use). A review lists them by show folder, each group ticked, with every torrent's target (a single episode's own folder left out) and the totals that would move; a tap on a group opens Collect into show… for its torrents; torrents whose name gives no show are listed apart, a tap collecting one by hand. Torrents already in their show folder whose paths tidying would change (D-142) are listed too, "(already there; paths tidied)". **Tidy N** stores each torrent's show folder as the user's (`set`) with tidy paths on, and moves the files (copy, check, remove; the move strip shows progress, Cancel stops between files), and the folders the moves leave empty, up to the old sorting folder or destination, are removed. Saved records follow. Files TBxDM didn't download, or moved by hand, aren't found here (Saved → Relink first). An attached session's Tidy goes to the host (`setShows` with `tidy`).
- Info pane: the breadcrumb shows a show group after the sorting group, for torrents in Shows: its folder pieces (`Severance (2022) › Season 02`) or, when it has none, why (D-140): "not detected" (caption auto), "show folders off" (off), "own folder" (set: Not part of a show) or "kept as it was" (kept). A row from before show folders (schema 10 read them as none, with no source) is kept only once a file of the torrent has started (bytes on disk, finished, saved or in History, `hasStarted`); with nothing started its show folder is decided anew, so nothing that exists moves. A tap opens **Show folder** with the three choices. For a single episode, TorBox's names start below its torrent folder.
- Copy sort diagnostics adds the show folders setting, the stored show folder and source, and the show folder now with why (show rule or parsed title).
- Carried in the queue backup (version 5: each torrent's show folder and the show rules; version 6: whether its paths are tidied; version 8: by which rules) and synced to attached sessions (meta `show_folders`, `show_rules`, the `torrent_category` columns). An attached device's changes go to the host as `setShows`.
- `ShowFolders` and `Placement` in `data/` are the detector and resolver; `ShowFoldersTest` covers the layout, detection, joining, show rules, templates and the stored choices. Self-check `show-folders` (`21-self-check.md`) compiles each show rule's pattern on the device itself, where regular expressions run on ICU rather than the JVM the tests use (D-134).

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

## Tidy paths (D-142, 20261230T0801Z-tidy-names-lose-nothing)
Settings' **Tidy paths** section holds Sort into Shows, Movies, Audiobooks and One folder per show: where files go on disk. **Clean names** (Display) only change how rows read and never touch disk.

**Nothing is lost.** Tidying moves words like a refactoring: what repeats is written once, one level up; what a folder or name says is somewhere in the new path. Only words about the pack itself are kept out of paths and stay readable in `tidy-names.txt` alone: site names, "Complete Series" and the like, and the seasons or years a pack spans (`S01-S03`, `2014-2017`). Tags come from the torrent's own folder and file names, never from TorBox's display name.

**Shows whose episodes' seasons are known** (rules 2, since 0.7.41; `TidyShows`) are laid out by season, whatever folders the torrent had:
- An episode's season is the one its name gives (`S01E02`, `S2 Ep 05`, `S6 - 01`), else the nearest folder that states exactly one (`Season 3 (2018)`, `Stagione 1`, `1ª temporada`).
- Every episode is at `<show>/Season NN [tags]/<file>`. The tags are what the folders above all of the season's episodes say, then what every episode's name repeats after its title, word for word, each once; the repeated ones leave the names. `Dark.S02.1080p.WEB-DL-GRP/Dark.S02E01.Beginnings.1080p.WEB-DL-GRP.mkv` → `Dark/Season 02 [1080p WEB-DL-GRP]/Dark.S02E01.Beginnings.mkv`. A tag only some episodes have stays in their names; one from a folder of a single episode is added to its name as ` [tag]`. Words the show folder holds aren't repeated.
- A single episode shares its plain `Season NN` with other torrents, so its name keeps its tags and gets, as ` [tags]`, those only its folder had.
- A subtitle, .nfo or picture sits beside its video with the video's name in front: `Subs/<video>/2_English.srt` → `<video>.2_English.srt`; a folder in between that says something is kept (`Subs/Forced/…` → `<video>.Forced.srt`). It is matched by name, by season and episode, or as the only video near. More than 3 subtitles for one episode go to `Subs` in the season folder.
- `Sample`, `Featurettes` and similar folders stay, inside their season; a pack-wide one is `<show>/Extras/<torrent folder>/…`.
- A film or OVA in the pack stays below the show without the torrent's folder (`<show>/Movies and OVA/…`).
- Any other file (adverts, `RARBG.txt`) goes to `<show>/Other files/` with its whole original path.
- Check: every word (run of letters and digits) of each old path must be in the new one. If an episode misses one, two files would meet, or a name would pass 240 bytes, the torrent keeps TorBox's folders and names.

**`tidy-names.txt`** (`TidyManifest`): when a file TBxDM tidied or renamed finishes, or is moved in the app, a line is added to the list in its show folder (else its sorting folder, such as `Movies`): time (UTC), torrent hash, bytes, fingerprint (`16-saved.md`), original path, path in this folder; tab-separated, after a header. Lines are only added; a file's last line is where it is. Other devices' files get none.

**Restore original names…** (↶ in a torrent's info pane, while some file's path differs from TorBox's): the torrent keeps its sorting and show folder and gets TorBox's folders and names back below it (`tidy` off, smart rename's names dropped and not asked again), with the usual Move them / Leave them question and the emptied folders removed. Tidy existing files… can tidy it again. An attached session's goes to the host (`restoreNames`).

**Rules are versioned.** A file's place is worked out again each time, so the rules a torrent was decided with are stored (`torrent_category.tidyRules`, schema 14; null with `tidy` on = rules 1, 0.7.29 to 0.7.40) and kept in code unchanged, with the parser as it was then (`ReleaseName.parseV1`). A change to any result needs a new version. Tidy existing files… lists torrents on older rules whose files would move, also replacing a detected show folder that has a site's name in it, and stores today's version.

**Everything else** (and all of rules 1): below its destination, sorting folder and show folder, a torrent's files keep a folder only if it tells something its parent and its files don't (`TidyPaths.plan`, used by `Placement` for every location):
1. The category folder and the show folder always stay.
2. A single episode drops TorBox's torrent folder and sits in `Season NN` (D-137).
3. (Rules 1.) A one-season pack's folder is dropped when it only restates the show, year and season plus release facts every episode's name carries (resolution, source, codec, HDR, audio, group, edition); its episodes then sit in `Season NN`. A pack folder with facts the names lack (`ATLA S02 (2022, 720p)/1.mp4`) stays, directly in the show folder, and so does a multi-season pack's.
4. A folder holding a single file whose name starts with the folder's name is dropped, in every category (a single episode's inner `<release>/<release>.mkv`, a one-file movie as `Movies/<file>`).
5. In Shows and Movies, subtitle folders (`Subs`, `Sub`, `srt`, `Subtitles`) beside videos are flattened: the subtitles sit next to the videos.
6. `Sample`, `Extras`, `Featurettes` and similar folders always stay; Other keeps TorBox's folders except rule 4.
7. A step that would put two files at the same path is left out for that torrent. Since rules 2, a torrent whose files would lose a word this way keeps its folders.

Decided with the category (`torrent_category.tidy`, schema 12): on for a torrent with nothing started when its first file downloads; rows from before 0.7.29 read undecided and are tidied only while nothing of the torrent has started, so files on disk never move by themselves. Tidy existing files… turns it on for the torrents it moves. The breadcrumb's TorBox group shows a file's tidied path ("from TorBox, tidied"); folders show TorBox's names. With Clean names on, a file row adds line 3, "saved: <name on disk>" or "saves as: <name on disk>". `TidyPathsTest` and `TidyShowsTest` cover the rules.

## Smart rename (D-143)
An episode whose file name doesn't say which episode of which show it is (`ATLA S02 (2022, 720p)/1 - Pilot.mp4`) can get a name players read: `{title} S{season}E{episode}`, then the rest of the old name word for word, without the number and title now in front: `ATLA S02E01 Pilot.mp4`. What the folders say goes on the season folder (Tidy paths), not into the name. The title is the show folder's (without the year), the season the name's, its folders', the torrent's or its `Season NN`, the episode the name's: `E01`, `1x01`, a leading number (`1.mp4`, `01 - Title.mkv`), `Ep.01`, `S2 Ep 05`, `S6 - 01`. A number after the show's name (`Show - 39`) may count across seasons, so it is used only when that folder's numbers start at 0 or 1. A subtitle, .nfo or picture with a video's stem (a language tag may follow) or its number gets the video's new stem: `1.en.srt` → `ATLA S02E01.en.srt`. Names that already say which episode of which show stay, and when no file can get a new name nothing is asked. Shows only, files not started only (`SmartRename.suggest`, `SmartRenameTest`).
- **Setting** Settings → Tidy paths → Smart rename: **Ask** (default) · **Always** · **Never** (`smartRename`, meta `smart_rename`, session; set on the device that downloads).
- **Ask:** after files are queued on this device, a review lists old → new per file, ticked when safe (no episode number or two files that would meet start unticked and say why): **Rename N**, **Keep names** (both stored, not asked again for that torrent), **Not now** (asked next time). **Always:** stored at once and said ("Smart rename: N file(s) of … get clearer names"); a host also renames, right before a torrent's first file, what attached devices queued.
- **Stored** in `file_name` (schema 13: torrent key, TorBox path, name, source; a row with path "" holds the torrent's decision), read by `Placement` (`Resolved.renamed`) before tidy paths (`Season 02 [720p]/ATLA S02E01.mp4`). Carried in the queue backup (version 7) and synced (stream `name`).
