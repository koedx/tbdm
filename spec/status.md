# Status

Spec version 0.1.0 · Revision date 2026-11-27. Spec only; no code yet. TorBox fields for `user/me`, `mylist` and `requestdl` confirmed against a real response on 2026-11-27. Next: v0.1 (`00-index.md`, Phases).

## UNVERIFIED claims
- `mylist` paging with `offset` / `limit` (default 1000) and `bypass_cache` applies to torrents.
- The torrent list is refreshed server-side about every 600 s unless forced.
- `requestdl` links are valid about 3 hours.
- `user/me` `plan` numbering (0 Free, 1 Essential, 2 Pro, 3 Standard); `user/me` is cheap enough for key checks.
- `createtorrent` takes multipart `magnet` or `file`, `name`, `seed`, `allow_zip`, and returns `torrent_id`, `hash`.
- `controltorrent` takes JSON `torrent_id` and `operation: "delete"`.
- The exact URL of TorBox's API key page.
- On API 29, legacy storage plus `WRITE_EXTERNAL_STORAGE` is enough to write and resume files under `Download/torbox` on the tablet.
- TorBox's download servers answer `Range` requests with 206 and a correct `Content-Range` total (headers are present; status and values not yet captured).

## Open questions
- None from the user at present.
