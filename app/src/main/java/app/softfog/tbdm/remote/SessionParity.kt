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

    /** [act]: for [Op.ACT], the [Act] (by its serial name) the host's session controller runs (D-114). */
    data class Entry(val parity: Parity, val kind: Kind, val op: String? = null, val why: String = "", val act: String? = null)

    private fun view() = Entry(Parity.Same, Kind.View)
    private fun read() = Entry(Parity.Same, Kind.Read)
    private fun same(op: String) = Entry(Parity.Same, Kind.Action, op)
    /** Runs in the host's session controller (D-114). */
    private fun act(name: String) = Entry(Parity.Same, Kind.Action, Op.ACT, act = name)
    /** Asked here from the mirror; the answer goes to the host as [name]. */
    private fun asks(name: String) = Entry(Parity.Same, Kind.View, Op.ACT, act = name)
    /** The host's session controller calls it for an attached device; not called on one. */
    private fun controller() = Entry(Parity.ThisDeviceOnly, Kind.Action, why = "the host's session controller runs it for an attached device (D-114)")
    private fun here(why: String) = Entry(Parity.ThisDeviceOnly, Kind.Action, why = why)

    /** Bottom navigation destinations (`Dest`). */
    val destinations: Map<String, Entry> = mapOf(
        "Library" to read(),
        "Transfers" to read(),
        "History" to read(),
        "Saved" to Entry(Parity.Same, Kind.Read, Op.ACT, act = "recheckSaved"),
    )

    /** Other screens and controls reached from the main ones. */
    val screens: Map<String, Entry> = mapOf(
        "Diagnostics" to Entry(Parity.Adapted, Kind.Read, Op.LOG, "host's log and log detail; Clear and Share stay with the host"),
        "Power" to Entry(Parity.Adapted, Kind.Read, Op.POWER, "host's battery saver and run summaries; test switches are for testing on the host itself"),
        "SpeedLimit" to same(Op.SPEED_CAP),
        "BatterySaver" to same(Op.SAVER),
        "StartPause" to same(Op.START),
        "Retries" to Entry(Parity.Adapted, Kind.Action, Op.SETTING, "through the host's Settings (D-109)"),
        "DownloadLocation" to act("relocate"),
        "HostFolderBrowser" to Entry(Parity.Adapted, Kind.Read, Op.DIRS, "the host's folders, listed by the host: Android's picker sees only this device"),
        "StorageVolumes" to here("granting a card needs the host's own system dialogs"),
        "AddTorrent" to act("addTorrents"),
        "OfflineBanner" to here("this device's connection; the host's own connection is what counts"),
        "WhatDoesTheAppSee" to here("this device's own checks"),
        "SelfCheck" to Entry(Parity.Adapted, Kind.Read, Op.SELF_CHECK, "the host's checks; only fixes that need no screen apply from here"),
        "Settings" to Entry(Parity.Adapted, Kind.Action, Op.SETTING, "the host's session settings, then this device's own (D-109)"),
        "ShowRules" to act("setShows"),
        "Accounts" to here("API keys never leave the device"),
        "AccountSwitcher" to Entry(Parity.Adapted, Kind.Action, Op.ACCOUNT, "lists the host's accounts (no keys) and switches the host's Library, as one shared session does (D-118); this device's own accounts join it with private jobs (D-082)"),
        "AccountMarkers" to Entry(Parity.Same, Kind.View, why = "the host's markers, from its account list in info (D-118)"),
        "Onboarding" to here("needs this device's API key"),
        "About" to here("this install's version and updater"),
        "RemoteAccess" to here("pairing and hosting need this device's own prompts"),
        "UpdateHost" to Entry(Parity.Adapted, Kind.Action, Op.UPDATE, "started from here; Android's confirmation needs a tap on the host (D-116) unless Shizuku installs it silently there"),
        "Drawer" to Entry(Parity.Adapted, Kind.View, why = "Storage, Diagnostics and Settings open the host's; TorBox account, Remote access and the version footer stay this device's (D-115, D-119)"),
        "BarStyle" to Entry(Parity.Same, Kind.View, why = "the viewing device's own choice, like its gestures"),
        "TapTraces" to Entry(Parity.Same, Kind.View, why = "the viewing device's own Developer mode; a host shows its own traces when an attached device's action runs there"),
        "Gestures" to Entry(Parity.Adapted, Kind.View, why = "the viewing device's own edge swipe and swipe actions, like other view preferences (D-115)"),
    )

    /** Public operations of `LibraryViewModel`. */
    val viewModel: Map<String, Entry> = mapOf(
        "startOnHost" to same(Op.START),
        "dismissHostAsk" to view(),
        "pauseOnHost" to same(Op.PAUSE),
        "setAutoSort" to act("setAutoSort"),
        "setShowFolders" to act("setShowFolders"),
        // Smart rename (D-143): asked where files are queued; an attached device's adds go to the host, which renames them only when set to Always.
        "setSmartRename" to here("smart rename is set on the device that downloads; the host's own Settings set it there"),
        "applyRenames" to here("the review follows a queue add made on this device; an attached device's adds are renamed by the host's Always"),
        "keepNames" to here("the review follows a queue add made on this device"),
        "dismissRename" to here("the review follows a queue add made on this device"),
        "refreshStorage" to Entry(Parity.Adapted, Kind.Read, why = "an attached session shows the host's free space from its info; the host's volume size isn't sent (D-138)"),
        "showInfo" to read(),
        "collectDraft" to read(),
        "torrentNameOf" to read(),
        "collectPreview" to read(),
        "collectIntoShow" to asks("setShows"),
        "chooseShow" to asks("setShows"),
        "forgetShowRule" to asks("setShows"),
        // The rule tester reads the mirror and runs the pattern on this device; the host checks saved rules itself (self-check).
        "testShowRule" to read(),
        "torrentNamesNow" to read(),
        "saveShowRule" to asks("setShows"),
        "orderShowRules" to asks("setShows"),
        "restoreNames" to asks("restoreNames"),
        "restoreFromSession" to controller(),
        "applyShowsFromSession" to controller(),
        "organizeScan" to read(),
        "organize" to asks("setShows"),
        "categoryInfo" to read(),
        "sortDiagnostics" to read(),
        "askRemoveTorrents" to asks("removeTorrents"),
        "setLibraryCategories" to view(),
        "setCompletedView" to view(),
        "setFacet" to view(),
        "movableSelection" to view(),
        "movableIn" to view(),
        "selectOnly" to view(),
        "openInSaved" to view(),
        "takeSavedQuery" to view(),
        "clearFacets" to view(),
        "preflight" to Entry(Parity.Adapted, Kind.Read, Op.START, "the host runs its own preflight when asked to start"),
        "restartFromZero" to act("restartFromZero"),
        "clearProblems" to Entry(Parity.Adapted, Kind.View, why = "the host's problem list stays on the host; its count shows in the strip"),
        "tapSort" to view(),
        "setSort" to view(),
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
        "downloadAgain" to act("downloadAgain"),
        "moveGroup" to same(Op.MOVE),
        "jobFor" to read(),
        "removeFromQueue" to same(Op.REMOVE),
        "removeCompleted" to same(Op.REMOVE),
        "confirmRemove" to same(Op.REMOVE),
        "cancelRemove" to view(),
        "moveInQueue" to same(Op.MOVE),
        "chooseDestination" to asks("setDestination"),
        "rulesInside" to read(),
        "chooseCategory" to asks("setDestination"),
        "applyFromSession" to controller(),
        "previewRelocation" to read(),
        "chooseDefaultDestination" to asks("relocate"),
        "moveSelectedJobsTo" to asks("relocate"),
        "setRelocateTicks" to view(),
        "cancelRelocate" to view(),
        "confirmRelocate" to act("relocate"),
        "relocateFromSession" to controller(),
        "confirmDestination" to act("setDestination"),
        "cancelDestination" to view(),
        "cancelMove" to act("cancelMove"),
        "tap" to view(),
        "closeDetails" to view(),
        "offerUndo" to view(),
        "expandAllBelow" to view(),
        "collapseAllBelow" to view(),
        "refreshAfterChange" to same(Op.REFRESH),
        "refresh" to same(Op.REFRESH),
        "retryNow" to act("retryNow"),
        "restoreJobs" to here("the queue backup is in the host's storage; the host offers it itself"),
        "dismissRestore" to view(),
        "queueInterrupted" to here("interrupted files are found by scanning the host's storage"),
        "say" to view(),
        "rescanQueue" to act("rescanQueue"),
        "diagnosticReport" to here("this device's own checks"),
        "keyReplaced" to here("API keys never leave the device"),
        "backupNow" to here("the queue backup is written to the host's storage by the host"),
        "close" to controller(),
        "switchAccount" to Entry(Parity.Adapted, Kind.Action, Op.ACCOUNT, "switches the host's Library to one of its accounts (D-118)"),
        "setAccountFilter" to view(),
        "expandAll" to view(),
        "collapseAll" to view(),
    )

    /** Public operations of `SavedController` (Saved view, relink, Watched). */
    val saved: Map<String, Entry> = mapOf(
        "recheck" to act("recheckSaved"),
        "infer" to here("reads storage; runs on the host after its own refresh"),
        "rename" to act("renameEndpoint"), "keepSuggestedName" to act("keepSuggestedName"), "addDevice" to act("addDevice"),
        "removeEndpoint" to act("removeEndpoint"), "forget" to act("forgetSaved"),
        "openRelink" to view(), "closeRelink" to view(), "relinkTo" to act("relinkTo"), "relinkIn" to act("relinkIn"),
        "markElsewhere" to act("markElsewhere"), "addDeviceAndMark" to act("addDeviceAndMark"),
        "confirmRebase" to act("confirmRebase"), "cancelRebase" to act("cancelRebase"),
        "askMarkSaved" to view(), "cancelMarkSaved" to view(), "markSavedOn" to act("markSavedOn"),
        "markWatched" to act("watched"), "clearWatched" to act("watched"),
    )

    /** Public operations of `TorrentsController` (add, remove, Archive, restore). */
    val torrents: Map<String, Entry> = mapOf(
        "openAdd" to view(), "openFromIntent" to here("a link opened on this device is added to the session open here"),
        "editText" to view(), "pickFile" to view(), "closeAdd" to view(), "add" to act("addTorrents"),
        "addFromSession" to controller(),
        "askRemove" to asks("removeTorrents"), "cancelRemove" to view(), "confirmRemove" to act("removeTorrents"),
        "removeFromSession" to controller(),
        "tapSort" to view(), "setQuery" to view(),
        "askRestore" to view(), "cancelRestore" to view(), "confirmRestore" to act("restoreTorrent"),
        "restoreFromSession" to controller(),
        "askForget" to view(), "cancelForget" to view(), "confirmForget" to act("forgetArchived"),
        "checkImport" to here("the archive file is in the host's storage; the host offers it itself"),
        "importArchive" to here("the archive file is in the host's storage"),
        "dismissImport" to view(), "archiveFilePath" to here("a path in this device's storage"),
    )

    /** Room tables: Same means synced to the mirror by a stream (`Sync.streams`). */
    val tables: Map<String, Entry> = mapOf(
        "torrent" to read(), "file" to read(), "queue_item" to read(), "download_journal" to read(), "download_session" to read(), "file_name" to read(),
        "destination_rule" to read(), "endpoint" to read(), "saved_file" to read(), "watched" to read(),
        "torrent_category" to read(), "torrent_record" to Entry(Parity.Adapted, Kind.Read, why = "a .torrent file's bytes stay on the host, which restores from its own record"),
        "meta" to Entry(Parity.Adapted, Kind.Read, why = "only the refresh time, auto-sorting and show folders (setting and smart folders) come from the host; the rest are the viewer's own view preferences"),
    )
}
