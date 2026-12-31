# Settings

The Settings screen (D-108) holds every user setting of the app. It is reached from **Settings** at the bottom of the ☰ drawer (D-115), from the drawer's **Storage** item (Settings opened at its Storage section), and from the Library's "TorBox rejected the API key" banner. An ⋮ menu holds actions on the view it belongs to; a setting appears there only as a registered quick action (today only Speed limit, which is changed mid-run). Settings is no longer an ⋮ item (D-115 supersedes D-108 there).

## Screen
- Top app bar: ← and "Settings". One scrolling page of Material 3 list rows under section headers (no nested pages, no search: the list is short). Each row has its title and a one-line summary showing the current value; on/off settings have a switch at the end and the whole row toggles it.
- Small choices open the existing dialogs (Speed limit, Retries, the default-folder chooser with its Move/Leave question). Tools of their own open their screens (TorBox accounts, Storage volumes, Remote access, Diagnostics, About); back returns to Settings.
- Gestures (D-115): **Open the menu by swiping from the edge** (switch, on by default; `18-sessions.md`, Drawer) and **Swipe actions on jobs** (a dialog with one switch per swipe: right Skip, left Remove, left on Completed Clear; all on by default). A partly downloaded job still asks before it is removed (D-057) whatever the setting.
- Storage access shows whether it is granted (in the error colour when not) and asks Android for it on tap, as onboarding does.
- Notifications opens Android's own notification settings for TBxDM (each channel on or off, sound), the standard since Android 8; the app keeps no notification toggles of its own.
- Updates stay inside About (SoftFog Core's updater, shared with the user's other apps). Its **Install silently with Shizuku** switch also has a row here (`silentInstall`, the same stored value), so an attached Owner can see and set the host's.

## Settings table
Kept equal to `SettingsRegistry` (`ui/settings/SettingsRegistry.kt`) by `SettingsSyncTest`: same ids in the same order, same section, scope, title and remote flag. The screen shows the rows in this order.

| Id | Section | Scope | Title | Stored in | Remote |
|---|---|---|---|---|---|
| `accounts` | TorBox account | Device | TorBox accounts | DataStore `profiles`, `active_profile`, `next_profile_ordinal` | no |
| `speedLimit` | Downloads | Session | Speed limit | prefs `downloads/speedCap` | yes |
| `retries` | Downloads | Session | Retries | prefs `downloads/retries`, `retryMaxWait`, `lazyRounds` | yes |
| `batterySaver` | Downloads | Session | Battery saver | prefs `power/saver` | yes |
| `autoSort` | Tidy paths | Session | Sort into Shows, Movies, Audiobooks | library meta `auto_sort` | yes |
| `showFolders` | Tidy paths | Session | One folder per show | library meta `show_folders` | yes |
| `showRules` | Tidy paths | Session | Show rules | library meta `show_rules` | no |
| `smartRename` | Tidy paths | Session | Smart rename | library meta `smart_rename` | no |
| `downloadLocation` | Storage | Session | Download location | DataStore `destination` | yes |
| `storageAccess` | Storage | Session | Storage access | Android permission | no |
| `storageVolumes` | Storage | Session | Storage volumes | (screen) | no |
| `nameDisplay` | Display | Device | Name display | prefs `view/nameTorrent`, `nameFile` | no |
| `barStyle` | Display | Device | Bar style | prefs `view/barStyle`, `barNames` | no |
| `drawerSwipe` | Gestures | Device | Open the menu by swiping from the edge | prefs `gestures/drawerSwipe` | no |
| `swipeActions` | Gestures | Device | Swipe actions on jobs | prefs `gestures/swipeRight`, `swipeLeft`, `swipeCompleted` | no |
| `notifications` | Notifications | Device | Notifications | Android settings | no |
| `remoteAccess` | Remote access | Device | Remote access | prefs `remote/hosting`, `port`, `name` | no |
| `diagnostics` | Troubleshooting | Session | Diagnostics | prefs `diagnostics/level`, `power/batch_writes`, `power/calm_screen_off` | yes |
| `tapTraces` | Troubleshooting | Device | Tap traces | prefs `dev/tapTraces` | no |
| `silentInstall` | About | Session | Install updates silently with Shizuku | SoftFog Core's update store | yes |
| `about` | About | Device | About TBxDM | (screen) | no |

