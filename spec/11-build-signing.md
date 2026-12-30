# Build and signing

## Project layout
- Application id and root Kotlin package `app.softfog.tbdm` (chosen by the user; never change it without asking). Sub-packages (D-017): `api`, `data`, `secure`, `filter`, `download`, `ui.{tree,queue,onboarding,settings,addtorrent,theme}`. New ones are proposed to the user before use. The repository is `koedx/tbdm` (public since 2026-12-04, D-042).
- `:app` — the Compose app. Further modules only if a part has pure logic worth testing on the JVM alone (the fzf port is the likely first).
- `tools/` — fish scripts run on the tablet (API shape check, install helpers).

## Toolchain (same pins as amvc)
- Kotlin, Jetpack Compose (Material 3, stable), Room 2.8, DataStore, OkHttp 5, kotlinx.serialization, KSP.
- Android Gradle Plugin 9.5 with built-in Kotlin, Kotlin 2.4, Gradle 9.8, compileSdk and targetSdk 37, Java 17. Version catalog in `gradle/libs.versions.toml`.
- minSdk 29. Must run on API 30+ (`01-target-devices.md`).
- Release builds are shrunk with R8.
- No native code, so no ABI filter.

## CI (GitHub Actions, `android.yml`, modelled on amvc's)
- Two jobs run side by side: `checks` (unit tests, `lintDebug`) and `apk` (the signed release APK, and its size in the job summary). `publish` waits for both. `assembleRelease` doesn't lint again (`checkReleaseBuilds = false`).
- Passing checks leave an artifact `checks-passed-<git tree>` for 30 days. A push with exactly the same files (normally a merge of an up-to-date pull request) skips tests and lint; running the workflow by hand always does them. When `main` skips them, a job nothing waits for (`cache`) runs their tasks to save the Gradle cache that pull requests start from.
- Push to `main`: publishes a pre-release tagged `dev-<sha7>-run<N>` with `tbdm-<version>-<sha7>.apk`. The 10 newest are kept; older ones are deleted with their tags. A last job, `patches`, then adds update patches from the 9 older builds to the new release (koedx/apkdelta's reusable `release-patches.yml`, D-148); a push that cancels it leaves that build without patches, and apd falls back.
- Push to `main` also refreshes the pre-release `latest` (D-068): its one asset `tbdm.apk` is the same APK, so `https://github.com/koedx/tbdm/releases/download/latest/tbdm.apk` always downloads the newest build. The updater and apkdelta ignore it (tag and file name match neither).

## Install on the tablet
- `apd upgrade tbdm` (koedx/apkdelta's `apd`, which replaced the `apkdelta` command; `apps/tbdm.toml`): picks the highest run number, fetches the patch for the installed build when the release has one, else what changed or the full APK, verifies the release's SHA-256 digest, and installs over loopback adb. The repo is public, so apd needs no token for it.
- Fallback without apd: `gh release download <tag> -R koedx/tbdm`, then `adb -s emulator-5554 install -r`.
- Tag `v*`: publishes a normal release, which ObtainX can track.
- Pull requests build unsigned.
- Changes only to `spec/`, `*.md` or `tools/` don't build.

## Signing
- tbdm's own keystore, separate from every other app's.
- PKCS12; the store password and key password are the same value.
- Repository secrets: `SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, `SIGNING_KEY_ALIAS`.
- Local layout on the tablet (Termux home):
  - `~/dev/tbdm/` — tbdm's project folder.
  - `~/dev/tbdm/repo/` — the git clone of `koedx/tbdm` (tools in `repo/tools/` run from here).
  - Other top-level folders in `~/dev/tbdm/` as needed — everything that isn't in git (captured output, test data). Scripts write there, never into `repo/`.
  - APKs are not kept here: apkdelta caches every app's APKs centrally in `~/dev/apkdelta/apks/<app>/` (D-025).
- On the tablet the keystore lives at `~/dev/tbdm/keys/tbdm-release.jks`: in the project folder, outside the git clone (`repo/`), mode 700.
- The keystore and its password are backed up off the device. Losing either means no update can install over an existing copy.

## Permissions
- `INTERNET`, `ACCESS_NETWORK_STATE`.
- Storage: `09-storage.md`.
- Foreground service (`dataSync`) and its notification; `POST_NOTIFICATIONS` on API 33+; `WAKE_LOCK`. The user-initiated job permission on API 34+ is deferred (D-023).
- Hosting a session (`18-sessions.md`): `FOREGROUND_SERVICE_CONNECTED_DEVICE` with `CHANGE_NETWORK_STATE` (the type's required companion on API 34+), and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` to ask for the exemption once; `RECEIVE_BOOT_COMPLETED` so hosting that was on starts again after a restart or an update (D-107).

## Tests
- Unit tests run on the JVM, whose `java.util.regex` is more lenient than Android's ICU engine (D-134). Regex literals escape `{` and `}` unless they form a `{n}`, `{n,}` or `{n,m}` quantifier, inside character classes too; they don't use `--` inside a class (a set difference in ICU) or JVM-only classes like `\p{javaLowerCase}`. `IcuRegexRuleTest` scans the app's regex literals and fails the build on a hit; a pattern built at run time from variables isn't scanned, so keep those to literals or `Regex.escape`.

## Versioning
- The newest file in `changelog/` (`X.Y.Z.md`, first line `# X.Y.Z - YYYY-MM-DD`) sets `appVersion` and `revisionDate` in `app/build.gradle.kts`; a new version is a new notes file (`12-updates.md`, Releases). They are exposed as `BuildConfig.APP_VERSION` and `BuildConfig.REVISION_DATE`, shown together in the HUD with `BuildConfig.BUILD_RUN` (`GITHUB_RUN_NUMBER`, 0 locally) as `v0.6.1 (70) · 2026-12-10` (D-078).
