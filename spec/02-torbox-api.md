# TorBox API

Base URL `https://api.torbox.app/v1/api/`. Responses wrap their payload in `data` (plus `success`, `detail`). Unless a line says otherwise, field and parameter names here come from third-party SDKs and docs, not from a real response, and are UNVERIFIED (listed in `status.md`).

## Auth
- `Authorization: Bearer <key>` header on every call that accepts it.
- `torrents/requestdl` takes the key as the `token` query parameter, so its URL contains the key. Such URLs are redacted before they reach any log, error message or crash report. OkHttp's logging interceptor is never enabled for these calls.

## Endpoints used
| Use | Call | Notes |
|---|---|---|
| Account info | `GET user/me` | Fields `id`, `email`, `auth_id`, `plan` (0 Free, 1 Essential, 2 Pro, 3 Standard), `premium_expires_at`, `created_at`. Used for key checks and profile labels. |
| Library | `GET torrents/mylist` | Query `offset`, `limit` (default 1000), `bypass_cache`, `id`. Items: `id`, `name`, `created_at`, `size`, `download_finished`, `download_state`, `files[]`. Files: `id`, `name` (includes the torrent folder prefix), `short_name`, `size`, `mimetype`. The server refreshes this list about every 600 s unless forced. |
| Download link | `GET torrents/requestdl` | Query `token`, `torrent_id`, `file_id`, `zip_link`, `redirect`. Without redirect, `data` is the URL. Links are valid about 3 hours. |
| Add torrent | `POST torrents/createtorrent` | Multipart: `magnet` or `file`, optional `name`, `seed` (1 auto, 2 yes, 3 no), `allow_zip`. Returns `torrent_id`, `name`, `hash`, `auth_id`. May answer "Found Cached Torrent". |
| Delete torrent | `POST torrents/controltorrent` | JSON `{"torrent_id": N, "operation": "delete"}`. Other operations: `reannounce`, `pause`, `resume`; `all` flag. |

## Paging and errors
- The library is fetched page by page until a short page. A refresh never assumes one response holds everything.
- Error codes seen in SDKs: `MONTHLY_LIMIT`, `COOLDOWN_LIMIT`, `ACTIVE_LIMIT`. Each is shown to the user in plain words. A 401 means the key was rejected (`03-accounts-onboarding.md`).

## Verifying
`tools/api-shape.fish` (to be written in v0.1) prints field names and types from a real response, never values or the key, wrapped in `tmark` / `tgrab` for pasting back. Each confirmed field moves out of `status.md`.
