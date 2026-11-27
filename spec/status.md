# Status

Spec version 0.1.0 · Revision date 2026-11-27. v0.1 is built (app v0.0.5, 2026-11-27): onboarding, Keystore key storage, Room cache with background refresh, library tree. Next: v0.2 (filter, marking, queue). TorBox fields for `user/me`, `mylist` and `requestdl`, and Range resume on the download server, confirmed against a real response on 2026-11-27. Next: v0.1 (`00-index.md`, Phases).

## UNVERIFIED claims
- `mylist` paging with `offset` / `limit` (default 1000) and `bypass_cache` applies to torrents.
- The torrent list is refreshed server-side about every 600 s unless forced.
- `requestdl` links are valid about 3 hours.
- `user/me` `plan` numbering (0 Free, 1 Essential, 2 Pro, 3 Standard); `user/me` is cheap enough for key checks.
- `createtorrent` takes multipart `magnet` or `file`, `name`, `seed`, `allow_zip`, and returns `torrent_id`, `hash`.
- `controltorrent` takes JSON `torrent_id` and `operation: "delete"`.
- The exact URL of TorBox's API key page.
- On API 29, legacy storage plus `WRITE_EXTERNAL_STORAGE` is enough to write and resume files under `Download/torbox` on the tablet.

## Open questions
- Room schema v1 JSON is uploaded by CI (`room-schemas` artifact) but not yet committed under `app/schemas/`; it must be committed before the first schema change (v0.2 adds marks and queue), or the migration can't be generated. This session can't download CI artifacts.
- Not yet checked on the tablet: onboarding, storage access on API 29, refresh, tree.
