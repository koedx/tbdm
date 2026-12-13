# Sessions: hosting and attaching

A **session** is one TBxDM's queue, downloads, storage and log, running on that device. Any TBxDM can **host** its session on the local network; another TBxDM **attaches** to it and controls it, like `tmux attach`: the work keeps running on the host, and detaching (or the network dropping) changes nothing there (D-074). Several devices can attach at once. The goal is managing the phone's queue and reading its Diagnostics from the tablet.

Built in 0.6.0: hosting, pairing, the Owner role and the drawer. Since 0.7.0 an attached session shows the same screens as this device (D-110), fed from a synced copy of the host's data (D-111); 0.7.0 brought every screen and the actions listed under Parity, 0.7.1 the rest through the host's session controller (D-113, D-114). Decided but not built yet (D-081, D-084): the Guest and Viewer roles, private jobs (`19-private-jobs.md`), an outbox that sends adds made while detached, and pulling one's private blobs over the session.

## Device identity and pairing (D-075)
- Each install makes one **device key** on first use: an EC P-256 key in Android Keystore (alias `tbdm_remote_identity`, non-exportable), with a self-signed certificate (CN=TBxDM). The device's id is the SHA-256 fingerprint of that certificate, shown in groups of four hex digits.
- Devices are identified by that fingerprint, never by IP address: on Bluetooth tethering addresses come from DHCP and change, and any device can claim one. The last IP is kept and shown as detail only.
- **Device name:** what this device advertises (Remote access → This device's name). Defaults to the model (`Build.MODEL`). Each side can give a paired device a **nickname** and a **note**; the nickname overrides the advertised name on that side only. Shown: nickname if set, else the advertised name; the advertised name follows as secondary text when they differ, and updates on every connection.
- **Pairing** happens on the first connection between two devices, with a commitment step (D-085, as in Bluetooth's numeric comparison): the host makes a fresh 32-byte random nonce and sends only its commitment (SHA-256 of `tbdm-commit-v2|<nonce>`); the attaching device answers with its own fresh nonce; the host then reveals its nonce, and the attaching device refuses the pairing if it doesn't match the commitment. Both screens show the same 6-digit code: SHA-256 of `tbdm-pair-v2`, the lower fingerprint, the higher one, the host's nonce and the device's nonce, first four bytes as an unsigned number mod 1,000,000, zero-padded. Neither side can choose its nonce after seeing the other's, so someone in the middle can't search for keys or nonces that make the codes match: one chance in a million per attempt, and each attempt asks the user. Pairing needs protocol 2 on both devices; a device on 0.6.0 is told to update. The host asks "Pair with <name> (<ip>)?" with the code, in the app and as a notification; the user compares the codes and taps **Accept** or **Deny**. A request waits 2 minutes, then is refused. A man in the middle shows different codes on the two screens.
- After pairing every connection is mutual TLS (1.2 or 1.3): each side presents its device certificate; the host lets in only paired fingerprints, and the attaching device accepts only the fingerprint it paired with. A host whose fingerprint changed is refused with "Phone's identity changed: forget it and pair again".
- **Roles** (D-081), chosen by the host at pairing and changeable in Remote access:
  - **Owner:** everything the host's own screens can do (meant for your own devices). The only role in 0.6.0.
  - **Guest:** sees the queue and progress, adds jobs from its **own** accounts only, and controls only its own jobs. Other devices' jobs show only size, progress and who added them. Never sees the host's accounts or library.
  - **Viewer:** read only, like `tmux attach -r`.
- A job's details (names, paths) are shown to the device that added it and to Owners, except a private job, whose details only the device that added it sees.
- The host can **Remove** a paired device (Remote access → Paired devices); it is disconnected and must pair again. The attaching side can **Forget** a host.

## Connection (D-076)
- One TLS connection per attached device, to the host's port (default **47811**, changeable in Remote access). Frames are single lines of JSON (UTF-8), each at most 8 MiB; a longer line closes the connection. No HTTP server library: `SSLServerSocket` and `SSLSocket` from the platform.
- Frames from the attaching device: `hello` (name, app version, protocol 1, probe flag), `req` (id, operation, arguments), `ping`. From the host: `welcome` (host name, status: `ok`, `pairing`, `probe`), `queue` (the whole job list, on every change), `run` (the run state, at most once a second; every 10 s in battery saver, `20-power.md`), `info` (host name, active account, default folder, speed cap, attached devices, log level, battery saver, battery % and charging, and from 0.6.17 `settings`, the remote session settings by registry id, and `storages`, each mounted storage's `Download/torbox` with free space), `reply` (id, ok, message, payload), `notice` (another device's change, for a snackbar), `bye` (reason).
- Pings every 20 s; either side closes after 60 s without a frame. The attaching side reconnects by itself (after 2, 4, 8 … up to 30 s) while the session is open in the app, showing "Reconnecting…" in the session strip.
- **Finding a host, without mDNS**, in Add session:
  - **Remembered hosts** in the Sessions drawer.
  - **Tethering host:** the default gateway of each non-VPN network (on Bluetooth tethering, the phone sharing its connection; `192.168.44.1` on the user's phone, confirmed 2026-12-10), one tap each.
  - **Address and port** typed in.
  - **Scan this network:** every address of each non-VPN network's /24 is tried on the port (32 at a time, 400 ms each); those that answer a probe `hello` are listed with their names. A probe never pairs.
- Sockets to a host go through the non-VPN network that holds its address (`Network.socketFactory`), so a VPN such as SocksDroid on the attaching device doesn't swallow LAN traffic where the VPN allows bypass; otherwise the default route is used (UNVERIFIED with SocksDroid).

## Hosting (D-076)
- Off by default: Remote access → **Host this session**. While on, a foreground service (`connectedDevice`) keeps the listener and a partial wake lock, so the phone answers with its screen off (in battery saver the wake lock is held only while a device is attached, `20-power.md`); its notification says "Hosting on port 47811" and who is attached ("Tablet attached"). Turning hosting on asks Android to exempt TBxDM from battery optimisation, once, explaining why. Hosting restarts when the app starts if it was on, and after the device restarts or TBxDM is updated, without opening the app (D-107: a receiver for `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` that follows the hosting setting; no separate start-at-boot setting). **Stop hosting** in the notification turns the setting off, so it stays off after a restart. The boot start happens after the first unlock, since TBxDM isn't direct-boot aware.
- A new attach posts a notification on its own channel ("Remote connections", mutable in Android settings) and is logged. While devices are attached, ☰ carries a badge with their number, and the drawer's Remote access line says "Hosting · 2 attached"; Remote access lists each one (name, IP, since when) with **Disconnect**.
- The host runs every request against its active account's queue, exactly as its own screens would (same repository and download service), logs it as "<device>: <what>", and sends a `notice` to the other attached devices.
- Start from a remote device runs the host's free-space preflight. A queue that doesn't fit is refused with the numbers; a need of 1 GiB or more comes back as a question that the remote device confirms before the run starts (08-downloads.md, Preflight).

## Drawer (D-077, D-115)
- A Material 3 modal navigation drawer from the left, opened by ☰ at the top left of Library, Transfers, History and Saved (and of a remote session), or by swiping right from the left edge.
- **Edge swipe** (D-115): only a drag that starts within 20 dp of the left edge and moves right opens it, as in `DrawerLayout` apps (MiXplorer, Files). Material's own Compose drawer listens for drags across the whole screen, which would take row swipes, so its gestures only close the drawer and a strip of our own opens it: it watches before the rows, and takes a drag only once it is clearly rightward from the edge; taps, scrolls and swipes that start elsewhere stay with the rows. With gesture navigation, Back owns the edges; the strip asks for the 200 dp band below the top bar back (Android's limit per edge) and Back works elsewhere. Both of the user's devices use 3-button navigation. Settings → Gestures turns the swipe off; ☰ always works.
- **Sessions**: **This device** first, then each remembered host: name (nickname rules above), address, last seen (local time). The open session is highlighted. Tap opens that session; this device's own session keeps running. Row ⋮: **Edit** (nickname, note, address and port), **Forget** (asks first). Then **Add session**.
- Divider, then the places used now and then: **Remote access** ("Hosting · 2 attached" or "Not hosting"), **Storage** (Settings at its Storage section), **TorBox account** (the accounts screen), **Diagnostics** (Self-check, log, power records), **Updates** (About with the update card; the line names an offered build and the item has a dot).
- Divider, then **Settings** last (D-115).
- In a remote session, Storage, Diagnostics and Settings open the host's (the same screens, D-110); TorBox account, Remote access and Updates stay this device's.

## Updating the host (D-116)
- The host sends its updater's state in `info` (`update`: the offered build's tag and label, what the updater is doing in words, busy, waiting for a tap). The strip shows it as a second line: "Update 0.7.3 (90) available on Phone", "Downloading the update · 42%", "Tap Update on Phone to finish".
- The strip's menu offers **Update <host> to <build>** when the host offers one, **Check <host> for updates** when it doesn't, and **Cancel the update on <host>** while one runs. One request (`update`, text `check`, `install:<tag>` or `cancel`); the reply shows in the snackbar, and the host logs "<device>: started the update to X" and tells the other attached devices.
- The host runs its own SoftFog Core updater exactly as if started there: busy hook (downloads pause), delta download, SHA-256 check. Android 10 and 11 then always need someone to tap **Update** on the host's screen (skipping it needs Android 12+ and the app as installer of record); the host's notification opens that screen. Install unknown apps must already be allowed on the host; if not, the line says so and it is changed there.
- After the install, hosting restarts by itself (D-107) and the attached device reconnects. A host before 0.7.2 sends no `update` and shows no menu item.
- Any paired device may do this; it is an Owner (D-081). Guests and Viewers, when built, won't.

## Remote session: the same screens (D-110)
An attached session shows the very screens of this device: Library (TorBox and Archive tabs), Transfers (Active and Completed), History, Saved, Diagnostics with Power, the footer and its HUD. They read a **session**, either this device or an attached host, and don't know which; like tmux, the panes are the same and only the server differs.
- Above the top bar, a strip in the tertiary container colour says whose data is shown: "On <host> · Connected · 2 attached · 84%", or "Connecting…", "Waiting for <host> to accept, code 123 456", "Reconnecting… (as of 10:42)", "Update TBxDM on <host> for this view", or the error. Tap it for Speed limit, Reconnect and Disconnect.
- Detached or offline, the screens keep showing the last synced state from the mirror (below), labelled "as of <time>" in the strip; actions say "Not connected to <host>".
- **View preferences** (sort, Completed view, chips, filters, expanded rows) belong to the **viewing** device and are remembered per host, so two devices looking at the phone don't reshuffle each other's view. Times are shown in the viewing device's time zone.
- Every action goes to the host, which runs it with its own code and storage; the screen updates when the host's change comes back, never by editing the copy.

### Parity
Each screen, action and synced table has one entry in the parity registry (`SessionParity.kt`, D-112): **Same**, **Adapted** (how) or **This device only** (why). Summary:

| Area | Attached session | Why |
|---|---|---|
| Transfers: rows, glyphs, queue numbers, Completed sort, folders and categories, selection, swipes, drag | Same | |
| Start, Pause, Skip, Download again, Remove, Move to top/bottom/position, Clear completed, speed limit, battery saver | Same, run on the host (preflight there) | Host's run and battery |
| Library: tree, filter, sort, categories, Archive tab, Refresh, add files to the queue | Same, host's cache; Refresh asks the host | |
| History, Saved, Diagnostics, Power | Same, the host's | They describe the host's storage and downloads |
| Destinations, sorting folders, Move to…, default download folder, add/remove/restore/delete archived torrents, Saved actions, Watched, auto-sorting switch, Retry now, Restart from zero, Rescan the queue, Undo | Same: asked here, run by the host's session controller (D-114) | |
| Choosing a folder | The host folder browser: the host's storages, then their folders | The system picker sees only this device |
| Import of the archive file, Storage volumes (grants) | This device only: "runs on <host> itself" | The file and the grants are the host's |
| Diagnostics → Self-check | The host's checks; fixes that need no screen apply from here | Others need the host's own settings pages |
| Settings | The host's session settings, then this device's own (`22-settings.md`, D-109) | Device settings (accounts, notifications, remote access, updates) are each device's own |
| Android permission prompts (All files access, SD card grant, battery exemption), pairing approval, onboarding, API key, updater | This device only: "Do this on <host>" | Need the host's own system dialogs, or are secrets |
| Interrupted-download and restore banners, reconcile scan | This device only; the host runs them and its results arrive in the synced tables | They inspect storage |
| Saved: whether each copy is here, away or missing | The host's checks, sent by its session controller | They inspect the host's storage |
| Opening or sharing a saved file, download notifications | This device only | The file is on the host; the host notifies |
| Private jobs, Guest and Viewer (later) | Filtered by the host before sending | Privacy and roles |

## Session controller (D-114)
- For each attached device on protocol 4, the host runs a **session controller**: its own Library view model without a screen (`LibraryViewModel` with `headless`), for the active account. No launch refresh, storage scans or backups: the host's own session does those. A change of the active account starts a new one; it ends with the connection.
- A question is asked on the attaching device from its mirror, with the same dialog (move started files?, which jobs go to the new folder?, remove from TorBox?). The answer travels as an **action** (`req` with op `act` and an `act` object: `setDestination`, `relocate`, `addTorrents`, `removeTorrents`, `restoreTorrent`, `forgetArchived`, Saved actions, `watched`, `setAutoSort`, `retryNow`, `restartFromZero`, `rescanQueue`, `downloadAgain`, `cancelMove`, `undo`). The controller works it out again from the host's own data and storage and runs it through the same code as a tap on the host: the same checks, logs and messages.
- What the controller says goes to that device only, as `notice`. A change it can undo goes out as `undo` (id, text); Undo in the snackbar sends `act` `undo` with the id. The last 8 stay undoable.
- `ctl` (host → device) carries what the controller does for the device: a file move in progress (Cancel sends `cancelMove`), adding torrents (i/N and results), and Saved: each record's state on the host, the host's mounted storages, whether it is checking, and the offer to look for a relinked torrent's other missing files. Sent when it changes, at most once a second (10 s in battery saver), always the latest.
- The space and write checks of Move to… and of a new default folder run on the host; a problem comes back in the reply and shows in the dialog as it would on the host.
- Adding torrents sends the Add sheet (text, a `.torrent` file in base64, name, seeding); the reply carries what is left in the sheet and every result. Restoring from the Archive uses the host's own record, which keeps the `.torrent` bytes.
- **Host folder browser**: request `dirs` lists the host's storages (path null) or the folders in one folder on them (hidden folders left out); a path outside the host's storages is refused. Choosing a folder anywhere in an attached session (destinations, Move to…, default folder, Find it…) uses it; the quick choices list the host's storages.
- A host before 0.7.1 doesn't know `act`: the device says "Update TBxDM on <host> to do this from here".

## Sync (D-111)
- The attaching device keeps a **mirror** of each paired host: a Room database with the app's own schema, `library-remote-<first 16 hex of the fingerprint>.db`, in app-private storage. Forget deletes it. The screens read the mirror exactly as they read this device's database.
- Protocol 3 adds two frames. `sub` (attaching device): the stream groups wanted now and, per stream, the version it holds. `rows` (host): stream, version, either a full snapshot or the rows changed and removed since the last `rows` on this connection; a body over 16 KiB travels deflated and base64-encoded (`z`).
- Streams, by group: **core** (queue, meta: refresh time and auto-sorting), **library** (torrents, files, torrent records, categories, destination rules), **history** (journal), **saved** (endpoints, saved files, watched). Core is always sent while attached; the others while a screen that shows them is open (Library, Transfers' Completed and Saved need library; History needs history; Saved and Completed need saved), and once after attaching.
- A version is a hash of the stream's rows. On attach, a stream whose version matches the mirror's is not sent; otherwise it comes whole, then as changes. A change is sent at most once a second (every 10 s in battery saver, `20-power.md`), always the latest.
- A `.torrent` file's bytes stay on the host (the Archive shows "file kept on <host>").
- The run (`run`) and host details (`info`) frames stay as in protocol 1; `run` adds the wait text. A host on protocol 2 sends no `rows`: the strip says "Update TBxDM on <host> for this view".

## Drift guard (D-112)
Remote sessions must keep pace with the app. Shared composables and the shared view model make most changes reach them by construction. Everything else is declared: `SessionParityTest` fails the build when a navigation destination, a public view model operation or a Room table has no entry in `SessionParity.kt`, when an operation marked Same has no protocol operation, when a table marked Same has no sync stream, or when a session controller action (D-114) is used by no entry or an entry names one that doesn't exist. CLAUDE.md states the invariant.

## Storage
- Each host's mirror: `library-remote-<16 hex>.db` (above). Deleted when the host is forgotten.
- Paired devices and remembered hosts: `files/remote/peers.json` in app-private storage (fingerprints, names, nicknames, notes, address, port, last seen in UTC). Never backed up (the app has no backup).
- Hosting settings (on, port, device name): shared preferences `remote`.
- Settings (D-109): request `setting` (registry id in `setting`, the value in `text`) changes one session setting on the host, checked against its registry and the values its own screen offers; the reply says what was set or why not.
- Power (D-102): requests `power` (the host's power records, one summary line each, newest first) and `saver` (`on`/`off`). The remote top bar carries the host's battery saver icon; the remote Diagnostics view has a **Power** button that lists the records with Copy all. Its log-detail chips say they set what the host records from now on; Filter searches the lines already there.
- Self-check (D-105): request `selfCheck` returns the host's check results in the reply's `checks`; with a fix's name in `text` it applies that fix first, for fixes that need no screen only (`21-self-check.md`). On an attached session, Diagnostics → **Self-check** shows them (D-110).
- Host battery (D-103): while hosting, the host follows Android's battery broadcast and sends its battery % and charging state in `info` when the whole percent or charging changes. The remote strip reads "On phone · Connected · battery 72%, charging · 1 attached".
