# In-app updates

Planned, not built yet (D-042, D-043). The updater is apkdelta's method ported to Kotlin, so any device can update itself.

## Finding a release
- One request, `GET https://api.github.com/repos/koedx/tbdm/releases?per_page=30`, without a token. (`releases/latest` ignores pre-releases, and every build is one.) The newest `dev-<sha7>-run<N>` by run number whose asset `tbdm-*.apk` has a SHA-256 digest wins, the same rule as apkdelta. UNVERIFIED: conditional requests (`If-None-Match` with the saved ETag) that answer 304 don't count against the rate limit.
- Unauthenticated requests are limited to 60 an hour per IP address, shared with anyone else behind the same address. The app reads `X-RateLimit-Remaining` and `X-RateLimit-Reset` from every answer and treats them as the truth.
- Downloading the APK (release asset URL, range requests) is not an API call and does not count.

## Silent checks and their limits
- A silent check only looks; it never downloads or installs. If a newer build exists it shows a banner and a notification ("Update available: 0.4.3"), and the user starts the update.
- Limits, all kept across restarts: at least **15 minutes between silent checks** (tbsc), at most **10 silent checks in any rolling hour**, and no silent check while the last answer said fewer than 15 requests remain. Rapid app switching or repeated opens while testing therefore cost one request per 15 minutes at most.
- The manual **Check now** button is always available, ignores the minimum gap and the silent cap, and only stops when the server says the limit is used up, naming the reset time ("limit reached; try again at 01:50").
- Silent checks need a connection and are never an up-front gate.

## Schedule (Settings → Updates)
- Choices: **On open** (default; limited as above), **Daily**, **Weekly**, **Never** (manual only). Daily and weekly run in the background as periodic work that needs a connection and is skipped on low battery.
- Settings also shows the last check (UTC), its result, the remaining requests and the next scheduled check.

## Install
- The delta download and install design follows apkdelta: the app's own installed APK is the seed, only changed byte ranges are fetched, the bytes stream into a `PackageInstaller` session (no temp file), the SHA-256 is verified before the session commits, and free space is checked first. Progress is shown (bytes, speed, time left). A run in progress is paused first and resumes afterwards.
- Android asks for confirmation on every update on Android 10 and 11; the first time it also asks to allow installs from this app.
