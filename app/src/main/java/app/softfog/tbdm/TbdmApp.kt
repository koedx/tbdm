package app.softfog.tbdm

import app.softfog.tbdm.remote.GuestJobs
import app.softfog.tbdm.remote.PrivateKeys
import app.softfog.tbdm.remote.SentJobs
import app.softfog.tbdm.ui.common.ViewPrefs
import app.softfog.tbdm.ui.settings.GestureSettings
import android.app.Application
import app.softfog.tbdm.api.TorBoxApi
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.data.ProfileStore
import app.softfog.tbdm.download.DownloadRunner
import app.softfog.tbdm.download.FileDownloader
import app.softfog.tbdm.download.SpeedCap
import app.softfog.tbdm.download.RetrySettings
import app.softfog.tbdm.net.NetworkMonitor
import app.softfog.tbdm.power.Power
import app.softfog.tbdm.power.PowerMonitor
import app.softfog.tbdm.storage.SafBackend
import app.softfog.core.ApkVariant
import app.softfog.core.SoftFog
import app.softfog.core.SoftFogConfig
import app.softfog.core.update.BusyHook
import app.softfog.core.update.Readiness
import app.softfog.core.update.UpdateChannel
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.remote.HostServer
import app.softfog.tbdm.remote.HostingService
import app.softfog.tbdm.remote.PeerStore
import app.softfog.tbdm.remote.Sessions
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Application object: holds the few long-lived pieces the screens share. Small enough
 * that a dependency-injection library isn't worth it yet.
 */
class TbdmApp : Application() {
    lateinit var graph: AppGraph
        private set
    lateinit var busyHook: TbdmBusyHook
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        // Android's list of mounted storage decides whether a card is in (spec 09-storage.md).
        app.softfog.tbdm.download.StorageAccess.mountedKeys = {
            app.softfog.tbdm.storage.Volumes.mounted(this).map { app.softfog.tbdm.data.volumeKey(it.root.path) }.toSet().ifEmpty { null }
        }
        graph = AppGraph(this)
        busyHook = TbdmBusyHook(this, graph)
        // softfog core: in-app updater, About, licences and changelog (D-056).
        SoftFog.init(
            this,
            SoftFogConfig(
                appName = "TBxDM",
                icon = R.drawable.ic_launcher_foreground,
                version = AppInfo.VERSION,
                repo = "koedx/tbdm",
                apks = listOf(ApkVariant("tbdm-*.apk")),
                noticeAsset = "licenses/NOTICE.txt",
                aboutLibraries = R.raw.aboutlibraries,
                changelogAsset = "changelog/CHANGELOG.md",
                busy = busyHook,
                updatedNote = "Downloads paused for the update pick up where they stopped.",
                // The updater's steps go into Diagnostics (filter "Update").
                log = { line -> AppLog.i("Update") { line } },
            ),
        )
        // Tap traces run only on the Dev channel (Developer options in About).
        app.softfog.tbdm.dev.Trace.init(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            SoftFog.updater.store.data.collect { app.softfog.tbdm.dev.Trace.devChannel = it.channel == UpdateChannel.Dev }
        }
        retireOldUpdater()
        forgetRemovedAccounts()
        // Hosting restarts with the app if it was on (spec 18-sessions.md, Hosting); after a reboot
        // or an update, BootReceiver starts the app for this (D-107).
        if (graph.peers.hosting.value) HostingService.start(this)
    }

    /**
     * tbdm's own updater (0.4.3 to 0.5.0) followed dev builds and kept its state in a DataStore
     * file and two notification channels. Once, on the first start after moving to softfog core:
     * keep following dev builds (tbdm has no stable release yet), then remove the old state (D-056).
     */
    /**
     * Deletes the cache of each account removed in Settings (D-118). Done at the next start, when
     * nothing has its database open any more; a session's mirrors ("remote-…") are not accounts.
     */
    private fun forgetRemovedAccounts() {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val keep = graph.profiles.profiles.first().mapTo(HashSet()) { it.id }
            // No profiles read (none yet, or unreadable settings): never guess, keep every cache.
            if (keep.isEmpty()) return@launch
            databaseList().filter { it.startsWith("library-") && it.endsWith(".db") }
                .map { it.removePrefix("library-").removeSuffix(".db") }
                .filter { id -> !id.startsWith("remote-") && id !in keep }
                .forEach { id ->
                    AppLog.i("Accounts") { "Deleted the cache of a removed account" }
                    deleteDatabase("library-$id.db")
                }
        }
    }

    private fun retireOldUpdater() {
        val old = File(filesDir, "datastore/updates.preferences_pb")
        if (!old.exists()) return
        SoftFog.updater.showDevOptions()
        SoftFog.updater.setChannel(UpdateChannel.Dev)
        getSystemService(NotificationManager::class.java)?.run {
            deleteNotificationChannel("update_progress")
            deleteNotificationChannel("updates")
        }
        old.delete()
        AppLog.i("Update") { "Moved to softfog core's updater: Dev channel kept, old update state removed" }
    }
}

