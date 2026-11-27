# Status

Spec version 0.1.0 · Revision date 2026-11-27. Spec only; no code yet. Next: v0.1 (`00-index.md`, Phases).

## UNVERIFIED claims
- TorBox `torrents/mylist` uses Bearer auth (documented for `usenet/mylist` only).
- `mylist` item fields `id`, `name`, `created_at`, `size`, `download_finished`, `download_state`, `files`; file fields `id`, `name`, `short_name`, `size`, `mimetype`.
- A torrent file's `name` includes the torrent folder prefix and `short_name` is the bare filename (shown for usenet).
- `mylist` paging with `offset` / `limit` (default 1000) and `bypass_cache` applies to torrents.
- The torrent list is refreshed server-side about every 600 s unless forced.
- `requestdl` without redirect returns the URL in `data`; links are valid about 3 hours.
- `user/me` returns `id`, `email`, `auth_id`, `plan`; it is cheap enough for key checks.
- `createtorrent` takes multipart `magnet` or `file`, `name`, `seed`, `allow_zip`, and returns `torrent_id`, `hash`.
- `controltorrent` takes JSON `torrent_id` and `operation: "delete"`.
- The exact URL of TorBox's API key page.
- On API 29, legacy storage plus `WRITE_EXTERNAL_STORAGE` is enough to write and resume files under `Download/torbox` on the tablet.
- TorBox's download servers honour `Range` requests with 206 and a correct `Content-Range` total.

## Open questions
- None from the user at present.
