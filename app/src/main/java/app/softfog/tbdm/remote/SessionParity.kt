package app.softfog.tbdm.remote

/**
 * The drift guard for sessions (D-112, spec 18-sessions.md, Drift guard): what an attached
 * session does with each screen, view model operation and table. `SessionParityTest` fails the
 * build when something is missing here, so every new feature decides its remote behaviour when it
 * is built.
 */
object SessionParity {
    enum class Parity {
        /** Works the same on an attached session. */
        Same,
        /** Works on an attached session, changed as [Entry.why] says. */
        Adapted,
        /** Only on this device, for the reason in [Entry.why]. */
        ThisDeviceOnly,
    }

    enum class Kind {
        /** The viewer's own state (selection, sort, dialogs open): local by design, nothing to send. */
        View,
        /** Reads the session's data (the mirror on an attached session). */
        Read,
        /** Changes the session: on an attached session it must reach the host through [Entry.op]. */
        Action,
    }

    data class Entry(val parity: Parity, val kind: Kind, val op: String? = null, val why: String = "")

    private fun view() = Entry(Parity.Same, Kind.View)
    private fun read() = Entry(Parity.Same, Kind.Read)
    private fun same(op: String) = Entry(Parity.Same, Kind.Action, op)
    private const val NEXT = "0.7.1, through the session controller (D-113); says so meanwhile"
    private fun later() = Entry(Parity.Adapted, Kind.Action, why = NEXT)
    private fun here(why: String) = Entry(Parity.ThisDeviceOnly, Kind.Action, why = why)

    /** Bottom navigation destinations (`Dest`). */
    val destinations: Map<String, Entry> = mapOf(
        "Library" to read(),
        "Transfers" to read(),
        "History" to read(),
        "Saved" to Entry(Parity.Adapted, Kind.Read, why = "records from the host; whether each copy is visible is checked on the host in 0.7.1"),
    )

    /** Other screens and controls reached from the main ones. */
    val screens: Map<String, Entry> = mapOf(
        "Diagnostics" to Entry(Parity.Adapted, Kind.Read, Op.LOG, "host's log and log detail; Clear and Share stay with the host"),
        "Power" to Entry(Parity.Adapted, Kind.Read, Op.POWER, "host's battery saver and run summaries; test switches stay on the host until 0.7.1"),
        "SpeedLimit" to same(Op.SPEED_CAP),
        "BatterySaver" to same(Op.SAVER),
        "StartPause" to same(Op.START),
        "Retries" to later(),
        "DownloadLocation" to later(),
        "StorageVolumes" to later(),
        "AddTorrent" to later(),
        "OfflineBanner" to here("this device's connection; the host's own connection is what counts"),
        "WhatDoesTheAppSee" to here("this device's own checks"),
        "SelfCheck" to Entry(Parity.Adapted, Kind.Read, Op.SELF_CHECK, "the host's checks; only fixes that need no screen apply from here"),
        "Settings" to Entry(Parity.Adapted, Kind.Read, why = "this device's settings; session settings that act on the host (speed limit, battery saver) reach it, the others come with remote settings"),
        "Accounts" to here("API keys never leave the device"),
        "Onboarding" to here("needs this device's API key"),
        "About" to here("this install's version and updater"),
        "RemoteAccess" to here("pairing and hosting need this device's own prompts"),
    )