/**
 * Before an update replaces the app (D-060): a running download is paused (its partial file
 * resumes later) and the hook waits up to 8 s for the run to stop. It then answers Ready even if
 * the run hasn't stopped yet: being replaced mid-write is the same as a crash, which the sidecar
 * and the reconcile scan already recover from, so an update never waits on a stuck download.
 * Downloads paused for the update resume on their own: when the update is abandoned
 * ([installAbandoned]), or on the first start of the new version ([resumeAfterUpdate]).
 */
class TbdmBusyHook(private val context: Context, private val graph: AppGraph) : BusyHook {
    private val prefs = context.getSharedPreferences("tbdm_update_busy", Context.MODE_PRIVATE)

    override suspend fun prepareForInstall(): Readiness {
        val s = graph.downloads.state.value
        if (!s.running) return Readiness.Ready
        AppLog.i("Update") { "Pausing the download run for the update (file ${s.index}/${s.count})" }
        // commit, not apply: the process may be replaced soon after.
        prefs.edit().putBoolean(KEY_RESUME, true).putString(KEY_BUILD, thisBuild()).commit()
        DownloadService.pause(context, forUpdate = true)
        val stopped = withTimeoutOrNull(8_000) { graph.downloads.state.first { !it.running } }
        AppLog.i("Update") { if (stopped != null) "Download run paused; ready" else "Download run still stopping after 8 s; ready anyway (it resumes from its partial file)" }
        return Readiness.Ready
    }

    override fun installAbandoned() {
        if (!prefs.getBoolean(KEY_RESUME, false)) return
        prefs.edit().putBoolean(KEY_RESUME, false).apply()
        AppLog.i("Update") { "Update abandoned: resuming the download run" }
        // Android 12+ may refuse a foreground service start from the background; then Start in the app resumes it.
        runCatching { DownloadService.start(context) }.onFailure { e -> AppLog.e("Update", e) { "Couldn't resume the download run: ${e.message}" } }
    }

    /**
     * The user paused (D-061): their choice wins over a resume the update planned. A run the user
     * had already paused is never resumed by an update, since only a running run sets the flag.
     */
    fun userPaused() {
        if (prefs.getBoolean(KEY_RESUME, false)) {
            prefs.edit().putBoolean(KEY_RESUME, false).apply()
            AppLog.i("Update") { "Paused by the user: it won't resume after the update" }
        }
    }

