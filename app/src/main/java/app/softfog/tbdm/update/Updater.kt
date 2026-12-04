package app.softfog.tbdm.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Environment
import android.os.StatFs
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.BuildConfig
import app.softfog.tbdm.download.DownloadRunner
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.download.SpeedMeter
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.roundedEta
import app.softfog.tbdm.ui.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** What the updater is doing now (spec 12-updates.md). */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** [done] of [total] counts only bytes that cross the network; copied parts of the installed APK are free. */
    data class Downloading(val done: Long, val total: Long, val bytesPerSecond: Long, val etaSeconds: Long?, val note: String) : UpdateState
    /** Committed; Android shows its own confirmation, then replaces the app. */
    data object Installing : UpdateState
    data object NeedsInstallPermission : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Looks for newer builds on GitHub and updates the app in place (spec 12-updates.md, D-042, D-043).
 * Checks are rate limited ([CheckLimits]); the update is rebuilt from the installed APK plus
 * the changed byte ranges ([DeltaPlanner]), streamed into a PackageInstaller session and
 * verified against the release's SHA-256 before it is committed.
 */
class Updater(
    private val context: Context,
    private val http: OkHttpClient,
    val store: UpdateStore,
    private val downloads: DownloadRunner,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null
    private val notifier = UpdateNotifier(context)

    /** True from the start of an install until it ends: only then does the state show in the shade. */
    @Volatile private var installing = false

    init {
        scope.launch {
            _state.collect { s ->
                if (!installing) return@collect
                if (s is UpdateState.Idle || s is UpdateState.Checking) { notifier.clear(); installing = false } else notifier.show(s)
                if (s is UpdateState.Failed || s == UpdateState.NeedsInstallPermission) installing = false
            }
        }
    }

    /** Android's confirmation screen was started; the notification can reopen it. */
    fun confirmation(intent: Intent) = notifier.confirmation(intent)

    /** The newest build if it is newer than the installed one, else null. */
    val available: kotlinx.coroutines.flow.Flow<UpdateRelease?> = store.data.map { d ->
        d.latest?.takeIf { Releases.isNewer(it, BuildConfig.BUILD_RUN, AppInfo.APP_VERSION) }
    }

    private val busy get() = job?.isActive == true

    /** Automatic check at app start, within the limits and the chosen schedule. Does nothing otherwise. */
    fun checkOnOpen() = launch { check(silent = true) }

    /** The "Check now" button: always allowed unless GitHub's limit is used up. */
    fun checkNow() = launch { check(silent = false) }

    fun install(release: UpdateRelease) = launch { doInstall(release) }

    fun cancel() { job?.cancel() }

    suspend fun setSchedule(schedule: UpdateSchedule) = store.update { it.copy(schedule = schedule.name) }

    fun dismissFailure() { if (_state.value is UpdateState.Failed || _state.value == UpdateState.NeedsInstallPermission) _state.value = UpdateState.Idle }

    private fun launch(block: suspend () -> Unit) {
        if (busy) return
        job = scope.launch { block() }
    }

    // ---- checking

    private suspend fun check(silent: Boolean) {
        val now = System.currentTimeMillis()
        val d = store.current()
        val gate = if (silent) CheckLimits.silent(now, d.limits, UpdateSchedule.of(d.schedule)) else CheckLimits.manual(now, d.limits)
        if (gate is Gate.Wait) {
            // A silent check that isn't due stays quiet; a manual one explains itself.
            if (!silent) _state.value = UpdateState.Failed("${gate.why}. Try again after ${stamp(gate.untilMs)}.")
            return
        }
        AppLog.i("Update") { "Check (${if (silent) "silent" else "manual"}) starting" }
        _state.value = UpdateState.Checking
        store.update { it.copy(limits = CheckLimits.recordRequest(now, it.limits, silent)) }
        try {
            val req = Request.Builder().url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "tbdm/${AppInfo.APP_VERSION}")
                .apply { d.etag?.let { header("If-None-Match", it) } }
                .build()
            http.newCall(req).execute().use { r ->
                val remaining = r.header("x-ratelimit-remaining")?.toIntOrNull()
                val reset = r.header("x-ratelimit-reset")?.toLongOrNull()
                val done = System.currentTimeMillis()
                when {
                    r.code == 304 || r.code == 200 -> {
                        val latest = if (r.code == 200) Releases.latest(r.body.string()) else d.latest
                        val newer = latest?.takeIf { Releases.isNewer(it, BuildConfig.BUILD_RUN, AppInfo.APP_VERSION) }
                        val result = when {
                            latest == null -> "Checked ${stamp(done)}: no usable build found"
                            newer != null -> "Checked ${stamp(done)}: build ${newer.run} (${newer.versionName ?: "?"}) is available"
                            else -> "Checked ${stamp(done)}: up to date"
                        }
                        store.update {
                            it.copy(
                                limits = CheckLimits.recordAnswer(done, it.limits, remaining, reset, ok = true),
                                etag = if (r.code == 200) r.header("ETag") else it.etag,
                                latest = latest,
                                lastResult = result,
                            )
                        }
                        AppLog.i("Update") { result }
                        _state.value = UpdateState.Idle
                    }
                    else -> {
                        val limited = r.code == 403 || r.code == 429
                        val msg = if (limited) "GitHub refused the check (request limit?)" else "GitHub answered HTTP ${r.code}"
                        store.update {
                            it.copy(limits = CheckLimits.recordAnswer(done, it.limits, remaining, reset, ok = false), lastResult = "Checked ${stamp(done)}: $msg")
                        }
                        _state.value = if (silent) UpdateState.Idle else UpdateState.Failed(msg + if (limited && reset != null) "; resets ${stamp(reset * 1000)}" else "")
                    }
                }
            }
        } catch (e: CancellationException) {
            _state.value = UpdateState.Idle
            throw e
        } catch (e: Exception) {
            val msg = if (e is IOException) "No connection to GitHub (${e.message ?: e.javaClass.simpleName})" else "Couldn't read GitHub's answer (${e.message ?: e.javaClass.simpleName})"
            store.update { it.copy(lastResult = "Checked ${stamp(System.currentTimeMillis())}: $msg") }
            _state.value = if (silent) UpdateState.Idle else UpdateState.Failed(msg)
        }
    }

    // ---- installing

    private suspend fun doInstall(rel: UpdateRelease) {
        installing = true
        AppLog.i("Update") { "Install of build ${rel.run} (${rel.size} bytes) requested" }
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsInstallPermission
            return
        }
        val free = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrNull()
        if (free != null && free < rel.size + MARGIN) {
            _state.value = UpdateState.Failed("Not enough free space: the update needs about ${formatBytes(rel.size + MARGIN)} and ${formatBytes(free)} is free.")
            return
        }
        // The app restarts after the update, so a running download is paused first; its partial files resume afterwards.
        if (downloads.state.value.running) DownloadService.pause(context)
        _state.value = UpdateState.Downloading(0, rel.size, 0, null, "Planning the update")
        val seedFile = File(context.applicationInfo.sourceDir)
        try {
            val plan = try {
                withContext(Dispatchers.IO) {
                    RandomAccessFile(seedFile, "r").use { seed ->
                        val p = DeltaPlanner.plan(DeltaPlanner.parseZip(RemoteSource(rel)), DeltaPlanner.parseZip(FileSource(seed)), rel.size)
                        p
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
            var attempt = plan ?: DeltaPlanner.full(rel.size)
            var note = if (plan != null) "Fetching only what changed" else "Downloading the whole APK (the delta couldn't be planned)"
            while (true) {
                try {
                    AppLog.i("Update") { "Staging: $note; fetching ${DeltaPlanner.fetchBytes(attempt)} of ${rel.size} bytes" }
                    val id = stage(rel, attempt, seedFile, note)
                    UpdatedReceiver.markPending(context)
                    commit(id)
                    _state.value = UpdateState.Installing
                    return
                } catch (e: UpdateException) {
                    // A delta that doesn't verify falls back to the whole file once; then it is a real failure.
                    if (attempt.any { it.kind == SegmentKind.Copy }) {
                        attempt = DeltaPlanner.full(rel.size)
                        note = "The rebuilt APK didn't verify (${e.message}); downloading the whole APK"
                    } else throw e
                }
            }
        } catch (e: CancellationException) {
            UpdatedReceiver.clearPending(context)
            _state.value = UpdateState.Failed("Update cancelled; nothing was installed.")
            throw e
        } catch (e: Exception) {
            AppLog.e("Update", e) { "Install failed" }
            UpdatedReceiver.clearPending(context)
            _state.value = UpdateState.Failed("Update failed: ${e.message ?: e.javaClass.simpleName}. Nothing was installed.")
        }
    }

    /** Writes the new APK into a PackageInstaller session and checks its SHA-256. Returns the session id. */
    private suspend fun stage(rel: UpdateRelease, plan: List<Segment>, seedFile: File, note: String): Int = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(rel.size)
        }
        val id = installer.createSession(params)
        val session = installer.openSession(id)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val meter = SpeedMeter()
            val fetchTotal = DeltaPlanner.fetchBytes(plan)
            var fetched = 0L
            var written = 0L
            var lastUi = 0L
            fun progress(force: Boolean = false) {
                val t = System.nanoTime()
                if (!force && t - lastUi < UI_INTERVAL_NS) return
                lastUi = t
                val speed = meter.sample(fetched)
                _state.value = UpdateState.Downloading(fetched, fetchTotal, speed, if (speed > 0) roundedEta((fetchTotal - fetched) / speed) else null, note)
            }
            session.openWrite("base.apk", 0, rel.size).use { out ->
                RandomAccessFile(seedFile, "r").use { seed ->
                    val buf = ByteArray(BUFFER)
                    for (seg in plan) {
                        if (seg.kind == SegmentKind.Copy) {
                            seed.seek(seg.seedOff)
                            var left = seg.length
                            while (left > 0) {
                                coroutineContext.ensureActive()
                                val n = seed.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n < 0) throw UpdateException("The installed APK ended early")
                                out.write(buf, 0, n); md.update(buf, 0, n)
                                left -= n; written += n
                            }
                        } else {
                            var pos = seg.start
                            var attempts = 0
                            while (pos < seg.end) {
                                try {
                                    rangeStream(rel.url, pos, seg.end) { bytes, n ->
                                        out.write(bytes, 0, n); md.update(bytes, 0, n)
                                        pos += n; written += n; fetched += n
                                        progress()
                                    }
                                } catch (e: IOException) {
                                    if (++attempts >= TRIES) throw UpdateException("Network failure at byte $pos: ${e.message}", e)
                                    delay(2_000L * attempts)
                                }
                            }
                        }
                    }
                }
                progress(force = true)
                if (written != rel.size) throw UpdateException("wrote $written of ${rel.size} bytes")
                val hex = md.digest().joinToString("") { "%02x".format(it) }
                if (hex != rel.sha256) throw UpdateException("checksum differs from GitHub's")
                session.fsync(out)
            }
            id
        } catch (e: Throwable) {
            runCatching { session.abandon() }
            throw e
        } finally {
            session.close()
        }
    }

    private fun commit(sessionId: Int) {
        val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
        context.packageManager.packageInstaller.openSession(sessionId).use { it.commit(pi.intentSender) }
    }

    /** Called by [InstallResultReceiver] when Android reports the install failed or was declined. */
    fun installFailed(message: String) {
        AppLog.i("Update") { "Installer reported a failure: $message" }
        UpdatedReceiver.clearPending(context)
        _state.value = UpdateState.Failed(message)
    }

    // ---- HTTP ranges

    /** Streams bytes [start, end) with ONE Range header; [sink] gets each chunk. */
    private suspend fun rangeStream(url: String, start: Long, end: Long, sink: (ByteArray, Int) -> Unit) {
        val req = Request.Builder().url(url).header("Range", "bytes=$start-${end - 1}").header("User-Agent", "tbdm/${AppInfo.APP_VERSION}").build()
        http.newCall(req).execute().use { r ->
            if (r.code != 206) throw UpdateException("Server answered HTTP ${r.code} to a range request")
            if (r.header("Content-Range")?.startsWith("bytes $start-") != true) throw UpdateException("Unexpected Content-Range ${r.header("Content-Range")}")
            val input = r.body.byteStream()
            val buf = ByteArray(BUFFER)
            var got = 0L
            while (got < end - start) {
                coroutineContext.ensureActive()
                val n = input.read(buf, 0, minOf(buf.size.toLong(), end - start - got).toInt())
                if (n < 0) throw IOException("short read")
                sink(buf, n); got += n
            }
        }
    }

    /** Small reads (zip structure) of the release asset; blocking, called on the IO dispatcher. */
    private inner class RemoteSource(private val rel: UpdateRelease) : ByteSource {
        override val size get() = rel.size
        override fun read(start: Long, length: Int): ByteArray {
            val req = Request.Builder().url(rel.url).header("Range", "bytes=$start-${start + length - 1}").header("User-Agent", "tbdm/${AppInfo.APP_VERSION}").build()
            http.newCall(req).execute().use { r ->
                if (r.code != 206) throw UpdateException("Server answered HTTP ${r.code} to a range request")
                return r.body.bytes().also { if (it.size != length) throw UpdateException("Short range answer") }
            }
        }
    }

    private class FileSource(private val f: RandomAccessFile) : ByteSource {
        override val size get() = f.length()
        override fun read(start: Long, length: Int): ByteArray {
            val b = ByteArray(length)
            f.seek(start); f.readFully(b)
            return b
        }
    }

    /** For sentences the user reads: local time (D-045). */
    private fun stamp(ms: Long) = LocalTime.dateTime(ms)

    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/koedx/tbdm/releases?per_page=30"
        private const val BUFFER = 64 * 1024
        private const val MARGIN = 32L * 1024 * 1024
        private const val TRIES = 5
        private const val UI_INTERVAL_NS = 250_000_000L
    }
}
