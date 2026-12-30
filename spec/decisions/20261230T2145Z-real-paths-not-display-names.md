---
supersedes: []
---
# Paths on disk come from TorBox's own file path, never the display name
What: 0.7.44. Queueing from the Library stored the row's path, which starts with the torrent's display name; it now stores TorBox's path (`TreePaths.real`, applied in `enqueueToDownload`). Jobs not started and saved records are corrected at start (`correctPaths`). Started and finished files keep their place until Tidy existing files… moves them; it now lists them in every category (`ShowChoice.pathsOnly`, `OrganizeTorrent.sorted`). Files for another device, private ones included, are sent under TorBox's path too. The details pane shows the path on disk for folders and torrents, not only files.
Why: User (2026-12-30): a pack's files sat below a folder with TorBox's display name, over 200 characters of language tags, with the real folder inside it. Tidy paths and smart rename look files up by TorBox's path, so they did nothing for every torrent whose display name differs from its folder. Moving finished files by itself was rejected: files on disk move only when asked.
Limits: files whose finished jobs were cleared from the queue aren't seen by Tidy existing files…, as before. Downloads in progress finish at their old place.
Self-check: no self-check; `TidyShowsTest` and `BreadcrumbTest` cover it. `SessionParity`: no new screen, operation or table. No new setting.
