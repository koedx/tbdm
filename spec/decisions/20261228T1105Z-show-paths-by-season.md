---
supersedes: []
---
# Show paths by season, and versioned tidy rules
What: 0.7.36. (1) A show whose episode names carry season and episode is laid out as `Show/Season NN/file`, whatever folders the torrent had (`TidyShows`). (2) Subtitles, samples and other loose files get their video's or torrent's name in front, since torrents share a season folder. (3) A site's name in front of a release name is left out before parsing. (4) A pack whose name has no season takes the show its episodes agree on. (5) The tidy rules have a version per torrent (`tidyRules`, schema 14, queue backup 8); the first rules stay in code unchanged. Tidy existing files… offers the move to the new ones.
Why: User (2026-12-28): smart/tidy names make a mess and create excessive nesting. Found by running the code on typical names: `Andor/Season 01/Season 1`, three folders for multi-season packs, a pack folder kept for a single missing tag, shows called "www UIndex org - …", and every Silo episode's `2_English.srt` at one path (reported as a conflict, or as already downloaded when the sizes match). The version is needed because a file's place is worked out again each time: new rules alone would lose track of files on disk.
Limits: a pack's tags missing from its episode names (10bit, Atmos) are no longer on disk, only in the app. Shows numbered without a season (`Frieren - 05`) and movie folders are as before.
Self-check: `show-folders` counts shows still on older rules. `TidyShowsTest` covers the layout and pins the first rules. `SessionParity`: no new screen, operation or table; the new column syncs with its row. No new setting.
Supersedes: D-142's rules 3 and 5 for these shows, and D-137's "a season pack keeps its torrent folder".
