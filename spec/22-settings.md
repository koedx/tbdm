# Settings

The Settings screen (D-107) holds every user setting of the app. It is reached from **⋮ → Settings**, the last item of the overflow menu on Library, Transfers, History and Saved, and from the Library's "TorBox rejected the API key" banner. An ⋮ menu holds actions on the view it belongs to; a setting appears there only as a registered quick action (today only Speed limit, which is changed mid-run).

## Screen
- Top app bar: ← and "Settings". One scrolling page of Material 3 list rows under section headers (no nested pages, no search: the list is short). Each row has its title and a one-line summary showing the current value; on/off settings have a switch at the end and the whole row toggles it.
- Small choices open the existing dialogs (Speed limit, Retries, the default-folder chooser with its Move/Leave question). Tools of their own open their screens (TorBox accounts, Storage volumes, Remote access, Diagnostics, About); back returns to Settings.
- Storage access shows whether it is granted (in the error colour when not) and asks Android for it on tap, as onboarding does.
- Notifications opens Android's own notification settings for TBxDM (each channel on or off, sound), the standard since Android 8; the app keeps no notification toggles of its own.
- Updates stay inside About (SoftFog Core's updater, shared with the user's other apps).

## Settings table
Kept equal to `SettingsRegistry` (`ui/settings/SettingsRegistry.kt`) by `SettingsSyncTest`: same ids in the same order, same section, scope, title and remote flag. The screen shows the rows in this order.

| Id | Section | Scope | Title | Stored in | Remote |
|---|---|---|---|---|---|
| `accounts` | TorBox account | Device | TorBox accounts | DataStore `profiles`, `active_profile` | no |
| `speedLimit` | Downloads | Session | Speed limit | prefs `downloads/speedCap` | yes |
| `retries` | Downloads | Session | Retries | prefs `downloads/retries`, `retryMaxWait`, `lazyRounds` | yes |
| `autoSort` | Downloads | Session | Sort into Shows, Movies, Audiobooks | library meta `auto_sort` | yes |
| `batterySaver` | Downloads | Session | Battery saver | prefs `power/saver` | yes |
| `downloadLocation` | Storage | Session | Download location | DataStore `destination` | yes |
| `storageAccess` | Storage | Session | Storage access | Android permission | no |
| `storageVolumes` | Storage | Session | Storage volumes | (screen) | no |
| `notifications` | Notifications | Device | Notifications | Android settings | no |
| `remoteAccess` | Remote access | Device | Remote access | prefs `remote/hosting`, `port`, `name` | no |
| `diagnostics` | Troubleshooting | Session | Diagnostics | prefs `diagnostics/level`, `power/batch_writes`, `power/calm_screen_off` | yes |
| `about` | About | Device | About TBxDM | (screen) | no |

## Scopes
- **Session:** belongs to the device that runs the queue. While attached to another TBxDM (`18-sessions.md`), Settings opened from the remote session will show and change the host's value (0.6.17, below).
- **Device:** always this device's own: accounts and keys, notifications, Remote access (hosting, pairing), About and updates, and view preferences (sort, filters and chips, chosen on the views themselves and not shown in Settings).
- **Remote** marks session settings an Owner may change on the host. Rows that need the host's own screen (Android permission prompts, the system folder picker) show the host's state and say "Change this on <host>".

## Keeping Settings in step (D-107)
- Each setting is declared once in `SettingsRegistry`: id, section, scope, title, where its value is stored, remote flag, quick-action flag. Stored values that are not settings (first-run state, cache state, view preferences, update handshake) are listed in `SettingsRegistry.internal` with the reason.
- `SettingsSyncTest` fails when: the code stores a shared-preferences, DataStore or library-meta value that is neither a setting nor listed as internal; the registry names a store the code no longer uses; a setting has no row on the Settings screen; a setting that isn't a quick action appears as an ⋮ menu item; or this file's table differs from the registry.
- A new setting therefore changes the registry, the screen, this table and, if it moves, the old menu, in the same commit.

## Attached sessions (decided, built in 0.6.17)
- Settings opened from a remote session's ⋮ is the same page with the session strip on top ("On Phone · Connected"). Session sections are labelled "· on <host>"; device sections "This device".
- The host is the only source of truth. A change is one `setting` request (id and value), checked against the host's registry (remote flag, allowed values) and applied as the host's own screen would; the row shows "Saving…" until the host confirms. The host logs "<device>: <setting> <value>" and other attached devices get a notice.
- The host lists the setting ids it supports in its `info` frame; a row the host doesn't know says "Update <host> to change this".
- Only an Owner changes session settings; Guest and Viewer see them read-only. API keys never cross a session.
- Download location offers the host's storages (each one's `Download/torbox`, with free space) from a list the host sends; a custom folder is chosen on the host. Moving jobs along runs the host's preflight and asks the same question as the local screen, naming the host.
- Detached or offline, session rows show the last values received, greyed, "as of <time>", and can't be changed.
