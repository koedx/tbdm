# Sessions: hosting and attaching

A **session** is one TBxDM's queue, downloads, storage and log, running on that device. Any TBxDM can **host** its session on the local network; another TBxDM **attaches** to it and controls it, like `tmux attach`: the work keeps running on the host, and detaching (or the network dropping) changes nothing there (D-074). Several devices can attach at once. The goal is managing the phone's queue and reading its Diagnostics from the tablet.

Built in 0.6.0: hosting, pairing, the Owner role, the Sessions drawer and the remote Transfers, Library and Diagnostics. Decided but not built yet (D-081, D-084): the Guest and Viewer roles, private jobs (`19-private-jobs.md`), History and Saved of a remote session, an outbox that sends adds made while detached, and pulling one's private blobs over the session.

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
- Frames from the attaching device: `hello` (name, app version, protocol 1, probe flag), `req` (id, operation, arguments), `ping`. From the host: `welcome` (host name, status: `ok`, `pairing`, `probe`), `queue` (the whole job list, on every change), `run` (the run state, at most once a second; every 10 s in battery saver, `20-power.md`), `info` (host name, active account, default folder, speed cap, attached devices, log level, battery saver, battery % and charging), `reply` (id, ok, message, payload), `notice` (another device's change, for a snackbar), `bye` (reason).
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

## Sessions drawer (D-077)
- A Material 3 modal navigation drawer from the left, opened by ☰ at the top left of Library, Transfers, History and Saved (and of a remote session). It doesn't open by swiping: Material's drawer takes horizontal swipes across the whole screen, which would clash with swiping jobs, and on gesture navigation the back gesture takes the edge. A swipe closes it.
- Rows: **This device** first, then each remembered host: name (nickname rules above), address, last seen (local time). The open session is highlighted. Tap opens that session; this device's own session keeps running.
- Row ⋮: **Edit** (nickname, note, address and port), **Forget** (asks first).
- Bottom: **Add session** and **Remote access** (shows "Hosting · 2 attached" or "Not hosting").

## Remote session screen (D-077)
- Top bar: ☰, the host's name and "Owner · <ip>", Refresh (reconnect), ⋮ (Speed limit, Disconnect). Under it, a strip in the tertiary container colour: "On <host> · Connected · 2 attached", or "Connecting…", "Waiting for <host> to accept, code 123 456", "Reconnecting… (last seen 10:42)", or the error, so it is always clear whose queue is shown.
- A navigation bar with **Transfers**, **Library** and **Diagnostics** (the host's).
- **Transfers:** the host's run strip (file i/N, %, speed, time left, Start or Pause) and its jobs in Active and Completed tabs, as in the local view (state, size, progress, position). Tap a job for Move to top, Move to bottom, Move to position…, Skip or Download again, and Remove (asks first when the file is partly downloaded). Completed has Clear completed (asks first).
- **Library:** the host's active account's torrents from its cache, newest first, with a filter (ranked fuzzy match on torrent names) and Refresh (the host refreshes from TorBox). Tap a torrent to list its files with checkboxes; **Add N to queue** appends the selected files that aren't queued yet, in tree order.
- **Diagnostics:** the host's log (newest 100,000 characters), with level chips (the host's log level), a text filter, Refresh and Copy.
- Detached or offline, the screen keeps showing the last state, labelled with when it was received, and actions say "Not connected".

## Storage
- Paired devices and remembered hosts: `files/remote/peers.json` in app-private storage (fingerprints, names, nicknames, notes, address, port, last seen in UTC). Never backed up (the app has no backup).
- Hosting settings (on, port, device name): shared preferences `remote`.
- Power (D-102): requests `power` (the host's power records, one summary line each, newest first) and `saver` (`on`/`off`). The remote top bar carries the host's battery saver icon; the remote Diagnostics view has a **Power** button that lists the records with Copy all. Its log-detail chips say they set what the host records from now on; Filter searches the lines already there.
- Self-check (D-105): request `selfCheck` returns the host's check results in the reply's `checks`; with a fix's name in `text` it applies that fix first, for fixes that need no screen only (`21-self-check.md`). The remote Diagnostics view has a **Self-check** button.
- Host battery (D-103): while hosting, the host follows Android's battery broadcast and sends its battery % and charging state in `info` when the whole percent or charging changes. The remote strip reads "On phone · Connected · battery 72%, charging · 1 attached".
