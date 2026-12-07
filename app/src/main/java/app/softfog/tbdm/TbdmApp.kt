package app.softfog.tbdm

import android.app.Application
import app.softfog.tbdm.api.TorBoxApi
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.data.ProfileStore
import app.softfog.tbdm.download.DownloadRunner
import app.softfog.tbdm.download.FileDownloader
import app.softfog.tbdm.download.SpeedCap
import app.softfog.tbdm.storage.SafBackend
import app.softfog.core.ApkVariant
import app.softfog.core.AppLicense
import app.softfog.core.AppVersion
import app.softfog.core.SoftFog
import app.softfog.core.SoftFogConfig
import app.softfog.core.update.BusyHook
import app.softfog.core.update.Readiness
import app.softfog.core.update.UpdateChannel
import app.softfog.tbdm.download.DownloadService
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.flow.first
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

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        graph = AppGraph(this)
        // softfog core: in-app updater, About, licences and changelog (D-056).
        SoftFog.init(
            this,
            SoftFogConfig(
                appName = "tbdm",
                icon = R.drawable.ic_launcher_foreground,
                version = AppVersion(AppInfo.APP_VERSION, AppInfo.REVISION_DATE, run = BuildConfig.BUILD_RUN, commit = BuildConfig.COMMIT),
                repo = "koedx/tbdm",
                apks = listOf(ApkVariant("tbdm-*.apk")),
                license = AppLicense("All rights reserved", "SoftFog Studios"),
                noticeAsset = "licenses/NOTICE.txt",
                aboutLibraries = R.raw.aboutlibraries,
                changelogAsset = "changelog/CHANGELOG.md",
                busy = TbdmBusyHook(this, graph),
                updatedNote = "Paused downloads resume when you press Start.",
            ),
        )
        retireOldUpdater()
    }

    /**
     * tbdm's own updater (0.4.3 to 0.5.0) followed dev builds and kept its state in a DataStore
     * file and two notification channels. Once, on the first start after moving to softfog core:
     * keep following dev builds (tbdm has no stable release yet), then remove the old state (D-056).
     */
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
 * Before an update replaces the app: a running download is paused (its partial file resumes later)
 * and the updater waits up to 10 s for it to stop. If the update is abandoned, the paused run
 * starts again on its own (softfog D-005).
 */
private class TbdmBusyHook(private val context: Context, private val graph: AppGraph) : BusyHook {
    @Volatile private var pausedForUpdate = false

    override suspend fun prepareForInstall(): Readiness {
        if (!graph.downloads.state.value.running) return Readiness.Ready
        AppLog.i("Update") { "Pausing the download run for the update" }
        pausedForUpdate = true
        DownloadService.pause(context)
        val stopped = withTimeoutOrNull(10_000) { graph.downloads.state.first { !it.running } }
        return if (stopped != null) Readiness.Ready else Readiness.Busy("a download is still stopping")
    }

    override fun installAbandoned() {
        if (!pausedForUpdate) return
        pausedForUpdate = false
        AppLog.i("Update") { "Update abandoned: resuming the download run" }
        // Android 12+ may refuse a foreground service start from the background; then Start in the app resumes it.
        runCatching { DownloadService.start(context) }.onFailure { e -> AppLog.e("Update", e) { "Couldn't resume the download run: ${e.message}" } }
    }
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

    /** The cached library of [profile]; shares one database instance per profile. */
    fun library(profile: Profile) = LibraryRepository(context, profile, profiles, http)

    /** The one download queue runner (strictly one file at a time, app-wide). */
    /** Picks how each path is written: directly, or through a granted SD card folder (D-031). */
    val storage = SafBackend.router(context)

    /** The download speed cap (D-054). */
    val speedCap = SpeedCap(context)

    val downloads = DownloadRunner(FileDownloader(http, storage) { speedCap.limit.value })
}
