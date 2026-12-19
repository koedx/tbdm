# History (D-062, D-128, D-141)

The History view (navigation bar, D-055) reads the download journal (`08-downloads.md`, D-059) and the download sessions (D-141). One screen: a usage chart on top and the log below, as Android's Data usage and Battery usage screens do (D-128).

## Usage chart (D-128)
- **Scale:** a segmented button, **Day · Week · Month · Year** (Week by default, kept while the screen is). Day has 24 hourly bars, Week 7 daily bars (weeks start on Monday), Month one bar a day, Year 12 monthly bars. Days and hours are local (device time zone); stored times stay UTC.
- **Period:** ‹ title › under it ("Today, Dec 14", "Dec 8 – 14", "December", "2026"; the year only when not this year). ‹ and › step one period; a horizontal swipe on the chart does the same. › stops at the period holding today, ‹ at the one holding the oldest download. Switching scale keeps today's period when today is in view, otherwise the one holding the period's first day.
- **Total:** the bytes fetched in what is shown (what the bars hold) in large type, then the files finished and the average speed (bytes fetched ÷ seconds spent downloading, over every session, so idle time between files or sessions doesn't lower it).
- **Bars:** bytes per hour, day or month; empty slots show a hairline. Two dashed gridlines with their sizes (half and full height). Labels under the bars: hours 0, 6, 12, 18; weekday names; every 7th day of a month; month initials.
- **Tap a bar** to select that hour, day or month: it stays bright, the others dim, the title becomes the slice ("Thu, Dec 11") with a **Whole period ×** chip, and the total adds "of <period total> in <period>". Tapping the bar again or the chip goes back to the whole period. Stepping or switching scale clears the selection.
- **Long press a bar** to open it on the finer scale: a month of Year opens as Month, a day of Week or Month opens as Day. Day has no finer scale.
- Bars hold bytes **when they were fetched** (D-141): each session's bytes spread evenly over its time (a session is one steady download), so a 400 MiB file fetched over three sessions on two days counts on both days. A file finished before sessions were recorded (0.7.28) counts its final session over its time and the rest at the moment it finished, as before. Files are counted where they finished.
- Drawn with a Compose Canvas (no chart library).
- Top bar subtitle: all downloads ever and their total size.

## Log
- Shows what the chart shows (the period, or the tapped bar), newest first, under headers with their file count, bytes and average speed: by hour for Day and for a tapped day, by day for Week and Month and for a tapped month of Year, by month for a whole Year. Month headers fold (start folded); hour and day headers are listed open.
- Each file is one line, listed where it finished: name; size, first start to finish in local time, time spent downloading and "in N sessions"; average and peak speed over all of them; destination folder. A file not finished yet is listed where its last session ended: "Not finished · <on disk> of <size> · last <time>".
- **Sessions (D-141):** a file downloaded in more than one session shows › and opens (tap) to one line per session: start–end, bytes, average speed and how it ended (finished, paused, connection lost, server error, failed, switched to an earlier file, downloading, or cut off when the app stopped mid-session). Sessions under 2 minutes apart are one line unless the first was paused (by the user, an update or the app stopping), so a flapping connection doesn't list a dozen sessions. Lines under 1 MiB fold into "+ N short tries · <bytes>" (unless every line is that small). Files finished before 0.7.28 have no sessions; their line keeps "resumed (last session …)" when the figures cover only the final session.
- The scale, period, bar, session and grouping logic is plain Kotlin (`HistoryModel`: `Scale`, `Window`, `roots`, `usage`, `bars`, `runs`, `grain`, `groups`, `canStep`), unit-tested.

## Data
- The journal is append-only and kept forever (about 200 bytes a download); clearing Transfers never touches it. Downloads from before 0.5.4 were not recorded.
- **Download sessions (D-141):** table `download_session` (schema 11), one row per network session of a file: start, end, bytes on disk at start and end, seconds, peak speed, outcome, profile. The runner writes the row once bytes arrive, checkpoints it every 60 s and closes it when the download stops, so a crash loses a minute at most (the row stays "running" and reads "cut off"). A session that fetched nothing leaves no row. Sessions hang under the first journal entry of their file that finished after they started; later ones make an unfinished line. About 150 bytes a session; kept forever with the journal.
