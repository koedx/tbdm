# tbdm (TBxDM) — project instructions

Principles and invariants only. Details live in `spec/`.

- Spec workflow: small topic files in `spec/`, edited in place, each stating the current design only. Every decision gets one dated entry appended to `spec/decisions.md` (what, why, what it supersedes), never edited afterwards. Mark unverified claims (TorBox API fields, Android behaviours) UNVERIFIED where stated and list them in `spec/status.md`. No dated addenda.
- Self-check co-evolves with the app (`spec/21-self-check.md`): every new decision adds or updates a self-check, or its entry in `decisions.md` says "no self-check" and why. A change is not done until its check and the check table agree; `SelfCheckSyncTest` enforces the table.
- Settings co-evolve with the app (`spec/22-settings.md`): every user setting is declared once in `SettingsRegistry` with its scope (session or device) and shown in Settings; stored values that aren't settings are listed there as internal. ⋮ menus hold actions on the view, plus registered quick actions only. The registry, the Settings screen, the spec's table and `SettingsSyncTest` change together.
- Versioning: `APP_VERSION` (semantic) and `REVISION_DATE` (ISO date) are separate constants, shown together in the HUD with the CI run number (`v0.6.1 (70) · 2026-12-10`), so the main UI identifies the install without opening About.
- Timestamps that are stored or written (database, files, logs, sidecars, backups, docs, spec) are UTC with a `Z` suffix. Times shown in the app's UI use the device's time zone and locale. No rolling "-current" filenames.
- Offline-first: browsing the cached library, editing the queue and scanning for interrupted downloads work offline. Go online only for the step that needs it (refresh, link resolution, download, add or delete a torrent), never as an up-front gate.
- Never silent: every long action shows visible progress (file i/N, %, speed, ETA) and every state change is explained in the UI.
- Downloads are strictly one file at a time, in queue order. Resolve each link right before its turn. Resume partial files; never restart a finished or partial file from zero without saying so.
- Storage is scarce on the tablet: preflight free space before downloading, state any need of 1 GiB or more up front, leave no temporary files or cruft behind.
- Secrets: the TorBox API key lives only in Android Keystore-backed storage. Never log it, never write it in plaintext to files, exclude it from backups. Request URLs that carry the key are redacted before they reach any log, error or crash report.
- The tablet (Keefe Score 7T, armeabi-v7a, low RAM, API 29) is the primary target. The app must also work on Android 11 (API 30) and later.
- Remote-session parity (D-112): every screen, view model operation and Room table is declared in `SessionParity.kt` as Same, Adapted or This device only, with the reason; `SessionParityTest` enforces it. A new feature decides its remote behaviour when it is built. The same applies to any feature that must co-evolve with the app (Self-check, Settings): one registry and a test, never a parallel copy.
- Look and feel: current Material 3 conventions, stable releases only.
- Application id and package: `app.softfog.tbdm`. Never change it, or choose a new namespace, without asking the user.
- Signing uses tbdm's own keystore only. Never commit keys or passwords.
- For large or structural code changes, confirm understanding with the user before writing code.
- Shell snippets are fish, in code blocks that are copy/paste ready as-is, annotated. Device commands use adb (`adb -s emulator-5554 ...`). Anything the user should paste back is wrapped in `tmark` / `tgrab`. APKs build in GitHub Actions only, never on the device, and install with `apkdelta tbdm`.
- Files outside git (captures, test data) live in `~/dev/tbdm/` beside `repo/`, never inside it. APKs live only in apkdelta's central cache, `~/dev/apkdelta/apks/tbdm/`. When a shared tool of the user's (apkdelta, dotfiles) is the right place for a fix, improve the tool.
- The user is new to Android development and learns on the job: explain Android terms and choices when asked, and briefly when introducing them.
