package app.softfog.tbdm

import android.app.Application
import app.softfog.tbdm.api.TorBoxApi
import app.softfog.tbdm.data.ProfileStore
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

    fun api(apiKey: String) = TorBoxApi(http, apiKey)
}
