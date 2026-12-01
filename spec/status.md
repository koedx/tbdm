# Status

Spec version 0.1.0 · Revision date 2026-11-27. v0.1 checked on the tablet by the user 2026-12-01 (app v0.0.5). v0.2 built as app v0.2.0 (2026-12-01): fzf filter, tri-state marking, queue screen, cache schema 2. Next: v0.3 (downloads). Torrent `created_at` (added to the account) vs `cached_at` (first cached by TorBox) confirmed on 2026-12-01: for 4 torrents `cached_at` was days to months earlier. TorBox fields for `user/me`, `mylist` and `requestdl`, and Range resume on the download server, confirmed against a real response on 2026-11-27. Next: v0.1 (`00-index.md`, Phases).

## UNVERIFIED claims
- The fzf port ranks like real fzf beyond the cases in `FzfTest` (pending the tablet comparison).
- `mylist` paging with `offset` / `limit` (default 1000) and `bypass_cache` applies to torrents.
- The torrent list is refreshed server-side about every 600 s unless forced.
- `requestdl` links are valid about 3 hours.
- `user/me` `plan` numbering (0 Free, 1 Essential, 2 Pro, 3 Standard); `user/me` is cheap enough for key checks.
- `createtorrent` takes multipart `magnet` or `file`, `name`, `seed`, `allow_zip`, and returns `torrent_id`, `hash`.
- `controltorrent` takes JSON `torrent_id` and `operation: "delete"`.
- The exact URL of TorBox's API key page.
- On API 29, legacy storage plus `WRITE_EXTERNAL_STORAGE` is enough to write and resume files under `Download/torbox` on the tablet.

## Open questions
- Room schema 2 JSON must be committed from the CI artifact (`room-schemas`) before schema 3, as schema 1 was. This session can't download CI artifacts.
- Real fzf's ranking for the fixture list (`tools/fzf-compare.fish`) not yet captured.
- Not yet checked on the tablet: onboarding, storage access on API 29, refresh, tree.
