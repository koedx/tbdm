# History (D-062, D-128)

The History view (navigation bar, D-055) reads the download journal (`08-downloads.md`, D-059). One screen: a usage chart on top and the log below, as Android's Data usage and Battery usage screens do (D-128).

## Usage chart (D-128)
- **Scale:** a segmented button, **Day · Week · Month · Year** (Week by default, kept while the screen is). Day has 24 hourly bars, Week 7 daily bars (weeks start on Monday), Month one bar a day, Year 12 monthly bars. Days and hours are local (device time zone); stored times stay UTC.
- **Period:** ‹ title › under it ("Today, Dec 14", "Dec 8 – 14", "December", "2026"; the year only when not this year). ‹ and › step one period; a horizontal swipe on the chart does the same. › stops at the period holding today, ‹ at the one holding the oldest download. Switching scale keeps today's period when today is in view, otherwise the one holding the period's first day.
- **Total:** the bytes in large type, then files and average speed (bytes fetched ÷ seconds spent downloading, so idle time between files doesn't lower it).
- **Bars:** bytes per hour, day or month; empty slots show a hairline. Two dashed gridlines with their sizes (half and full height). Labels under the bars: hours 0, 6, 12, 18; weekday names; every 7th day of a month; month initials.
- **Tap a bar** to select that hour, day or month: it stays bright, the others dim, the title becomes the slice ("Thu, Dec 11") with a **Whole period ×** chip, and the total adds "of <period total> in <period>". Tapping the bar again or the chip goes back to the whole period. Stepping or switching scale clears the selection.
- **Long press a bar** to open it on the finer scale: a month of Year opens as Month, a day of Week or Month opens as Day. Day has no finer scale.
- A download counts, whole, in the hour, day and month it **finished**, so bars, totals and the log always agree.
- Drawn with a Compose Canvas (no chart library).
- Top bar subtitle: all downloads ever and their total size.

## Log
- Shows what the chart shows (the period, or the tapped bar), newest first, under headers with their file count, bytes and average speed: by hour for Day and for a tapped day, by day for Week and Month and for a tapped month of Year, by month for a whole Year. Month headers fold (start folded); hour and day headers are listed open.
- Each download: name; size, start–finish in local time, duration; average and peak speed ("resumed (last session …)" when the figures cover only the final session); destination folder.
- The scale, period, bar and grouping logic is plain Kotlin (`HistoryModel`: `Scale`, `Window`, `bars`, `grain`, `groups`, `canStep`), unit-tested.

## Data
- The journal is append-only and kept forever (about 200 bytes a download); clearing Transfers never touches it. Downloads from before 0.5.4 were not recorded.
