# Torrent management

## Add torrent screen
- Reached from **Add torrent** in the top app bar, and opened directly by Android when you:
  - tap a `magnet:` link anywhere;
  - open a `.torrent` file;
  - share either to TBxDM.
- Inputs: a magnet field with Paste, a **Choose .torrent file** button (system file picker), an optional name, and a seeding choice (auto / yes / no).
- **Add** calls `createtorrent` (online only; offline, the button is disabled and says why). The result says whether TorBox found it cached, or why it was refused (for example an active-torrent limit). A library refresh follows.
- Several magnets pasted at once (one per line) are added one by one, with i/N progress and a result list.

## Delete torrent
- From a torrent row's actions. A confirmation dialog shows the torrent's name, size and file count, and says that files already downloaded to this device are kept.
- If any of its files are queued, the dialog says how many will leave the queue.
- **Delete** calls `controltorrent` with `operation: delete` (online only). On success the torrent leaves the cache and the queue.
- A torrent that is downloading right now can't be deleted until its download is stopped; the dialog says so.
