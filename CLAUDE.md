# tbdm (TBxDM) — project instructions

Principles and invariants only. Details live in `spec/` (start with `spec/00-index.md`, then `spec/status.md`). Typical UNVERIFIED items here are TorBox API fields and Android behaviours.

## Global rules
The user's global workflow is canonical in koedx/dotfiles `docs/workflow/` and applies here. Claude's memory holds a condensed copy: `/preferences.md`, plus the `/rules/*.md` modules it names, each read before that kind of work. If that memory isn't visible in this session, read `docs/workflow/` from the dotfiles repo before starting. This file holds only tbdm's own rules; never restate global ones here.
- Candidates for the global rules or reference files (a new preference, glossary, wordlist or proper-name entry): when the user agrees, attach koedx/dotfiles and commit one fragment, `docs/inbox/tbdm-<UTC timestamp>.md`, to `main` (format in `docs/inbox/README.md`), editing nothing else.

## tbdm
- Self-check co-evolves with the app (`spec/21-self-check.md`): every new decision adds or updates a self-check, or its file in `spec/decisions/` says "no self-check" and why. A change is not done until its check and the check table agree; `SelfCheckSyncTest` enforces the table.
- Settings co-evolve with the app (`spec/22-settings.md`): every user setting is declared once in `SettingsRegistry` with its scope (session or device) and shown in Settings; stored values that aren't settings are listed there as internal. ⋮ menus hold actions on the view, plus registered quick actions only. The registry, the Settings screen, the spec's table and `SettingsSyncTest` change together.
- Remote-session parity (D-112): every screen, view model operation and Room table is declared in `SessionParity.kt` as Same, Adapted or This device only, with the reason; `SessionParityTest` enforces it. A new feature decides its remote behaviour when it is built.
- Unit tests run on the desktop JVM, not Android, whose `java.util.regex` is ICU: regex literals follow `spec/11-build-signing.md` → Tests (`IcuRegexRuleTest`, D-134), and other JVM-vs-Android differences count as untested until tried on a device.
- Offline-first: browsing the cached library, editing the queue and scanning for interrupted downloads work offline. Go online only for the step that needs it (refresh, link resolution, download, add or delete a torrent), never as an up-front gate.
- In the app, every long action shows visible progress (file i/N, %, speed, ETA) and every state change is explained in the UI.
- Downloads are strictly one file at a time, in queue order. Resolve each link right before its turn. Resume partial files; never restart a finished or partial file from zero without saying so.
- The app preflights free space before downloading, states any need of 1 GiB or more up front, and leaves no temporary files behind.
- Secrets: the TorBox API key lives only in Android Keystore-backed storage. Never log it, never write it in plaintext to files, exclude it from backups. Request URLs that carry the key are redacted before they reach any log, error or crash report.
- The tablet (Keefe Score 7T, armeabi-v7a, low RAM, API 29) is the primary target. The app must also work on Android 11 (API 30) and later.
- Every version is one notes file, `changelog/X.Y.Z.md`, which also sets the app's version and date (`spec/12-updates.md`, Releases); there is no `CHANGELOG.md` and no version in `app/build.gradle.kts`.
- Application id and package: `app.softfog.tbdm`. Never change it, or choose a new namespace, without asking the user.
- Signing uses tbdm's own keystore only. Never commit keys or passwords.
- Build constraint: no Gradle toolchain on the tablet, so APKs build in GitHub Actions only; install them with `apd upgrade tbdm` (koedx/apkdelta's `apd` replaced the `apkdelta` command; never hand out `apkdelta` commands). APKs live only in apd's central cache, `~/dev/apkdelta/apks/tbdm/`; files outside git (captures, test data) live in `~/dev/tbdm/` beside `repo/`.
- When a shared tool of the user's (apkdelta, softfog, dotfiles) is the right place for a fix, improve the tool.