## Scopes
- **Session:** belongs to the device that runs the queue. While attached to another TBxDM (`18-sessions.md`), Settings opened from the remote session shows and changes the host's value (below).
- **Device:** always this device's own: accounts and keys, gestures (each device has its own hands; an attached session uses the viewing device's), name display (D-133: the templates; Clean or Raw is chosen in the Library's sort menu), the bar style (`14-ui-conventions.md`), notifications, Remote access (hosting, pairing), About and updates, and view preferences (sort, filters and chips, chosen on the views themselves and not shown in Settings).
- **Remote** marks session settings an Owner may change on the host. Rows that need the host's own screen (Android permission prompts, the system folder picker) show the host's state and say "Change this on <host>".

## Keeping Settings in step (D-108)
- Each setting is declared once in `SettingsRegistry`: id, section, scope, title, where its value is stored, remote flag, quick-action flag. Stored values that are not settings (first-run state, cache state, view preferences, update handshake) are listed in `SettingsRegistry.internal` with the reason.
- `SettingsSyncTest` fails when: the code stores a shared-preferences, DataStore or library-meta value that is neither a setting nor listed as internal; the registry names a store the code no longer uses; a setting has no row on the Settings screen; a setting that isn't a quick action, or Settings itself, appears as an ⋮ menu item; or this file's table differs from the registry.
- A setting marked `devOnly` (Tap traces) belongs to Developer mode: its row shows only while the Dev update channel is chosen, and not in an attached session's Settings.
- A new setting therefore changes the registry, the screen, this table and, if it moves, the old menu, in the same commit.

## Attached sessions (D-109)
- Settings from the drawer in a remote session is the same list with the session strip on top ("On Phone · Connected"). Session settings come first, each section headed "<section> · on <host>"; this device's settings follow under "This device" (TorBox accounts, Name display, Bar style, the two Gestures rows, Notifications, Remote access, About TBxDM, opening this device's screens or dialogs).
- The host is the only source of truth. Its `info` frame carries `settings`, the value of each remote setting by id as text (`SettingValues`: speed in bytes per second, retries as `retries,maxWait,rounds`, `on`/`off`, the log level's name, the folder path), so the ids it sends are the ones it supports. A change is one `setting` request (id and value as text), accepted only for registry settings marked remote and only with values the host's own screen offers; the row shows "Saving…" until the reply, and the reply's message shows in a snackbar. The host logs "<device>: set <title> to <value>" and tells other attached devices.
- A row whose id the host didn't send says "Update TBxDM on <host> to change this here". Session settings that aren't remote (Storage access, Storage volumes) say "Change this on <host>": Android's permission prompts and folder pickers run only on the device itself.
- **Install updates silently with Shizuku** shows the host's switch and Shizuku's state there (`update.silent` in `info`, read again every minute). Turning it on when TBxDM isn't allowed in Shizuku yet opens Shizuku's dialog on the host, where someone must answer it. Starting Shizuku also happens on the host.
- About TBxDM is always the device in hand, and its row says so.
- Diagnostics here sets the host's log detail. Download location offers the host's storages (`storages` in `info`) and is changed only when nothing in the host's Transfers would move (no file on disk, no active job with a folder of its own) and a test write there works; otherwise the reply says to change it on the host, where it asks what to move (D-069, D-071).
- Only Owners change them (D-120): a Viewer sees the rows marked "view only", and a Guest isn't sent them ("Only Owners see <host>'s settings"). API keys never cross a session.
- Detached or offline, session rows show the last values received, greyed, "as of <time>", and can't be changed.
