# Changelog

Changes to tbdm (TBxDM), the TorBox download manager. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions are semantic. Each section
starts with its highlights; changes land in Unreleased with the commit that makes them
(softfog spec `04-changelog.md`).

## [Unreleased]

### Highlights
- A second look for the bars at the bottom, Settings → Display → Bar style → Pill: the four views in a pill between ☰ and +, with the number of downloads as a badge, and round buttons above it, of which Search grows into the filter field and stands right above the keyboard while you type. Standard stays the default
- Files no longer get an extra folder with TorBox's long display name (some hold a whole list of language tags, {TagsL1;…}), and tidy names and smart rename now work for those torrents. Library ⋮ → Tidy existing files… moves the ones already downloaded, movies too
- Show rules have their own screen, Settings → Tidy paths → Show rules: see what each one matches, drag them into order, and test or build them. Test shows live what a pattern does to your library, with each part in colour; Build writes the pattern from a real name when you tap what each piece is; Explain and Reference say what the signs mean. Mark names that must or must not match, and TBxDM tells you when a rule no longer does that. A pattern that could hang the app is refused
- TBxDM's own backups are in one hidden folder, torbox/.tbdm, instead of loose in the download folder, so they aren't deleted by accident. The Archive gets a second copy in your default folder when that is on a card, and a missing copy is written again when TBxDM starts. The old files go once the new ones are written
- Updates from inside the app download only what really changed, about 1 MB instead of 5.5 MB, starting with the first update after this version (SoftFog Core 0.10.0)
- Shows are tidier on disk, and no tag is lost: every episode goes to Show › Season 01 [1080p WEB-DL x265] › file, also from packs with several seasons or a folder per season inside. Tags that every episode repeats are written once, on the season folder; a tag only one episode has stays in its name
- Smart rename puts the show, season and episode in front and keeps the rest of the old name word for word. It no longer asks when there is nothing it can rename
- Every tidied or renamed file is listed with its original name in tidy-names.txt, in the show's folder (or Movies). ↶ Restore original names… in a torrent's details puts the originals back
- Relink finds files you renamed or moved outside TBxDM: when no name matches, it compares their content, without reading whole videos
- A website in front of a torrent's name ("www.UIndex.org - …") is no longer taken for the show's name, in folders or in clean names
- Subtitles are named after their episode (Show.S02E01.2_English.srt), so players find them and two episodes' subtitles no longer clash in a season folder
- Files already downloaded stay where they are. Library ⋮ → Tidy existing files… lists the ones the new rules would move
- Files you add go to your default folder when the card they were set to go to is out, also files never saved before. TBxDM says so, and asks Android which cards are in
- Self-check shows every check from the start, which one is running and how far along it is, and fills in results as they are found, also for the host
- The storage test waits a moment for the right file size after a write, and says whether the data is really there when the size stays wrong
- Move to… → Default folder goes through when a busy card doesn't answer and no file has to move
- Settings → About → "Install updates silently with Shizuku", also for the host while attached, with Shizuku's state there. Updating a host says whether someone has to tap Update on it, and why
- Move to… no longer sticks on "Checking…": sending jobs back to the default folder skips the write test when no file moves, and storage that doesn't answer within 20 s is reported with nothing changed
- Downloading files again after swapping SD cards: they go to your default folder when their old card isn't attached, and TBxDM says so. A card that is out shows as "not attached" instead of a wrong free space figure, and Start names it
- Copy a torrent's magnet link or hash from the Library: open its details and tap the copy icon, or select torrents and use ⋮ (several copy one per line). Paste them into Add torrent to add them to another account
- Saved follows the Library's Names choice: with Clean names, torrents and files show their clean names and the facts left out, as in the Library, and a file's name on disk is on its own line ("saved: …"), also after a smart rename. Places stay the sections and folder lines still show where each file really is
- Seamless updates: a download interrupted by an update picks up at the same file and byte as soon as the new version is installed, without opening the app. With Shizuku running, About → Updates → "Install silently with Shizuku" installs updates without Android's confirmation, and apd now pauses downloads for its installs too
- Saved and History show the version in their footer, like Library and Transfers (tap it for About)
- Saved: each storage place folds away with its torrents (chevron, tap the header); Rename / Remove moved to a ⋮ on the header.
- Downloads start only when you started them: after an update TBxDM resumes only the run that the update itself paused, and only once the new version is really installed. After a failed install, a crash or an install with apd, the queue waits for Start
- Saved: tap a file for its details: Open (in your default app for it), Open with… (pick the app every time), Share, Relink or Forget. Selected files can be shared together
- Smart rename: when you queue episodes named only "1.mp4" inside a folder like "ATLA S02 (2022, 720p)", TBxDM offers "ATLA S02E01 720p.mp4" (old → new, each ticked), and subtitles follow their video. Their folder then has nothing left to say, so the episodes go straight into Season 02. Settings → Tidy paths → Smart rename: Ask, Always or Never
- Tidy paths: new downloads keep only folders that mean something. A single episode no longer sits in an extra folder named like its file, a one-file movie goes straight into Movies, a season pack whose folder only repeats what its episode names say goes into Season NN, and subtitles in a Subs folder sit next to their video. Files already downloaded stay where they are
- Library ⋮ → Tidy existing files… (was Organize Shows…) also lists shows already in their show folder whose paths would get tidier, and moves them after you review
- Settings has a Tidy paths section with Sort into Shows, Movies, Audiobooks and One folder per show; "smart folders" are now called show rules
- With clean names on, a file row's third line says the name it has on disk ("saved: …" or "saves as: …")
- History counts data when it was downloaded: a file fetched over several sessions shows on each day it downloaded, not all at once when it finished
- A file downloaded in several sessions is one line in History with its total time, "in N sessions", and the average over all of them; tap it to see each session and how it ended (paused, connection lost, …). Reconnects a few seconds apart are one line, and tiny tries fold into "+ N short tries"
- History lists files that haven't finished yet, with how far they got
- Active rows now read like Completed rows: name, size, state, then one line saying which folder the file goes to (shown only when it differs from the row above). The full TorBox path is gone from the row; tap the folder line for the full path and Copy
- File names and paths wrap instead of being cut short with "…", everywhere
- Saved shows the folder each torrent's files are in, starting at ⌂
- The storage bar and the download progress bar now line up, both under their text
- In the details, a show without a show folder says why: not detected, show folders off, own folder, or kept as it was. Torrents from before show folders with nothing downloaded yet now get a show folder like new ones
- The Diagnostics log shows a date header per day that stays at the top while you scroll, and each line only its time and level (06:52:18 E …); long press a line for the stored UTC line and Copy line. Copy and Share keep the full UTC times
- Every Copy says it worked (on Android 13 and later, Android's own confirmation does)
- ☰ shows queue, battery and free space at the top, read when it opens; ⟳ reads them again
- Diagnostics → Power shows time to full while charging, and an estimate of time to empty during a download run
- The log no longer fills with "Couldn't read storage use … cancelled" errors
- Organize Shows… (Library ⋮): episodes you downloaded before show folders, or with them off, are listed by show with what would move; tick the shows you want and Organize moves them in and removes the folders left empty
- Library and Transfers show the storage your downloads use: "12.4 GiB free of 29.7 GiB · queue needs 3.1 GiB" with a slim bar that turns amber when little would be left and red when the queue won't fit. Tap it to change the download folder
- Completed rows show where each file is in one short line, starting at ⌂ (Shows › Severance (2022) › Season 02), only when it differs from the row above; tap it for the full path and Copy. Filter menu → Location: Short · Full · Off
- One folder per show: episodes added one at a time no longer each get their own folder. They go to Shows › Severance (2022) › Season 02, and season packs of the same show into Shows › Severance (2022). Torrents already started stay where they are
- Collect into show… (from the show folder in the details, or a selection's ⋮ menu): choose the show folder's name from {title}, {year}, {season} chips, see which torrents it collects, and edit the pattern behind it under Advanced. Kept as a smart folder, it collects new episodes that match too. Settings → One folder per show turns it off
- Attaching to a session no longer fails at once with "binding socket to network … EPERM" while a VPN such as SocksDroid is on: TBxDM then uses the default route. Whether the connection gets through is up to the VPN: if it doesn't, exclude TBxDM in the VPN's per-app list
- Sessions recognise a device by its key, not its address: when another phone shares its internet (and so takes the same address), TBxDM offers to pair with it instead of refusing it, and a phone you paired before is found at whatever address it has. A device whose clock is off no longer makes the connection fail as "expired"
- 0.7.20 crashed as soon as the Library appeared; 0.7.21 fixes it (D-134)
- Clean names: `Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv` shows as "S02E01 · Hello Ms Cobel" under "Severance S02", with 1080p, WEB-DL, H.265, DD+ 5.1 and FLUX on the line below. Nothing in the name is dropped: whatever the name leaves out is on that line. Sort menu → Names: Clean · Raw
- Settings → Name display: build your own torrent and file name templates from chips ({title}, {year}, {SxxEyy}, {res}, …) and see your library's names change as you type
- The filter menu has a Quality section: 2160p, 1080p, 720p and HDR, each Any · Only · Hide
- The small details sheet is now useful on its own: where the item saves (tap to change), its sorting folder, and Watched, instead of repeating the row. Expanded, its actions are a row of icons
- Changing where a folder or torrent saves can bring along the folders inside that had their own destination (ticked by default)
- Storage names in the breadcrumb are short, like "32G"
- Saved works as a catalog: a card that's out is simply "not attached", and a copy that isn't where it was recorded shows a calm "not found" (?) with Relink, not a red error. Red now means a download needs you
- The filter menu offers Any · Only · Hide for Saved, Attached, Watched, Queued and Not found, so you can show only what's on attached storage, hide what you've watched, and so on
- Move to… from a Library selection moves the files TBxDM can move and says how many of the selection that is
- Tap a row's saved label for "Where it is": each place with copies, whether it's attached, Relink, Move to… and Open in Saved
- Messages at the bottom can be swiped away and go after 4 seconds. Undo shows only when something leaves the screen (a job swiped away, Clear completed, Forget); ⊕ and ⊖, skip and Watched undo themselves in place, so they no longer cover the list with a message
- Sort shows the current order as its icon (AZ, ZA, newest, oldest, largest, smallest), and the menu lists all six, one tap each
- Library section headers also say what's saved and queued, with sizes
- ⓘ (details) moved to the bar at the bottom, beside the sheet it opens; on phones Expand all is in the filter menu
- The version in the footer opens About
- The breadcrumb is shorter: each storage's torbox folder is a ⌂, and a folder that is the default says "default" even if you picked it by hand. The sorting caption says auto, set, kept or off; a lock means it was fixed at the first download. The destination dialog has "Default folder (follows changes)"
- Saved keeps a file's record when you choose Download again, until the new copy has finished. Clearing Transfers or removing torrents never touches Saved, Watched or History
- Views keep their place more reliably when you switch between them: closed sections and opened groups stay as you left them
- History works like Android's Data usage: pick Day, Week, Month or Year, step back with ‹ › or a swipe, tap a bar to see that hour, day or month in the list below, and long press it to open it (a month opens as Month, a day as Day)
- The Library's details sheet is now your choice: ⓘ in the top bar turns it on or off, and it stays that way. When on, it opens small (one line) and you drag it up for everything; drag it down or tap × to turn it off. Tapping a row no longer opens it by itself. Saved's filter help is now a ? icon
- In the Library, the ⊕ of something partly queued or saved is now a filled disc, so it no longer looks like a plain ⊕
- Audiobooks split into many numbered MP3s (`Book - 01.mp3` … `Book - 54.mp3`) now sort into Audiobooks. If a torrent still lands in the wrong folder, tap its category in the details panel and use **Copy diagnostics** (or long-press the category): it copies what the sorting rules saw, ready to paste into a chat
- Sessions: queue your own files on another device. Select files in your Library, then ⋮ → Queue on another device…. Your TorBox key stays on your device; only download links are sent. Private (on by default) shows them on the other device as "Private · <your device>" and encrypts their names and the start and end of each file; get them back with Remote access → Private files → Find private files, then Unpack (no extra space needed). Export key… / Import key… there lets your other devices unpack too. Guests can now add, start, skip and remove their own jobs. Update both devices
- Easier to reach on a tablet: the filter, Sort and Expand all now sit at the bottom, above the download strip (Completed too). Each view keeps its place when you switch away and back. Add torrent moved to the top bar and the drawer, so nothing covers the last row any more
- Calmer screens: the filter looks like a search bar; on phones Sort and Expand all are in the filter menu; while you select, the selection bar takes the top bar's place; notices share one slot ("Next notice"); details open as a sheet you swipe away; numbers no longer jiggle as they change. Completed and Saved show where copies are inline and get the scrub handle. Saved lists the places you can open first, and while you filter, the best match first
- Sessions offline: while the phone can't be reached, queue changes, Watched, Saved marks, the speed limit and settings wait for it. When it's back, nothing is sent until you review them: each change shows what changed on the phone meanwhile (say, a file it already finished), and you send the ones you tick, drop the rest, or look first. Rows show "waiting to send" and the strip says how many wait. Things that need the phone's answer (moving files, removing torrents, Start) say they need it connected
- Library rows are calmer: the first line under the name is TorBox's facts, the second what TBxDM did with it, with a small glyph for where copies are (phone, SD card, another device; hollow when the card is out). The right edge has only ⊕ or ⊖; ⊕ is coloured when some files are already queued or saved
- Tapping ⊕ on something partly queued or saved asks first: only the new files by default, or also download again the ones saved elsewhere. Files saved here are never downloaded again
- The details panel shows where a file goes as one breadcrumb: tap the storage to change the folder, the category to change the sorting folder; long press for the full path and Copy
- Hide saved, Hide watched and By category moved into the filter (funnel) button at the end of the search field; it shows a dot and how many are hidden. Completed's Folders and Categories moved there too
- While filtering, categories follow the best match. Long lists get a scroll handle on the right edge to jump through them
- Watched rows dim only their title, so their details stay readable
- Add torrent no longer says part of a pasted magnet wasn't recognised when its name has spaces in it; the line now says what's ready to add, then anything skipped
- Saved has the Library's filter: type to find a saved file (fzf syntax, ⓘ for help)
- Library groups by categories from the start, and the sections run A to Z: Audiobooks, Movies, Shows, then Other
- Mark watched and Clear watched in the info panel act only on the selected files when some are selected
- Sessions: roles. When a device pairs, choose Owner (everything, for your own devices), Guest (sees the queue's progress, but not your file names, accounts, library, History or Saved) or Viewer (sees everything, changes nothing). Change it later in Remote access → Edit. Devices paired before keep Owner. Update both devices
- Sessions: progress, speed and time left no longer freeze after you disconnect and attach again. The strip shows the phone's version and warns when it differs from this device's; its colour is softer; in battery saver it says progress updates less often
- Expand all / Collapse all: one button in the top bar of Library, Completed (with Folders or Categories) and Saved
- ☰ ends with the version; tap it for About and updates (a dot when an update is offered)
- The account menu at the top of Library has Add account, so you don't need to go to Settings
- Several TorBox accounts: Settings → TorBox accounts → Add account. Tap the account name at the top of Library to switch; the Library, refresh, adding and removing torrents follow it, while Transfers, History and Saved show every account. All accounts share one queue, still one file at a time, each file downloading with its own account's key. While the queue mixes accounts, each job shows its account's letter in a coloured circle and chips filter by account. Change an account's letter or colour by tapping it in Settings; Remove forgets an account. In a session, the switcher lists the phone's accounts
- After an in-app update TBxDM tries to reopen by itself; if Android doesn't allow it, the "updated" notification pops up with an Open button. Diagnostics → Self-check → Installing updates says which it is on this device (SoftFog Core 0.8.0)
- ☰ opens by swiping right from the left edge too, like MiXplorer; swiping a job anywhere else still skips or removes it. The menu now also holds Storage, TorBox account, Diagnostics, Updates and Settings (Settings moved there from the ⋮ menus). Settings → Gestures turns the edge swipe or any job swipe off
- Sessions: update the phone from the tablet. Tap the session strip → Update Phone; the tablet shows the download, and the phone only needs one tap on Android's Update button. Update both devices to this version first
- Sessions can now do everything this device can: change where a torrent saves or its sorting folder, move jobs or change the default folder (with the same "move started files?" questions), add, remove and restore torrents, relink or forget saved copies, mark watched, and Undo. Folders are picked from the phone's own storage with a folder browser. Update both devices
- Sessions look like this device: open the phone from ☰ and you get the same Library, Transfers (Active and Completed, with sort, folders and categories), History, Saved, Diagnostics and Power screens, showing the phone's data. A strip at the top says whose data it is; tap it for the speed limit, Reconnect or Disconnect. The phone's data is kept on the tablet too, so it stays readable while the connection is down. Update both devices
- Sessions: ⋮ → Settings in an attached session changes the phone's speed limit, retries, sorting, battery saver, log detail and (when nothing would move) its download location from the tablet. Rows that need the phone itself say so
- Settings: ⋮ → Settings on every main view gathers speed limit, retries, sorting, battery saver, download location, storage access, notifications, remote access, Diagnostics and About on one page. Library's ⋮ is down to Speed limit and Settings
- Settings → TorBox accounts: test your API key, or replace it with a new one for the same account; the cache and queue stay. The "key rejected" banner opens Settings
- Hosting comes back on its own after the phone restarts or TBxDM updates, if it was on, so the tablet can attach without anyone opening the app on the phone. Stop hosting in the notification keeps it off
- Diagnostics → Self-check: 13 checks find what usually goes wrong (storage access, notifications, battery limits, update installs, folders that can't be written or renamed, free space, stale backups, leftover files, the API key, the connection, the queue, hosting) and offer a fix where Android allows one. Copy report gives a text you can paste. From another device in a session, remote Diagnostics → Self-check runs it on the host
- Downloads retry by themselves: a lost connection or a busy server waits a few seconds and resumes, up to 5 times with longer waits each time (Settings → Retries to change). A file that keeps failing is skipped for now and comes back as soon as another file downloads fine, so your queue order holds
- Offline? TBxDM notices at once, shows "You're offline" at the top and waits without wasting retries or battery, then carries on by itself when the connection is back. A library refresh that failed offline runs again too
- From another device in a session: the host's battery level in the session strip, its power records (Diagnostics → Power) and its battery saver icon
- Add torrents from TBxDM: + Add torrent takes magnet links, info hashes (several at once) or a .torrent file, and tapping a magnet link or opening a .torrent anywhere opens it too
- Remove torrents from TorBox, keeping a copy in the new Archive tab: its files, info hash and dates, so you can restore it later in one tap. TBxDM remembers when you first added each torrent, even after a restore
- Downloads use less battery: data is written to storage 1 MiB at a time, and with the screen off the notification and progress update far less often
- Battery saver: tap the battery icon at the top of Library or Transfers for overnight, set-and-forget downloads; the notification then updates once a minute and says so
- Diagnostics → Power: each download run records the battery and CPU it used, so runs can be compared
- The Library and Transfers footers show the build number beside the version, e.g. v0.6.9 (70) · 2026-12-11, so you can tell which install you're on without opening About
- SoftFog Core 0.7.0 (from 0.5.0): after allowing installs in Android's setting, one tap continues an update; leftover update files are cleaned up at startup
- Completed has Sort (finished or name, either way round), a Folders view that shows finished files under their torrents and folders, and a Categories view with Shows, Movies, Audiobooks and Other sections you can fold away. The Library has a Categories chip too
- Queue numbers now belong to files still to download: when #3 finishes, #4 and #5 become #3 and #4, and the next file you add is #5
- Library rows say "queued:", "saved:" and "missing:" in words instead of ↓ ✓ !, and each state has exactly one icon everywhere
- The library refreshes once when the app starts and when you ask, and does it quietly in the footer instead of with a bar and a message
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Fixed: moving finished files from Transfers (Move to…, a sorting folder, a new default folder) no longer makes the Library show them as missing; files moved by earlier versions are relinked on their own (D-086)
- Sessions: manage another device's TBxDM from this one, like tmux. Turn on Remote access → Host this session on the phone, then on the tablet open ☰ → Add session, compare the 6-digit code and accept. You get the phone's Transfers (start, pause, reorder, skip, remove), its library to queue from, and its Diagnostics log. Several devices can attach at once, and each change is announced
- Fixed: on some phones the queue backup couldn't be saved and the error repeated; it's now saved anyway, and the error shows once with where to look (D-079)
- Change the default download folder any time: ⋮ → Download location… offers each storage's Download/torbox (internal or SD card) or any folder, and can take every active job (and, if you like, completed files) along, after checking space and write access
- Transfers: select jobs and Move to… another folder or back to the default; jobs not saving to the default folder show where they go
- Auto-sorting: new downloads go into Shows, Movies, Audiobooks or Other folders, detected from the file names; change a torrent's folder in its info pane, or turn sorting off in ⋮. Files you already have stay where they are
- A finished file you moved or deleted outside TBxDM is no longer downloaded again on its own: it stays completed with ! so you can relink it, say where it is (another device, a card that's out) or download it again
- Saved: see where every offline copy is, on this device, on each SD card and on other devices; a card that's out never makes files look lost
- A saved file that went missing shows ! and can be relinked (Moved to…, Find it…), downloaded again or forgotten; its torrent's other missing files can follow in one go
- Hide saved and Hide watched chips in the Library leave exactly the next things to fetch
- Mark files watched (they stay marked until you clear them); watched rows are dimmed with an eye
- History: what you downloaded and how fast, by day, week, month and year, with a per-day chart
- Updates can't get stuck any more, and downloads paused for an update resume on their own; downloads you paused stay paused
- Transfers has Active and Completed tabs; Completed shows when each file finished, how long it took, its average and peak speed, and where it was saved
- Clear completed tidies Transfers with Undo; your download history is kept for the coming History view
- Updates now show what they save: the full APK size beside the much smaller download of only what changed
- What's new: tap ⓘ next to an available update to read its changes, including those of builds you skipped
- ⋮ → About: version, updates, What's new in this version, the full changelog and open-source licences
- Removing a partly downloaded file from the queue always asks first
- Folders show whether they are open or closed with standard › and ⌄ arrows

### Added
- Self-check (spec 21-self-check.md, D-105): checks with the decisions they cover, Fix buttons, Copy report, remote run (`selfCheck` request); a unit test keeps the checks, their spec table and the decision log in step
- + Add torrent sheet: magnets and info hashes (hex or base32) one per line, Paste, .torrent file picker, optional name, seeding Auto/Yes/No, i/N progress and a result per item; failed items stay for a retry (D-097)
- Magnet links, .torrent files and shares from other apps open the Add sheet (D-097)
- Remove from TorBox… (info panel, or the selection bar for whole torrents) with Keep a copy in Archive ticked by default; unticked it removes permanently and says so (D-097)
- Library → Archive tab: removed torrents with files, sizes, first added and archived dates; sort, filter, Restore, Copy magnet, Delete from Archive (D-100)
- tbdm-archive-<account>.json in Download/torbox keeps the Archive across reinstalls, offered for import when the Archive is empty (D-099)
- Battery saver icon in the Library and Transfers headers (D-096)
- Diagnostics → Power: battery saver, test switches and a power record for each run (D-095)
- Completed: Sort menu (Finished, Name; tap again to reverse), Folders and Categories chips; your choice is kept (D-090)
- Library: Categories chip with Shows, Movies, Audiobooks and Other sections, each with torrent, file and size counts; tap a header to fold it (D-091)
- Completed rows show the offline badge when the file is saved, like the Library
- A unit test keeps text glyphs (✓ ↓ ✗) out of the UI, so a state never gets a second symbol (D-088)
- ☰ Sessions drawer: This device, remembered hosts, Add session (tethering host, address, or a network scan) and Remote access (D-077)
- Remote access: host this session on port 47811, device name, who is attached (Disconnect), paired devices with nickname, note and Remove (D-075, D-076)
- Download location… in the Library ⋮ menu and a Default download folder card in Storage volumes, with free space for each storage (D-069)
- First-run setup picks the download folder from the same choices instead of a typed path
- The queue backup follows the default folder, and a backup on an SD card is found again after a reinstall
- Transfers → select jobs → Move to…: the default folder, a storage's Download/torbox or any folder; files on disk move along after space and write checks (D-070)
- A badge on Transfers rows that don't save to the default folder: an SD card or folder glyph and the folder's name
- Tap "Saving to …" in Transfers to change the default folder
- Changing the default folder always says how much data would move, with Don't move files to apply it only going forward (D-071)
- The queue backup is always kept on internal storage too, so taking out the SD card never leaves you without one
- A fixed download link to the newest build (`releases/download/latest/tbdm.apk`), linked from the README with install steps (D-068).
- Auto-sorting into Shows, Movies, Audiobooks and Other, on by default (Library ⋮ → Sort into Shows, Movies…). A torrent's folder is decided right before its first file downloads and then stays (D-066).
- "Where should this be saved?" has a one-tap choice per storage: its `Download/torbox` folder, created if needed (D-067).
- Info pane: "Sorted into" shows a torrent's folder and why; tap it to choose another (or none). Started or finished files can be moved along.
- Saved view: storage places (internal storage, each SD card by its id, other devices) with their saved files, here / away / missing, Forget with Undo, rename, remove, add another device (D-063).
- A new SD card is asked for a name once ("32 GB SD card").
- Files already at their destination with the right size count as saved, after each refresh and scan.
- Library ⋮ (while selecting) → Mark watched, Clear watched, Saved on… (for copies made elsewhere); the info pane has a Mark watched chip.
- SoftFog Core 0.3.0, the updater and About shared by every SoftFog app (D-056).
- Release notes on every build, written from this changelog and the build's commits.
- Update channels: Stable and Dev. tbdm has no stable release yet, so the first start of this build keeps you on Dev.
- Delta savings on the update card ("full APK 9.4 MiB · this update ≈ 1.3 MiB (86% less)"), during the download and in the "updated" notification.

### Changed
- Glyph rule (D-106): icons are welcome when each has one meaning app-wide; the self-check shows OK, Check, Problem and Info as icons
- Power records show the mode a run started with, flag changes during it, and add the network and average speed (D-101)
- Sessions: the host's power records and battery saver; remote log-detail chips say they set what is recorded from now on (D-102)
- Sessions: the strip shows the host's battery % and whether it is charging (D-103)
- A torrent's "added" date is when you first added it, kept across removal, restore and re-adding; the info panel also shows TorBox's date for the current copy (D-098)
- Downloads write 1 MiB at a time instead of every network read (D-093)
- With the screen off, the download notification updates every 15 s and the Library updates only the row that is downloading (D-094)
- Library row stats use words: "queued: 3 files · 1.1 GiB left · 42%", "saved: 5 files · 1.9 GiB", "missing: 1 file"; a file reads "queued", "paused · 42%", "saved on 32 GB SD card" (D-087)
- Completed reads "finished: Dec 7, 3:12 AM" instead of "✓ Dec 7"; the Storage volumes check says pass or fail; the folder chooser marks the current folder "(current)" (D-088)
- Only jobs still to download are numbered; a finished or skipped job gives up its number and the ones below move up. Download again or unskip puts a job at the end; Undo of a skip puts it back in its place. Queues from earlier builds are renumbered once (D-089)
- The library refreshes once per app start, after adding or deleting a torrent in TBxDM, and when you ask; reopening the app soon after uses the cache (D-092)
- Refreshing shows a small spinner and the page in the footer, then "+3 new, 1 removed" for a few seconds; no progress bar, no "Library up to date" message, and being offline only says "offline" in the footer (D-092)
- A new default download folder applies from the next file of a running download, not only from the next run
- Database schema 6 (torrents' sorting folders; automatic migration). The queue backup file keeps them too (version 4).
- Torrents with files already downloaded, partly downloaded, saved or in History before auto-sorting stay unsorted, so nothing moves or downloads again.
- A missing finished file stays in Completed with "Not at … any more" and a ! that opens Relink; jobs 0.5.8 had queued again for this go back to Completed (D-064).
- Relink can also record a copy as saved on another device or a card that's out, and name a new device there.
- Database schema 5 (storage places, saved copies, watched marks; automatic migration). The queue backup file also keeps them.
- The offline badge now means a recorded saved copy, with a small cloud-off mark when it's on a card that's out or another device.
- History view: period chips, totals, bytes per day, and the log grouped by year, month and week (D-062).
- An update pauses downloads for at most 8 seconds and never waits on a stuck one; paused downloads resume after the update (or if it's cancelled). Pausing a download stuck on a dead connection now stops it at once (D-060).
- The update card can reopen Android's confirmation or cancel while waiting for it (SoftFog Core 0.5.0).
- Update steps appear in Diagnostics under "Update".
- ⊕/⊖ and the expand arrow in the library sit further from the screen edges, so they are easier to tap.
- Transfers: Active and Completed tabs, no checkboxes (long press selects), selection per tab, Clear completed with Undo, swipe left on a completed file clears it (D-059).
- Every finished download is recorded in a download journal (database schema 4) for History.
- About and notifications say TBxDM.
- ⋮ → Updates is now ⋮ → About; the update banner on the library opens it.
- A download running when an update starts is paused first and resumes on its own if the update doesn't go ahead.
- A swipe or ⊖ on a partly downloaded file (or the one downloading now) asks before removing it (D-057).
- Folders and torrents always show their expand arrow (chevron icons), beside the queue position (D-057).

- SoftFog Core 0.4.0: About has no links to the source repository and shows no licence for tbdm (D-058).

### Removed
- tbdm's own updater code; its saved state and notification channels are cleaned up on the first start.

### Fixed
- 0.7.20 crashed on launch: the clean-names template pattern had a brace that Android's regex engine rejects, though the desktop engine the tests run on accepts it. Its braces, and two others in the name parser, are escaped, and a test now fails the build on any pattern Android would reject (D-134)
- Files moved by TBxDM keep their saved record: the record follows the file, so the Library, Transfers and Saved never show a `!` for a move the app made itself. Records left behind by earlier moves are repaired by the background scan (D-086)

## [0.5.0] - 2026-12-07

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Bottom navigation bar: Library, Transfers, History and Saved (the last two arrive in coming builds)
- Cleaner library rows: quick add ⊕ / remove ⊖, queue position chip, offline badge, added and cached dates
- Sort by name, date added or size, in either direction

### Added
- Long-press starts selection; tap toggles. Folders always ask before being added or removed.
- Tap a row's #position to move it in the queue.
- R8 mapping file attached to each release, for reading crash traces.

### Changed
- The progress fill shows only while a file is partly downloaded.

## [0.4.14] - 2026-12-05

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Drag to reorder the queue, swipe to skip or remove (with Undo), and a speed limit that applies live

## [0.4.13] - 2026-12-05

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Queue rows show the same progress fill as the library

## [0.4.12] - 2026-12-05

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Library | Queue dashboard, with queue selection: Move to top, Remove, Skip and Undo

## [0.4.11] - 2026-12-05

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Select first, then act: a command bar for selected files, standard icons and placement, and fzf filter help (ⓘ)

## [0.4.10] - 2026-12-05

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Fixed: Start did nothing (its preflight was cancelled before it ran)

## [0.4.9] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Diagnostics: an in-app log with adjustable detail, and long-press tools on Start

## [0.4.8] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- A notification follows an in-app update: progress, speed, time left and Cancel

## [0.4.7] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Destination rules, a folder picker, and moving files that have already started

## [0.4.6] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- After an in-app update, a notification offers to reopen tbdm

## [0.4.5] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Times are shown in the device's time zone

## [0.4.4] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Test build for the in-app updater

## [0.4.3] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- In-app updates with rate-limited checks, downloading only what changed

## [0.4.2] - 2026-12-04

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Fixed a crash at startup

## [0.4.1] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Android 11 and later write to the SD card directly with All files access

## [0.4.0] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Jobs stay until you remove them, a scan finds files already on disk, folders show their progress, and the queue is backed up

## [0.3.5] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Storage volumes check, and SD card writes through the system folder picker

## [0.3.4] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Pause and Resume switch the download notification in place

## [0.3.3] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Start, Pause and Resume with a progress strip on the library screen

## [0.3.2] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Pause and Resume, and a richer download notification

## [0.3.1] - 2026-12-03

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Calmer speed and time-left readings

## [0.3.0] - 2026-12-01

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- Downloads: one file at a time in queue order, resuming partial files

## [0.2.0] - 2026-12-01

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- fzf-style filter, marking files and folders, and the download queue

## [0.0.5] - 2026-11-27

### Highlights
- Safer pairing: the 6-digit code now includes fresh random numbers from both devices, exchanged commit-first, so nobody in between can make the codes match. Update both devices before pairing
- First usable build: TorBox sign-in with the key kept in the Android Keystore, a cached library that refreshes in the background, and the library tree
