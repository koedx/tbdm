# Diagnostics

The app keeps its own log so a problem can be found without adb (D-049).

## Log
- File `tbdm.log` in app-private storage (`files/logs/`), rolling over to `tbdm.log.1` at 512 KiB, so it never takes more than about 1 MiB. Not backed up; cleared with the app's data.
- One line per entry: `2026-12-04T10:00:00.123Z I Tag message` (UTC with `Z`; the screen shows local time). A stack trace follows its entry, indented.
- Levels: Errors, Info (default), Debug, Trace. Chosen in Diagnostics, applied at once, kept across restarts. Each level includes the ones before it.
- Every message passes through `Redact` before it is written; the API key and links that carry it never reach the file.
- An uncaught exception is written (with its stack trace) before Android's crash handling continues.
- What is logged: app start; Start/Resume taps and every check they pass or fail; the preflight numbers; the download service's start, end and errors; each file's source, target and result; update checks and installs; moves; reconcile changes (Debug).

## Diagnostics screen (Settings → Diagnostics)
- **Self-check** at the top right runs the checks of `21-self-check.md` and offers fixes.
- **Power** at the top right opens battery saver, the test switches and the per-run power records (`20-power.md`).
- Another TBxDM attached to this session reads this log in its remote Diagnostics view (`18-sessions.md`).
- Level chips, a text filter, Refresh, Copy, Share (the newest 100,000 characters as text) and Clear. Shows how many lines and how many bytes the log has. Copy says it worked (`14-ui-conventions.md`, Feedback).
- **Viewer (D-140):** the file is unchanged (UTC, milliseconds, for Copy and Share). The list shows a header per local day (`Sat, Dec 19`, the year when not this year, and the UTC offset), pinned while its lines scroll, and each line starts with its local time of day (`06:52:18`, or `6:52:18 AM` when the system uses a 12-hour clock) and the level letter in its colour (E error, W tertiary, others muted). A long press on a line shows the stored line with **Copy line**. `LogView`, `LogViewTest`.

## Start/Resume button
- Never disabled. A tap that can't act says why in a message.
- A long press on the button, or on the strip's status text, opens a menu: **Start anyway** (skips the move and free-space checks), **Rescan the queue** (re-reads states and sizes from disk while no run is active), **What does the app see?** (a dialog and a log entry with version, destination, storage access, run and move state, job counts per state, the preflight numbers and the first jobs) and **Show log**.
