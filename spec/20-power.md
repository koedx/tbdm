# Power

Downloads are often left running with the screen off or overnight. The app's own work during a run must stay small next to the network transfer itself. Battery use is measured per run so changes can be compared on the device.

## Always on (D-093, D-094)
- **Disk writes in 1 MiB chunks.** Network reads arrive in pieces of about 8 KiB; the downloader collects them in a 1 MiB buffer and writes once it is full, at the end of the file, and on every way out (pause, lost connection, error), so the partial file still holds every byte received. On Android 11+ each write to shared storage passes through FUSE, so small writes cost CPU there (UNVERIFIED how much on the user's phone; the power records measure it).
- **Update pace follows the screen.** The in-app progress (`RunState`) changes at most 4 times a second with the screen on and every 5 s with it off. The notification is redrawn once a second with the screen on and every 15 s with it off; turning the screen on, or switching battery saver, redraws it at once. A file's start, end and the run's end always update at once.
- **Wi-Fi lock (D-101).** The download service holds a Wi-Fi lock (`WIFI_MODE_FULL_HIGH_PERF`) for the whole run, released when it ends. With the screen off Android otherwise lets Wi-Fi drop into power save; on the user's phone a screen-off run averaged 0.46 MB/s against 1.4 to 1.7 MB/s before, and a run three times slower keeps the radio and CPU awake three times longer per GiB (UNVERIFIED that power save is the cause and that the lock fixes it; the power records compare). The mode is deprecated on API 34+ (UNVERIFIED whether it still has an effect there).
- **Library tree.** The tree is rebuilt only when the queue, library, filter or marks change. The live bytes of the file downloading now (sampled once a second) are applied only to that file's row and the folders above it.

## Battery saver (D-096)
- A battery icon at the top of Library and Transfers (first action, before sort) and a switch in Diagnostics → Power. Off by default; kept across restarts. Each switch shows a message saying what changed.
- On: the notification is redrawn every 5 s with the screen on and once a minute with it off; its title ends in "· saver" and its expanded text says how often it updates. The in-app progress changes once a second with the screen on and every 30 s with it off. Hosting (`18-sessions.md`) sends run state every 10 s instead of every second, and holds its wake lock only while a device is attached.
- Downloads themselves (order, resume, speed limit) are the same in both modes.

## Power records (D-095)
- Each run (the download service's start to its end) records: start and end (UTC, Z), duration, bytes received, files finished, the mode it started with (saver, the three test switches, hosting) and whether it changed during the run, the network at the start (Wi-Fi, mobile data, Bluetooth, Ethernet, VPN, other), seconds with the screen on, process CPU time, battery % and charge counter (µAh) at start and end, temperature at start and end, whether the device charged at any point, and the counts of disk writes, notification redraws and progress updates.
- Derived figures: average speed; mAh used and mAh per GiB (when the device reports its charge counter), else % per GiB; CPU seconds per GiB; share of time with the screen on. Per-GiB figures are left out below 0.25 GiB.
- Kept in app-private `files/power/runs.jsonl`, newest 100. A log line under "Power" at the start, every 10 minutes during the run, and at the end with the whole record.
- Diagnostics → Power shows battery saver, the test switches, the battery now, and the records newest first, with Copy all (one line a run) and Clear. A record from a run that charged is marked as not comparable, and one whose mode changed says so.
- In a session (`18-sessions.md`), the attaching device reads the host's records (Diagnostics → Power, with Copy all) and switches the host's battery saver from its top bar (D-103).

## Test switches
- Diagnostics → Power: **Write 1 MiB at a time** (off = write each read as it arrives) **Calm notification with the screen off** (off = once a second) and **Keep Wi-Fi at full speed** (off = no Wi-Fi lock). All on by default; turning one off restores the earlier behaviour so its cost can be measured. They are recorded with each run.

## Comparing with another app
- Android's own estimate per app: `adb shell dumpsys batterystats --reset` before the run, then `adb shell dumpsys batterystats app.softfog.tbdm` (or the other app's package) after it. Battery saver records and this estimate together show what the app costs per GiB.