    /**
     * Called when Android reports the app was replaced (D-146), and on a real start of the app as
     * the fallback; the flag makes the second call do nothing. Resumes downloads paused for an update
     * that went through (D-144). Only when this is a different build from the one that paused: a
     * flag left by an install that failed without telling the updater is cleared, never acted on,
     * so a later ordinary start never begins downloads the user didn't start.
     */
    fun resumeAfterUpdate() {
        if (!prefs.getBoolean(KEY_RESUME, false)) return
        val pausedBy = prefs.getString(KEY_BUILD, null)
        prefs.edit().putBoolean(KEY_RESUME, false).remove(KEY_BUILD).apply()
        if (!ResumeRule.updateWentThrough(pausedBy, thisBuild())) {
            AppLog.i("Update") { "Downloads were paused for an update that didn't install: they stay paused (Resume to go on)" }
            return
        }
        AppLog.i("Update") { "First start after the update: resuming the download run it paused" }
        runCatching { DownloadService.start(context) }.onFailure { e -> AppLog.e("Update", e) { "Couldn't resume the download run: ${e.message}" } }
    }

    private fun thisBuild() = ResumeRule.build(BuildConfig.APP_VERSION, BuildConfig.BUILD_RUN, BuildConfig.COMMIT)

    private companion object {
        const val KEY_RESUME = "resume_after_update"
        const val KEY_BUILD = "paused_by_build"
    }
}

/**
 * When downloads start by themselves (D-061, D-144): only a run the update itself paused, and only
 * once a different build is running. Pure, so the JVM tests cover it.
 */
object ResumeRule {
    fun build(version: String, run: Int, commit: String) = "$version/$run/$commit"

    /** A missing build (a flag written before D-144) counts as not gone through: never guess. */
    fun updateWentThrough(pausedBy: String?, current: String) = pausedBy != null && pausedBy != current
}

class AppGraph(app: Application) {
    /** One HTTP client for the whole app. No logging interceptor: URLs can carry the API key. */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val profiles = ProfileStore(app)

    private val context = app.applicationContext

    fun api(apiKey: String) = TorBoxApi(http, apiKey)

    /**
     * Every account's cache read together, browsing [profile]'s library (D-118); one database
     * instance per profile, shared.
     */
    fun library(profile: Profile) = LibraryRepository(context, profile, profiles, http)

    /** A session's mirror of a host (D-111): one database with the host's accounts. */
    fun mirrorLibrary(profile: Profile) = LibraryRepository(context, profile, profiles, http, single = true)

    /** The one download queue runner (strictly one file at a time, app-wide). */
    /** Picks how each path is written: directly, or through a granted SD card folder (D-031). */
    val storage = SafBackend.router(context)

    /** The download speed cap (D-054). */
    val speedCap = SpeedCap(context)

    /** Battery use: saver mode, test switches, screen state and per-run power records (spec 20-power.md). */
    val power = Power(context)
    val powerMonitor = PowerMonitor(context, power)

    /** Android's view of the connection, from its network callbacks (D-104). */
    val network = NetworkMonitor(context)

    /** Retries per file, longest wait, lazy rounds (D-104). */
    val retrySettings = RetrySettings(context)

    /** Edge swipe for ☰ and swipe actions on jobs, this device's own (D-115). */
    val gestures = GestureSettings(context)

    /** View preferences chosen on the views, this device's own (D-129): the Library's details sheet. */
    val viewPrefs = ViewPrefs(context)

    val downloads = DownloadRunner(
        FileDownloader(http, storage, speedLimit = { speedCap.limit.value }, writeChunk = power::writeChunk, counters = power.counters),
        power,
        network,
        retry = { retrySettings.policy.value },
        storage = storage,
    )

    /** Sessions (spec 18-sessions.md): known devices and hosting settings, the host side, and the open remote session. */
    val peers = PeerStore(context)
    val host by lazy { HostServer(context, this, peers) }
    val sessions = Sessions(context, peers)

    /** Private jobs and jobs from other devices' own accounts (D-122): the host's side, this person's key, and what this device sent where. */
    val guestJobs = GuestJobs(storage) { host.takeIf { it.listening.value } }
    val privateKeys = PrivateKeys(context)
    val sentJobs = SentJobs(context)

    init { downloads.guests = guestJobs }
}
