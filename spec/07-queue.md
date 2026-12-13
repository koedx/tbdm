# Queue

Starting, pausing and resuming downloads is also possible from the library view (`05-tree-ui.md`). The Queue view is for managing jobs: order, removal, per-item pause, destination and the speed cap. From 0.4.2 it is the second view of the main screen (Library | Queue, D-036); until then it is a separate screen.

- Files are queued only by an action (Add to queue) on a selection (D-052); there is one list of jobs, stored as `queue_item` (`04-library-cache.md`).
- Download order is the order files were added. One Add appends the selected files in tree order.
- A job stays until the user removes it, with a confirmation (D-033). Finished jobs stay as Completed, in the Transfers view's Completed tab, until cleared there (Clear completed, with Undo; D-059). Unchecking in the tree asks first when it would remove jobs, and says how many are partly downloaded. Removing a job never deletes its file.
- Job states: queued, downloading, paused, completed, skipped, needs attention (with the reason).
- **Move to…** (D-070): with jobs selected, in the command bar's ⋮ on Active and as a button on Completed. Choices: **Default folder** (the jobs follow the default from then on, also when it changes), each storage's `Download/torbox`, or Choose folder…. Each selected job gets a file rule; files on disk are moved (copy, check, remove; a running download is paused first if its file moves), after the same write and space checks as a default change (`09-storage.md`). Progress shows in the move strip.
- A job that doesn't go to the default folder carries a badge under its status, in the tertiary accent: an SD card glyph (`sd_card`) and "<card> › <folder>" on a card, else a folder glyph (`drive_file_move`) and the folder's name. Jobs going to the default show none (user choice 2026-12-09: badges mark the exception).
- The "Saving to <default> ›" line above the navigation bar opens the default folder chooser.
- Reorder by dragging a row's grip (`sh.calvin.reorderable`), or "Move to position…" (numeric dialog) and "Move to top". Swipe right pauses or resumes an item; swipe left removes it at once with an Undo snackbar, except a partly downloaded job (or the one downloading now), which asks first (D-057). Settings → Gestures turns each swipe off (D-115).
- Only jobs still to download (queued, downloading, paused, needs attention) are numbered, 1..N with no gaps; finished and skipped jobs have no number (D-089). Stored order keeps them first, so the number shown is the stored position. When a job finishes or is skipped, the ones below move up; a new job is numbered right after the last one still to download; Download again or unskip puts a job at the end; Undo of a skip puts it back at its number. Queues stored by 0.6.6 or earlier are renumbered once.
- Moving an item reflows the ones below.
- Out-of-range or invalid input warns and moves the item to the nearest legal position (1..N, N = jobs still to download).
- Each profile has its own queue (`03-accounts-onboarding.md`).
- One queue holds the jobs of every profile; each job records its profile and shows its account marker when the queue mixes accounts (D-080, `03-accounts-onboarding.md`; not built yet).
- Queue items whose file has disappeared from TorBox are flagged and kept until removed (`04-library-cache.md`).
