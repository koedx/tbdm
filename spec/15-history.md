# History (D-062)

The History view (navigation bar, D-055) reads the download journal (`08-downloads.md`, D-059). One screen, dashboard on top and the log below, as Android's Data usage screen does.

## Dashboard
- Period chips: **7 days** (default), **30 days**, **This month**, **Month ▾** (a menu of the months that have downloads, newest first). Days are local days (device time zone); stored times stay UTC.
- Totals card: files, bytes downloaded, average speed (bytes fetched ÷ seconds spent downloading, so idle time between files doesn't lower it).
- Bar chart: bytes per day for every day of the period (empty days at zero), oldest left, with the first and last dates and the peak day's bytes. Drawn with a Compose Canvas (no chart library).
- Top bar subtitle: all downloads ever and their total size.

## Log
- Shows the selected period, newest first.
- Downloads of the last 7 days are listed in full: name; size, start–finish in local time, duration; average and peak speed ("resumed (last session …)" when the figures cover only the final session); destination folder.
- Older downloads sit under collapsible headers **Year › Month › Week** (weeks start on Monday), each with its file count, bytes and average speed; all start collapsed. Expanding a week lists its downloads in full.
- The grouping and period logic is plain Kotlin (`HistoryModel`), unit-tested.

## Data
- The journal is append-only and kept forever (about 200 bytes a download); clearing Transfers never touches it. Downloads from before 0.5.4 were not recorded.