    /** Public operations of `LibraryViewModel`. */
    val viewModel: Map<String, Entry> = mapOf(
        "startOnHost" to same(Op.START),
        "dismissHostAsk" to view(),
        "pauseOnHost" to same(Op.PAUSE),
        "setAutoSort" to later(),
        "categoryInfo" to read(),
        "askRemoveTorrents" to later(),
        "setLibraryCategories" to view(),
        "setCompletedView" to view(),
        "setHideSaved" to view(),
        "setHideWatched" to view(),
        "preflight" to Entry(Parity.Adapted, Kind.Read, Op.START, "the host runs its own preflight when asked to start"),
        "restartFromZero" to later(),
        "clearProblems" to Entry(Parity.Adapted, Kind.View, why = "the host's problem list stays on the host; its count shows in the strip"),
        "tapSort" to view(),
        "setQuery" to view(),
        "clearCompleted" to same(Op.CLEAR_COMPLETED),
        "toggleMark" to view(),
        "selectAllShown" to view(),
        "invertShown" to view(),
        "clearSelection" to view(),
        "queueSelection" to same(Op.ADD),
        "dequeueSelection" to same(Op.REMOVE),
        "skipSelection" to same(Op.SKIP),
        "selectedJobs" to view(),
        "toggleJob" to view(),
        "toggleAllJobs" to view(),
        "moveSelectedToTop" to same(Op.MOVE),
        "unskipSelection" to same(Op.UNSKIP),
        "dequeueSelectedJobs" to same(Op.REMOVE),
        "skipSelectedJobs" to same(Op.SKIP),
        "removeJobNow" to Entry(Parity.Adapted, Kind.Action, Op.REMOVE, "no Undo on a host yet"),
        "toggleSkip" to same(Op.SKIP),
        "moveJobTo" to same(Op.MOVE),
        "quickToggle" to same(Op.ADD),
        "confirmQueueAdd" to same(Op.ADD),
        "cancelQueueAdd" to view(),
        "downloadAgain" to later(),
        "moveGroup" to same(Op.MOVE),
        "jobFor" to read(),
        "removeFromQueue" to same(Op.REMOVE),
        "removeCompleted" to same(Op.REMOVE),
        "confirmRemove" to same(Op.REMOVE),
        "cancelRemove" to view(),
        "moveInQueue" to same(Op.MOVE),
        "chooseDestination" to later(),
        "chooseCategory" to later(),
        "previewRelocation" to later(),
        "chooseDefaultDestination" to later(),
        "moveSelectedJobsTo" to later(),
        "setRelocateTicks" to view(),
        "cancelRelocate" to view(),
        "confirmRelocate" to later(),
        "confirmDestination" to later(),
        "cancelDestination" to view(),
        "cancelMove" to here("moves run on the device that started them"),
        "tap" to view(),
        "expandAllBelow" to view(),
        "collapseAllBelow" to view(),
        "refreshAfterChange" to same(Op.REFRESH),
        "refresh" to same(Op.REFRESH),
        "retryNow" to later(),
        "restoreJobs" to here("the queue backup is in the host's storage; the host offers it itself"),
        "dismissRestore" to view(),
        "queueInterrupted" to here("interrupted files are found by scanning the host's storage"),
        "say" to view(),
        "rescanQueue" to here("rescans read the host's storage"),
        "diagnosticReport" to here("this device's own checks"),
        "keyReplaced" to here("API keys never leave the device"),
        "backupNow" to here("the queue backup is written to the host's storage by the host"),
    )

    /** Public operations of `SavedController` (Saved view, relink, Watched). */
    val saved: Map<String, Entry> = mapOf(
        "recheck" to here("visibility checks read storage; the host's in 0.7.1"),
        "infer" to here("reads storage; runs on the host"),
        "rename" to later(), "keepSuggestedName" to later(), "addDevice" to later(), "removeEndpoint" to later(),
        "forget" to later(), "openRelink" to later(), "closeRelink" to view(), "relinkTo" to later(), "relinkIn" to later(),
        "markElsewhere" to later(), "addDeviceAndMark" to later(), "confirmRebase" to later(), "cancelRebase" to view(),
        "askMarkSaved" to later(), "cancelMarkSaved" to view(), "markSavedOn" to later(),
        "markWatched" to later(), "clearWatched" to later(),
    )

    /** Public operations of `TorrentsController` (add, remove, Archive, restore). */
    val torrents: Map<String, Entry> = mapOf(
        "openAdd" to later(), "openFromIntent" to here("a link opened on this device is added here"),
        "editText" to view(), "pickFile" to view(), "closeAdd" to view(), "add" to later(),
        "askRemove" to later(), "cancelRemove" to view(), "confirmRemove" to later(),
        "tapSort" to view(), "setQuery" to view(),
        "askRestore" to later(), "cancelRestore" to view(), "confirmRestore" to later(),
        "askForget" to later(), "cancelForget" to view(), "confirmForget" to later(),
        "checkImport" to here("the archive file is in the host's storage"), "importArchive" to here("the archive file is in the host's storage"),
        "dismissImport" to view(), "archiveFilePath" to here("a path in this device's storage"),
    )

    /** Room tables: Same means synced to the mirror by a stream (`Sync.streams`). */
    val tables: Map<String, Entry> = mapOf(
        "torrent" to read(), "file" to read(), "queue_item" to read(), "download_journal" to read(),
        "destination_rule" to read(), "endpoint" to read(), "saved_file" to read(), "watched" to read(),
        "torrent_category" to read(), "torrent_record" to Entry(Parity.Adapted, Kind.Read, why = "a .torrent file's bytes stay on the host"),
        "meta" to Entry(Parity.Adapted, Kind.Read, why = "only the refresh time and auto-sorting come from the host; the rest are the viewer's own view preferences"),
    )
}
