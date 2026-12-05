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
import app.softfog.tbdm.update.UpdateStore
import app.softfog.tbdm.update.Updater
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

    /** Looks for new builds and updates the app in place (spec 12-updates.md). */
    val updater = Updater(context, http, UpdateStore(context), downloads)
}
