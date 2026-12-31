# Diagnostics

The app keeps its own log so a problem can be found without adb (D-049).

## Log
- File `tbdm.log` in app-private storage (`files/logs/`), rolling over to `tbdm.log.1` at 512 KiB, so it never takes more than about 1 MiB. Not backed up; cleared with the app's data.
- One line per entry: `2026-12-04T10:00:00.123Z I Tag message` (UTC with `Z`; the screen shows local time). A stack trace follows its entry, indented.
- Levels: Errors, Info (default), Debug, Trace. Chosen in Diagnostics, applied at once, kept across restarts. Each level includes the ones before it.
- Every message passes through `Redact` before it is written; the API key and links that carry it never reach the file.
- An uncaught exception is written (with its stack trace) before Android's crash handling continues.
- What is logged: app start; Start/Resume taps and every check they pass or fail; the preflight numbers; the download service's start, end and errors; each file's source, target and result; update checks and installs; moves; reconcile changes (Debug).

## Tap traces (Developer mode)
- On the Dev update channel (Developer options in About), each action shows its function's name and ids or counts at the top of the screen, for 4 seconds, up to 3 at once: `queueSelection · 3 file(s)`. The same line goes to the log with the tag `Tap`. It shows whether a tap reached the right action, also when that action does nothing visible.
- One APK for both channels: on Stable nothing is shown, logged or offered. On Dev it is on until switched off in Settings → Troubleshooting → Tap traces.
- `Trace.tap("<function>")` is the first line of every action; `TraceTest` checks that against `SessionParity`'s actions. View state (selection, sort, dialogs) has none. Actions the app runs itself, such as the refresh at start, show too when they share the function.
- A control built before its function calls `Trace.stub`: `add_to_queue · torrent 123: stub, not wired yet`. None exist now. A larger unfinished feature gets a switch shown only on Dev, added with the first such feature.
- Details hold ids and counts, never names, paths or keys, because logs are shared. Dialogs and sheets are windows above the strip and can cover it; the log has every line.
- `dev/Trace.kt`, `dev/TraceOverlay.kt`.

## Diagnostics screen (Settings → Diagnostics)
- **Self-check** at the top right runs the checks of `21-self-check.md` and offers fixes.
- **Power** at the top right opens battery saver, the test switches and the per-run power records (`20-power.md`).
- Another TBxDM attached to this session reads this log in its remote Diagnostics view (`18-sessions.md`).
- Level chips, a text filter, Refresh, Copy, Share (the newest 100,000 characters as text) and Clear. Shows how many lines and how many bytes the log has. Copy says it worked (`14-ui-conventions.md`, Feedback).
- **Viewer (D-140):** the file is unchanged (UTC, milliseconds, for Copy and Share). The list shows a header per local day (`Sat, Dec 19`, the year when not this year, and the UTC offset), pinned while its lines scroll, and each line starts with its local time of day (`06:52:18`, or `6:52:18 AM` when the system uses a 12-hour clock) and the level letter in its colour (E error, W tertiary, others muted). A long press on a line shows the stored line with **Copy line**. `LogView`, `LogViewTest`.

## Start/Resume button
- Never disabled. A tap that can't act says why in a message.
- A long press on the button, or on the strip's status text, opens a menu: **Start anyway** (skips the move and free-space checks), **Rescan the queue** (re-reads states and sizes from disk while no run is active), **What does the app see?** (a dialog and a log entry with version, destination, storage access, run and move state, job counts per state, the preflight numbers and the first jobs) and **Show log**.
