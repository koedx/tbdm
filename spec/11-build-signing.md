# Build and signing

## Project layout
- Application id and root Kotlin package `app.softfog.tbdm` (chosen by the user; never change it without asking). Sub-packages (D-017): `api`, `data`, `secure`, `filter`, `download`, `ui.{tree,queue,onboarding,settings,addtorrent,theme}`. New ones are proposed to the user before use. The repository is `koedx/tbdm` (private).
- `:app` — the Compose app. Further modules only if a part has pure logic worth testing on the JVM alone (the fzf port is the likely first).
- `tools/` — fish scripts run on the tablet (API shape check, install helpers).

## Toolchain (same pins as amvc)
- Kotlin, Jetpack Compose (Material 3, stable), Room 2.8, DataStore, OkHttp 5, kotlinx.serialization, KSP.
- Android Gradle Plugin 9.5 with built-in Kotlin, Kotlin 2.4, Gradle 9.8, compileSdk and targetSdk 37, Java 17. Version catalog in `gradle/libs.versions.toml`.
- minSdk 29. Must run on API 30+ (`01-target-devices.md`).
- Release builds are shrunk with R8.
- No native code, so no ABI filter.

## CI (GitHub Actions, `android.yml`, modelled on amvc's)
- Unit tests, lint, a signed release APK, and an APK size report in the job summary.
- Push to `main`: refreshes the rolling `dev` pre-release with `tbdm-dev.apk`.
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
  - `~/dev/tbdm/apk/`, and other top-level folders as needed — everything that isn't in git (downloaded APKs, captured output, test data). Scripts write there, never into `repo/`.
- On the tablet the keystore lives at `~/dev/keys/tbdm-release.jks`, beside the other apps' keys.
- The keystore and its password are backed up off the device. Losing either means no update can install over an existing copy.

## Permissions
- `INTERNET`, `ACCESS_NETWORK_STATE`.
- Storage: `09-storage.md`.
- Foreground service (`dataSync`) and its notification; `POST_NOTIFICATIONS` on API 33+; `WAKE_LOCK`. The user-initiated job permission on API 34+ is deferred (D-023).

## Versioning
- `appVersion` and `revisionDate` in `app/build.gradle.kts`, exposed as `BuildConfig.APP_VERSION` and `BuildConfig.REVISION_DATE`, shown together in the HUD.
