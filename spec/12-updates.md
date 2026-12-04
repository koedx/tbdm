# In-app updates

Built in 0.4.3 (D-042, D-043, D-044). The updater is apkdelta's method ported to Kotlin, so any device can update itself. Code: `update/` and `ui/update/`.

## Finding a release
- One request, `GET https://api.github.com/repos/koedx/tbdm/releases?per_page=30`, without a token. (`releases/latest` ignores pre-releases, and every build is one.) The newest `dev-<sha7>-run<N>` by run number whose asset `tbdm-*.apk` has a SHA-256 digest wins, the same rule as apkdelta. UNVERIFIED: conditional requests (`If-None-Match` with the saved ETag) that answer 304 don't count against the rate limit.
- Unauthenticated requests are limited to 60 an hour per IP address, shared with anyone else behind the same address. The app reads `X-RateLimit-Remaining` and `X-RateLimit-Reset` from every answer and treats them as the truth.
- Downloading the APK (release asset URL, range requests) is not an API call and does not count.

## Silent checks and their limits
- A silent check only looks; it never downloads or installs. If a newer build exists the library screen shows a banner ("Update available: 0.4.3 (build 20)") and the user starts the update from Settings → Updates (⋮ menu). There is no notification: silent checks happen when the app opens, so the user is already looking at it (D-044).
- Limits, all kept across restarts: at least **15 minutes between silent checks** (tbsc), at most **10 silent checks in any rolling hour**, and no silent check while the last answer said fewer than 15 requests remain. Rapid app switching or repeated opens while testing therefore cost one request per 15 minutes at most.
- The manual **Check now** button is always available, ignores the minimum gap and the silent cap, and only stops when the server says the limit is used up, naming the reset time ("limit reached; try again at 01:50").
- Silent checks need a connection and are never an up-front gate.

## Schedule (Settings → Updates)
- Choices: **On open** (default; limited as above), **Daily**, **Weekly**, **Never** (manual only). Daily and weekly mean at most one automatic check per day or week, made when the app is opened; nothing runs in the background (D-044). A check is made on a real start of the app, not on rotation.
- Settings → Updates also shows the installed build, the newest one found, the last check (local time) and its result, and GitHub's remaining requests with the reset time.

## Install
- The delta download and install design follows apkdelta: the app's own installed APK is the seed (`applicationInfo.sourceDir`), the new APK's zip layout is read with two small range requests, unchanged zip entries of 64 KiB or more are copied from the seed and everything else is fetched with one range request per piece, retried up to 5 times. The bytes stream into a `PackageInstaller` session (no temp file) while a SHA-256 is computed; the session is committed only if it equals the digest GitHub reports, else it is abandoned. A delta that doesn't verify is retried once as a whole-file download. An interrupted download restarts (the delta is a few MB); the session isn't resumed.
- Free space is checked first (APK size plus 32 MiB). Progress counts only bytes fetched over the network: bytes, speed, time left.
- A running download is paused first (the same pause as the notification's); after the update the user presses Resume, and the reconcile scan fixes job states.
- The build knows its CI run number (`BuildConfig.BUILD_RUN`, from `GITHUB_RUN_NUMBER`; 0 for local builds). A release is newer when its run number is higher; builds without one compare version names.
- Android asks for confirmation on every update on Android 10 and 11; the first time it also asks to allow installs from this app.
- While an install runs, one notification (channel "Update progress") follows it (D-048): planning, then "Updating TBxDM · 42%" with speed, time left and a Cancel button, then "TBxDM update ready" (tap to reopen Android's confirmation screen if it didn't appear), "Android needs your OK to update" (tap opens the Android setting) or a failure with the reason. Silent and manual checks never show one. The updated notification below replaces it after a successful update. Needs the notification permission (Android 13+).
- Android stops the app while it replaces it and doesn't reopen it, and an app can't open its own screen from the background (Android 10+). So the new version posts a notification, "TBxDM updated to 0.4.6 · tap to open", from a `MY_PACKAGE_REPLACED` receiver (D-046). It appears only after an update the app started itself, never after an adb or apkdelta install. On Android 13+ it needs the notification permission the app already asks for at the first download.
