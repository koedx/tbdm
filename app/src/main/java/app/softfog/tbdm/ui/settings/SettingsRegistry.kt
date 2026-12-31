package app.softfog.tbdm.ui.settings

/**
 * Every user setting, declared once (spec 22-settings.md, D-108). The Settings screen draws its
 * rows from this list, and later the session protocol and the host's supported-settings list come
 * from it too, so a setting can't exist in one place and not the others. `SettingsSyncTest` keeps
 * it, the code that stores values, the ⋮ menus and the spec's table in step.
 */
enum class SettingScope {
    /** Belongs to the device that runs the queue: the host's value while attached to a session. */
    Session,

    /** Always this device's own, also while attached to a session. */
    Device,
}

enum class SettingSection(val title: String) {
    Account("TorBox account"),
    Downloads("Downloads"),
    /** Where files go on disk (D-142): sorting folders and show folders; their paths are tidied. */
    TidyPaths("Tidy paths"),
    Storage("Storage"),
    Display("Display"),
    Gestures("Gestures"),
    Notifications("Notifications"),
    Remote("Remote access"),
    Troubleshooting("Troubleshooting"),
    About("About"),
}

data class SettingDef(
    /** Stable id: used by the screen, the spec table and (later) the session protocol. */
    val id: String,
    val section: SettingSection,
    val scope: SettingScope,
    /** The row's title in Settings, word for word. */
    val title: String,
    /**
     * Where its value lives: `prefs:<file>/<key>` (shared preferences), `datastore:<key>` (the
     * `settings` DataStore) or `meta:<key>` (the account's library database). Empty for rows that
     * only show a state or open a screen.
     */
    val stores: List<String> = emptyList(),
    /** An Owner attached to a session may change it on the host (0.6.17). */
    val remote: Boolean = false,
    /** Also offered as a quick action in an ⋮ menu (the only settings allowed there). */
    val quickAction: Boolean = false,
    /** Developer mode: its row shows only on the Dev update channel. */
    val devOnly: Boolean = false,
)

object SettingsRegistry {
    val all: List<SettingDef> = listOf(
        SettingDef("accounts", SettingSection.Account, SettingScope.Device, "TorBox accounts", listOf("datastore:profiles", "datastore:active_profile", "datastore:next_profile_ordinal")),
        SettingDef("speedLimit", SettingSection.Downloads, SettingScope.Session, "Speed limit", listOf("prefs:downloads/speedCap"), remote = true, quickAction = true),
        SettingDef("retries", SettingSection.Downloads, SettingScope.Session, "Retries", listOf("prefs:downloads/retries", "prefs:downloads/retryMaxWait", "prefs:downloads/lazyRounds"), remote = true),
        SettingDef("batterySaver", SettingSection.Downloads, SettingScope.Session, "Battery saver", listOf("prefs:power/saver"), remote = true),
        SettingDef("autoSort", SettingSection.TidyPaths, SettingScope.Session, "Sort into Shows, Movies, Audiobooks", listOf("meta:auto_sort"), remote = true),
        SettingDef("showFolders", SettingSection.TidyPaths, SettingScope.Session, "One folder per show", listOf("meta:show_folders"), remote = true),
        // Not sent as a value: an attached Owner's screen changes them through setShows.
        SettingDef("showRules", SettingSection.TidyPaths, SettingScope.Session, "Show rules", listOf("meta:show_rules")),
        SettingDef("smartRename", SettingSection.TidyPaths, SettingScope.Session, "Smart rename", listOf("meta:smart_rename")),
        SettingDef("downloadLocation", SettingSection.Storage, SettingScope.Session, "Download location", listOf("datastore:destination"), remote = true),
        SettingDef("storageAccess", SettingSection.Storage, SettingScope.Session, "Storage access"),
        SettingDef("storageVolumes", SettingSection.Storage, SettingScope.Session, "Storage volumes"),
        SettingDef("nameDisplay", SettingSection.Display, SettingScope.Device, "Name display", listOf("prefs:view/nameTorrent", "prefs:view/nameFile")),
        SettingDef("barStyle", SettingSection.Display, SettingScope.Device, "Bar style", listOf("prefs:view/barStyle", "prefs:view/barNames")),
        SettingDef("drawerSwipe", SettingSection.Gestures, SettingScope.Device, "Open the menu by swiping from the edge", listOf("prefs:gestures/drawerSwipe")),
        SettingDef("swipeActions", SettingSection.Gestures, SettingScope.Device, "Swipe actions on jobs", listOf("prefs:gestures/swipeRight", "prefs:gestures/swipeLeft", "prefs:gestures/swipeCompleted")),
        SettingDef("notifications", SettingSection.Notifications, SettingScope.Device, "Notifications"),
        SettingDef("remoteAccess", SettingSection.Remote, SettingScope.Device, "Remote access", listOf("prefs:remote/hosting", "prefs:remote/port", "prefs:remote/name")),
        SettingDef("diagnostics", SettingSection.Troubleshooting, SettingScope.Session, "Diagnostics", listOf("prefs:diagnostics/level", "prefs:power/batch_writes", "prefs:power/calm_screen_off"), remote = true),
        SettingDef("tapTraces", SettingSection.Troubleshooting, SettingScope.Device, "Tap traces", listOf("prefs:dev/tapTraces"), devOnly = true),
        // Kept by SoftFog Core's updater, as is the same switch in About (D-146).
        SettingDef("silentInstall", SettingSection.About, SettingScope.Session, "Install updates silently with Shizuku", remote = true),
        SettingDef("about", SettingSection.About, SettingScope.Device, "About TBxDM"),
    )

    /** Stored values that are not settings, and why: they never show in Settings. */
    val internal: Map<String, String> = mapOf(
        "datastore:onboarded" to "first-run state",
        "prefs:tbdm_update_busy/resume_after_update" to "resume downloads after an update (D-060)",
        "prefs:tbdm_update_busy/paused_by_build" to "the build that paused downloads for an update (D-144)",
        "prefs:remote/askedBattery" to "asked once about battery optimisation",
        "meta:refreshed_at" to "library cache state",
        "meta:categories_seeded" to "library cache state",
        "meta:active_account" to "a session mirror's record of the host's browsing account (D-118)",
        "meta:completed_view" to "view preference, chosen on the view itself",
        "meta:library_categories" to "view preference, chosen on the view itself",
        "prefs:view/detailsSheet" to "view preference, chosen on the view itself (ⓘ in the Library's reach bar, D-129, D-130)",
        "prefs:view/location" to "view preference, chosen on the view itself (Location: Short · Full · Off in Completed's filter menu, D-138)",
        "prefs:view/cleanNames" to "view preference, chosen on the view itself (Names: Clean · Raw in the Library's sort menu, D-133; Saved follows it, D-147)",
    )

    fun byId(id: String): SettingDef = all.first { it.id == id }
}
