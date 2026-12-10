# TorBox API

Base URL `https://api.torbox.app/v1/api/`. Responses wrap their payload in `data` (plus `success`, `detail`). Items marked *(confirmed 2026-11-27)* were checked against a real response from the user's account (`user/me`, `torrents/mylist`, `requestdl`). Everything else comes from third-party SDKs and docs and is UNVERIFIED (listed in `status.md`).

## Auth
- `Authorization: Bearer <key>` header on every call that accepts it; works for `user/me` and `torrents/mylist` *(confirmed 2026-11-27)*.
- `torrents/requestdl` takes the key as the `token` query parameter, so its URL contains the key. Such URLs are redacted before they reach any log, error message or crash report. OkHttp's logging interceptor is never enabled for these calls.

## Endpoints used
| Use | Call | Notes |
|---|---|---|
| Account info | `GET user/me` | *(confirmed 2026-11-27)* `id` (number), `email`, `auth_id`, `plan` (number), `premium_expires_at`, `is_subscribed`, `cooldown_until`, `created_at` (strings unless noted). Used for key checks and profile labels. Plan numbering (0 Free, 1 Essential, 2 Pro, 3 Standard) is UNVERIFIED. |
| Library | `GET torrents/mylist` | Query `offset`, `limit` (default 1000), `bypass_cache`, `id`. *(confirmed 2026-11-27)* Items: `id` (number), `hash`, `magnet` (null seen), `name`, `size` (number), `created_at` (when added to this account), `cached_at` (when TorBox first cached it; confirmed 2026-12-01 as earlier than `created_at` for already-cached torrents), `updated_at`, `download_state`, `download_finished`, `download_present`, `progress`, `cached`, `files[]`. Files: `id` (number), `name` (includes the torrent folder prefix, e.g. `Torrent Name/Subs/x.srt`), `short_name` (bare filename), `size` (number), `mimetype`, `hash`, `absolute_path`, `md5` (null seen). Paging params and the server refresh interval are UNVERIFIED: the server refreshes this list about every 600 s unless forced. |
| Download link | `GET torrents/requestdl` | Query `token`, `torrent_id`, `file_id`, `zip_link`, `redirect`. Without redirect, `data` is the URL *(confirmed 2026-11-27)*. The download server sends `Accept-Ranges: bytes` and answers `Range: bytes=0-0` with `206 Partial Content` and `Content-Range: bytes 0-0/<total>` *(confirmed 2026-11-27)*. Links are valid about 3 hours (UNVERIFIED). |
| Add torrent | `POST torrents/createtorrent` | Multipart: `magnet` or `file`, optional `name`, `seed` (1 auto, 2 yes, 3 no), `allow_zip`. Returns `torrent_id`, `name`, `hash`, `auth_id`. May answer "Found Cached Torrent" in `detail`, which TBxDM shows. |
| Export magnet | `GET torrents/exportdata` | Query `torrent_id`, `type` (`magnet` or `file`). `magnet`: `data` is the magnet. Docs say "not compatible with cached downloads" (UNVERIFIED); used only best-effort before archiving. |
| Delete torrent | `POST torrents/controltorrent` | JSON `{"torrent_id": N, "operation": "delete"}`. Other operations: `reannounce`, `pause`, `resume`; `all` flag. |

## Paging and errors
- The library is fetched page by page until a short page. A refresh never assumes one response holds everything.
- Error codes seen in SDKs: `MONTHLY_LIMIT`, `COOLDOWN_LIMIT`, `ACTIVE_LIMIT`. Each is shown to the user in plain words. A 401 means the key was rejected (`03-accounts-onboarding.md`).

## Verifying
`tools/api-shape.fish` (to be written in v0.1) prints field names and types from a real response, never values or the key, wrapped in `tmark` / `tgrab` for pasting back. Each confirmed field moves out of `status.md`.
