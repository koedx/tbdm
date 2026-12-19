# In-app updates, About and changelog

From 0.5.1 tbdm uses SoftFog Core (koedx/softfog, git submodule at `softfog/`) for the in-app updater, About, open-source licences and the changelog (D-056). Its spec is the source of truth: `softfog/spec/02-updates.md` (release lookup, channels, check limits and schedule, delta install, notifications, delta-savings wording), `03-about-licences.md` and `04-changelog.md`. tbdm's own updater (0.4.3 to 0.5.0, D-042 to D-048) was moved there and removed here.

Keeping current: `.gitmodules` follows softfog's `release` branch and Dependabot (`.github/dependabot.yml`, daily, no cooldown) opens a PR when a new core version is published; it is merged by hand with a CHANGELOG line (D-065, softfog D-010).

## What tbdm configures (`TbdmApp`)
- `SoftFogConfig`: app name "TBxDM" (the brand in all UI text, including About's header and the notifications; the repository and package stay `tbdm`, D-059), repo `koedx/tbdm`, one APK variant `tbdm-*.apk` (no ABI splits), version from `AppInfo` plus `BuildConfig.BUILD_RUN` and `BuildConfig.COMMIT` (CI's `GITHUB_RUN_NUMBER` and `GITHUB_SHA`; 0 and empty for local builds), the fzf credit and licence as the notice asset (`assets/licenses/NOTICE.txt`), AboutLibraries' `R.raw.aboutlibraries` (kept from resource shrinking by `res/raw/keep.xml`), and `CHANGELOG.md` bundled at build time as `changelog/CHANGELOG.md`.
- No licence is shown for tbdm itself (none is required; user preference), and About has no links to the repository (softfog D-008).
- Busy hook (D-060): a running download is paused (the notification's own pause, which now also cancels the HTTP call so a read stuck on a dead connection ends at once; the partial file resumes later). The hook waits up to 8 s for the run to stop and then answers Ready either way: being replaced mid-write is the same as a crash, which the sidecar and the reconcile scan recover from, so an update never waits on a stuck download. Only a run that was downloading is paused by the update and resumed afterwards; a run the user paused stays paused, and a Pause by the user while an update is under way cancels the planned resume (D-061). A flag remembers that downloads were paused for the update: if the update is abandoned (fails, is cancelled or declined) the run starts again at once; if it goes through, it starts again on the new version's first start (the "updated" notification says so). The flag also records the build that paused (version, CI run, commit): a start of that same build means the install failed without telling the updater, so the flag is cleared and nothing starts (D-144). Nothing else starts downloads after the app restarts: an install by apd or adb, a crash or a reboot leaves the run stopped until the user starts it, and jobs waiting for another device go on by themselves only when the run that left them waiting ended in the same process (D-144).
- The updater's log lines go into Diagnostics under "Update" (`SoftFogConfig.log`, softfog D-009). The updater itself never waits forever (softfog D-009): Cancel and "Open the confirmation" while Android's confirmation is awaited.
- Channel: tbdm has had only dev builds so far. On the first start after moving from tbdm's own updater (its DataStore file `datastore/updates.preferences_pb` still exists), the Dev channel and Developer options are turned on, the old state file is deleted and the old notification channels (`update_progress`, `updates`) are removed. New installs start on Stable, softfog's default: About → tap the version 7 times → Developer options → Dev.

## Reopening after an update (D-117)
SoftFog Core 0.8.0 (softfog D-013) tries to reopen TBxDM after an in-app update, and otherwise pops up the "updated" notification with Open. Self-check → Installing updates says which applies on this device and how the last update came back. The "updated" notification is on channel "App updated" (high importance).

## From another device (D-116)
An attached device can check for, start or cancel this device's update from the session strip (`18-sessions.md`, Updating the host). The updater runs here as if started here; Android's confirmation still needs a tap on this device.

## Where it shows
- Settings → About TBxDM: version and build, the update card (Check now, Update, delta savings, What's new ⓘ), the schedule, What's new in this version, Full changelog, Open-source licences, and Developer options when unlocked.
- Library: softfog's update banner below the filter when a newer build is offered; it opens About.

## Releases
- CI checks out the submodule, fails when AGP, Kotlin or AboutLibraries differ from softfog's catalog, and refuses to build a version that is already a stable release on main.
- Dev pre-releases (`dev-<sha7>-run<N>`) carry notes from `softfog/tools/release_notes.py dev`: Unreleased highlights from `CHANGELOG.md`, then the commits since the previous dev build. A `v*` tag publishes a stable release whose notes come from the version's section (the script refuses a version without highlights). Release conventions (promotion, version bump after a stable tag) are in koedx/apkdelta `docs/design.md`.
- Each changelog entry lands in Unreleased with the commit that makes it.
