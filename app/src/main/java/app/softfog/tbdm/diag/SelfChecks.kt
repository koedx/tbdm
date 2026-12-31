package app.softfog.tbdm.diag

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.data.ArchiveFileDoc
import app.softfog.tbdm.data.FOLLOW_DEFAULT
import app.softfog.tbdm.data.volumeKey
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.download.QueueBackup
import app.softfog.tbdm.download.Sidecar
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.net.NetworkMonitor
import app.softfog.tbdm.power.PowerMonitor
import app.softfog.tbdm.remote.Discovery
import app.softfog.tbdm.remote.PROTOCOL
import app.softfog.tbdm.remote.Peer
import app.softfog.tbdm.storage.BackupFolder
import app.softfog.tbdm.storage.SafBackend
import app.softfog.tbdm.storage.VolumeCheck
import app.softfog.tbdm.storage.Volumes
import app.softfog.tbdm.storage.isUnder
import app.softfog.tbdm.ui.common.TBXDM_ROOT
import app.softfog.tbdm.ui.tree.computePreflight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** What one check found, before the catalog adds its id, section, title and decisions. */
data class Outcome(val status: CheckStatus, val detail: String, val fix: FixKind? = null)

/** Everything a check reads, gathered once per run. */
class SelfCheckEnv(
    val context: Context,
    val graph: AppGraph,
    val profile: Profile?,
    val repo: LibraryRepository?,
    val destination: String,
    val running: Boolean,
    /** What a long check is doing now, for the screen. */
    val step: (String) -> Unit = {},
) {
    /** Internal storage's TBxDM root (D-067), whose backup folder always holds a copy of the backup and archive file. */
    val internalRoot: File get() = File(SafBackend.primaryRoot, TBXDM_ROOT)

    /** The default download folder and every folder a rule points to. */
    suspend fun folders(): List<File> {
        val rules = repo?.rulesNow().orEmpty().map { it.destination }.filter { it != FOLLOW_DEFAULT }
        return (listOf(destination) + rules).map { File(it) }.distinctBy { it.absoluteFile.normalize().path }
    }
}

/**
 * Self-check (spec 21-self-check.md, D-105): finds the problems users hit (permissions, battery
 * limits, unwritable folders, stale backups, leftovers, key, network, queue, hosting) and offers a
 * fix where there is one. Runs on this device or, through a session, on the host. Read-only except
 * the write test's own folder (removed again) and fixes the user taps.
 */
class SelfChecks(private val context: Context, private val graph: AppGraph) {

    /**
     * Runs every check in the catalog's order, or only the check [only]. [onStart] names each check as
     * it begins, [onStep] says what a long one is doing, [onResult] gives each result as it is found.
     */
    suspend fun run(only: String? = null, onStart: (String) -> Unit = {}, onStep: (String) -> Unit = {}, onResult: (CheckResult) -> Unit = {}): List<CheckResult> = withContext(Dispatchers.IO) {
        val env = env(onStep)
        val results = SelfCheckCatalog.all.filter { only == null || it.id == only }.map { def ->
            ensureActive()
            onStart(def.id)
            val impl = IMPLS[def.id]
            val o = if (impl == null) Outcome(CheckStatus.Skipped, "Not built in this version") else runCatching { impl(env) }.getOrElse { e ->
                AppLog.e("SelfCheck", e) { "Check ${def.id} failed to run" }
                Outcome(CheckStatus.Fail, "The check itself failed: ${e.javaClass.simpleName}: ${Redact.text(e.message ?: "")}")
            }
            CheckResult(def.id, def.section, def.title, o.status, Redact.text(o.detail), o.fix, def.covers).also(onResult)
        }
        if (only == null) AppLog.i("SelfCheck") { "Ran ${results.size} checks: " + results.groupingBy { it.status.word }.eachCount().entries.joinToString(", ") { "${it.value} ${it.key}" } }
        results.filter { it.status == CheckStatus.Fail || it.status == CheckStatus.Warn }.forEach { r ->
            AppLog.i("SelfCheck") { "${r.status.word}: ${r.title}: ${r.detail.lineSequence().first()}" }
        }
        results
    }

    /** Applies a fix that needs no screen ([FixKind.headless]); returns what happened, in words. */
    suspend fun fix(kind: FixKind): String = withContext(Dispatchers.IO) {
        val env = env()
        val text = when (kind) {
            FixKind.RemoveTemp -> {
                if (env.running) "Pause downloads first: a run may be using these files."
                else {
                    val found = leftovers(env)
                    val removed = found.count { f -> runCatching { graph.storage.backendFor(f).delete(f) }.getOrDefault(false) || !f.exists() }
                    "Removed $removed of ${found.size} leftover file(s)."
                }
            }
            FixKind.RewriteArchive -> env.repo?.let { it.rewriteArchiveFile(); "Rewrote ${it.archiveFiles(env.destination).joinToString(" and ") { f -> f.path }}." } ?: "No TorBox account."
            else -> "${kind.label} opens on the device itself."
        }
        AppLog.i("SelfCheck") { "Fix ${kind.name}: $text" }
        text
    }

    private suspend fun env(step: (String) -> Unit = {}): SelfCheckEnv {
        val profile = graph.profiles.current()
        return SelfCheckEnv(context, graph, profile, profile?.let { graph.library(it) }, graph.profiles.destination.first(), graph.downloads.state.value.running, step)
    }

    companion object {
        /** Lines the D-079 fallback writes when a backup rename is refused. */
        const val FALLBACK_MARK = "in place: the rename was refused"

        /** A backup or archive `.tmp` this old is never mid-write. */
        private const val STALE_MS = 2 * 60_000L

        /** The implementation of each catalog check, by id. The sync test compares these keys with the catalog. */
        val IMPLS: Map<String, suspend (SelfCheckEnv) -> Outcome> = mapOf(
            "version" to ::version,
            "storage-permission" to ::storagePermission,
            "notifications" to ::notifications,
            "battery" to ::battery,
            "install-updates" to ::installUpdates,
            "write-test" to ::writeTest,
            "sd-grants" to ::sdGrants,
            "backups" to ::backups,
            "leftovers" to ::leftoverCheck,
            "show-folders" to ::showFolders,
            "api-key" to ::apiKey,
            "network" to ::network,
            "queue-health" to ::queueHealth,
            "hosting" to ::hosting,
        )

        private suspend fun version(env: SelfCheckEnv): Outcome {
            val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "?"
            val text = "TBxDM ${AppInfo.HUD}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · $abi"
            return Outcome(CheckStatus.Info, text)
        }

        private suspend fun storagePermission(env: SelfCheckEnv): Outcome = when {
            StorageAccess.granted(env.context) -> Outcome(CheckStatus.Pass, if (StorageAccess.usesRuntimePermission) "Storage permission granted" else "All files access is on")
            StorageAccess.usesRuntimePermission -> Outcome(CheckStatus.Fail, "Storage permission is off: downloads can't be written.", FixKind.StoragePermission)
            else -> Outcome(CheckStatus.Fail, "All files access is off: downloads can't be written outside the app.", FixKind.AllFilesAccess)
        }

        private suspend fun notifications(env: SelfCheckEnv): Outcome {
            if (!NotificationManagerCompat.from(env.context).areNotificationsEnabled()) {
                return Outcome(CheckStatus.Warn, "Notifications are off: downloads still run, but their progress and Pause button are hidden.", FixKind.Notifications)
            }
            val off = env.context.getSystemService(NotificationManager::class.java)?.notificationChannels.orEmpty()
                .filter { it.importance == NotificationManager.IMPORTANCE_NONE }.map { it.name.toString() }
            return if (off.isEmpty()) Outcome(CheckStatus.Pass, "Notifications are on")
            else Outcome(CheckStatus.Warn, "Turned off: ${off.joinToString(", ")}", FixKind.Notifications)
        }

        private suspend fun battery(env: SelfCheckEnv): Outcome {
            val pm = env.context.getSystemService(PowerManager::class.java)
            val am = env.context.getSystemService(ActivityManager::class.java)
            val exempt = pm?.isIgnoringBatteryOptimizations(env.context.packageName) == true
            val restricted = am?.isBackgroundRestricted == true
            val lines = mutableListOf<String>()
            lines += if (restricted) "Background use is Restricted for TBxDM: Android may stop downloads when the app isn't open."
            else "Background use isn't restricted"
            lines += if (exempt) "Battery optimization: not optimized (long runs aren't cut short)"
            else "Battery optimization is on for TBxDM: Android may delay or stop long downloads while the screen is off."
            if (pm?.isPowerSaveMode == true) lines += "Android's Battery Saver is on: it limits background network use."
            lines += "TBxDM battery saver: " + if (env.graph.power.saver.value) "on" else "off"
            env.graph.powerMonitor.records().firstOrNull()?.let { lines += "Last run: " + PowerMonitor.summary(it) }
            return when {
                restricted -> Outcome(CheckStatus.Fail, lines.joinToString("\n"), FixKind.AppDetails)
                !exempt -> Outcome(CheckStatus.Warn, lines.joinToString("\n"), FixKind.BatteryOptimization)
                pm?.isPowerSaveMode == true -> Outcome(CheckStatus.Warn, lines.joinToString("\n"))
                else -> Outcome(CheckStatus.Pass, lines.joinToString("\n"))
            }
        }

        private suspend fun installUpdates(env: SelfCheckEnv): Outcome {
            // Whether TBxDM comes back by itself after an update, and how it did last time (D-117, SoftFog Core D-013).
            val reopen = runCatching { app.softfog.core.SoftFog.updater.reopenSupport().summary }.getOrNull()
            // Silent installs through Shizuku (D-146, SoftFog Core D-014): on or off, Shizuku's state, and why the last one asked anyway.
            val silent = runCatching {
                val u = app.softfog.core.SoftFog.updater
                if (u.store.current().shizuku) "Silent install with Shizuku: on · ${u.shizukuStatus().text}" +
                    (u.silentProblem.value?.let { "\nThe last update asked anyway: $it" } ?: "")
                else "Silent install with Shizuku: off (Settings → About)"
            }.getOrNull()
            fun with(s: String) = listOfNotNull(s, silent, reopen).joinToString("\n")
            return if (env.context.packageManager.canRequestPackageInstalls()) Outcome(CheckStatus.Pass, with("TBxDM may install its updates"))
            else Outcome(CheckStatus.Warn, with("Install unknown apps is off for TBxDM: an in-app update asks for it before it installs."), FixKind.UnknownSources)
        }

        private suspend fun writeTest(env: SelfCheckEnv): Outcome {
            val lines = mutableListOf<String>()
            var worst = CheckStatus.Pass
            val used = env.folders()
            val removable = Volumes.mounted(env.context).filter { it.removable }.map { File(it.root, TBXDM_ROOT) }
                .filter { r -> used.none { it.isUnder(r) || r.isUnder(it) } }
            // Folders files are still to be saved to. A rule may also only remember where finished files are (D-070).
            val awaited = env.repo?.let { r -> val resolve = r.resolver(env.destination); r.queueNow().filter { it.job.pending && it.owner == null }.map { volumeKey(resolve(it).base) } }.orEmpty().groupingBy { it }.eachCount()
            val all = used + removable
            for ((i, folder) in all.withIndex()) {
                env.step("Testing folder ${i + 1} of ${all.size}: ${folder.path}")
                val inUse = folder in used
                val at = StorageAccess.nearestFolder(folder.path, File::isDirectory)
                if (at == null) {
                    val waiting = awaited[volumeKey(folder.path)] ?: 0
                    val isDefault = folder.path == File(env.destination).path
                    lines += when {
                        isDefault -> "problem: ${folder.path}: the default download folder's storage isn't attached"
                        waiting > 0 -> "problem: ${folder.path}: not attached, and $waiting waiting job(s) go to that storage. Put it back, or use Move to… in Transfers"
                        else -> "note: ${folder.path}: not attached; no waiting job goes there"
                    }
                    if (isDefault || waiting > 0) worst = CheckStatus.Fail
                    continue
                }
                val steps = VolumeCheck.run(at, env.graph.storage.backendFor(at))
                val failed = steps.filter { !it.passed }
                val where = if (at == folder) folder.path else "${folder.path} (tested at ${at.path})"
                val free = StorageAccess.freeBytes(folder.path)?.let { " · ${formatBytes(it)} free" } ?: ""
                lines += if (failed.isEmpty()) "ok: $where: write, read, rename, delete ok$free" + (steps.firstNotNullOfOrNull { it.note }?.let { ". $it" } ?: "")
                else "${if (inUse) "problem:" else "note:"} $where: ${failed.joinToString("; ") { "${it.name}: ${it.detail}" }}" + if (inUse) "" else " (not used for downloads)"
                if (failed.isNotEmpty() && inUse) worst = CheckStatus.Fail
            }
            env.repo?.let { repo ->
                val p = computePreflight(repo, env.destination)
                if (p.total > 0) {
                    lines += if (p.fits) "Space: the queue needs ${formatBytes(p.total)}; enough free"
                    else if (!p.attached) "Space: ${formatBytes(p.need)} goes to ${p.where}, which isn't attached"
                    else "Space: ${formatBytes(p.need)} needed at ${p.where}, ${p.free?.let(::formatBytes) ?: "?"} free"
                    if (!p.fits && worst == CheckStatus.Pass) worst = CheckStatus.Warn
                }
            }
            val fallbacks = AppLog.lines().filter { it.contains(FALLBACK_MARK) }
            if (fallbacks.isNotEmpty()) {
                lines += "${fallbacks.size} backup write(s) fell back to writing in place because Android refused the rename (D-079). Latest: " +
                    fallbacks.last().substringAfter("(").substringBeforeLast(")")
                if (worst == CheckStatus.Pass) worst = CheckStatus.Warn
            }
            return Outcome(worst, lines.joinToString("\n"))
        }

        private suspend fun sdGrants(env: SelfCheckEnv): Outcome {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return Outcome(CheckStatus.Skipped, "Android 11 and later write SD cards directly with All files access (D-040).")
            }
            val sd = env.folders().filter { !it.isUnder(SafBackend.primaryRoot) }
            val grants = SafBackend.grants(env.context)
            if (sd.isEmpty()) return Outcome(CheckStatus.Pass, "No download folder is on an SD card" + if (grants.isEmpty()) "" else " · granted: ${grants.joinToString { it.root.path }}")
            val missing = sd.filter { f -> grants.none { f.isUnder(it.root) } }
            return if (missing.isEmpty()) Outcome(CheckStatus.Pass, "Granted: " + sd.joinToString { it.path })
            else Outcome(CheckStatus.Fail, "No folder grant covers: ${missing.joinToString { it.path }}. Android 10 writes SD cards only through a folder you pick.", FixKind.PickFolder)
        }

        private suspend fun backups(env: SelfCheckEnv): Outcome {
            val repo = env.repo ?: return Outcome(CheckStatus.Skipped, "No TorBox account yet")
            val lines = mutableListOf<String>()
            var worst = CheckStatus.Pass
            fun worse(s: CheckStatus) { if (s.ordinal > worst.ordinal && s != CheckStatus.Info && s != CheckStatus.Skipped) worst = s }
            val jobs = repo.queueNow().size
            val name = QueueBackup.fileName(repo.accountId)
            val files = BackupFolder.copies(env.internalRoot, File(env.destination), name)
            var backupFix = false
            if (jobs == 0 && repo.savedNow().isEmpty()) lines += "Queue backup: nothing to back up yet"
            else for (f in files) {
                val doc = if (f.isFile) QueueBackup.decode(runCatching { f.readText() }.getOrDefault("")) else null
                when {
                    !f.isFile -> { lines += "problem: ${f.path} is missing"; worse(CheckStatus.Fail); backupFix = true }
                    doc == null -> { lines += "problem: ${f.path} can't be read"; worse(CheckStatus.Fail); backupFix = true }
                    doc.jobs.size != jobs -> { lines += "check: ${f.path}: ${doc.jobs.size} jobs, the queue has $jobs (written ${doc.writtenAt})"; worse(CheckStatus.Warn); backupFix = true }
                    else -> lines += "ok: ${f.path}: $jobs jobs, written ${doc.writtenAt}"
                }
            }
            var archiveFix = false
            val archived = repo.archive.first()
            val copies = repo.archiveFiles(env.destination)
            fun read(f: File) = if (f.isFile) ArchiveFileDoc.decode(runCatching { f.readText() }.getOrDefault("")) else null
            val offered = if (archived.isEmpty()) repo.archiveFileOffer() else null
            if (offered != null) lines += "Archive file holds ${offered.torrents.size} torrent(s) the app's Archive doesn't; the Library offers to import them"
            else if (archived.isEmpty()) lines += "Archive: empty"
            else for (af in copies) { val doc = read(af); when {
                !af.isFile -> { lines += "problem: ${af.path} is missing (${archived.size} archived)"; worse(CheckStatus.Fail); archiveFix = true }
                doc == null -> { lines += "problem: ${af.path} can't be read"; worse(CheckStatus.Fail); archiveFix = true }
                doc.torrents.size != archived.size -> { lines += "check: ${af.path}: ${doc.torrents.size} entries, the Archive has ${archived.size}"; worse(CheckStatus.Warn); archiveFix = true }
                else -> lines += "ok: ${af.path}: ${archived.size} archived"
            } }
            // Files from before the backup folder go with the next write; one that stays is named.
            val old = files.map { BackupFolder.oldPlace(it, QueueBackup.oldFileName(repo.accountId)) } + copies.map { BackupFolder.oldPlace(it, ArchiveFileDoc.oldFileName(repo.accountId)) }
            old.filter { it.isFile }.forEach { lines += "note: ${it.path} is from before 0.7.42; it goes when the backup is written next" }
            val fix = when {
                backupFix -> FixKind.WriteBackup
                archiveFix -> FixKind.RewriteArchive
                else -> null
            }
            return Outcome(worst, lines.joinToString("\n"), fix)
        }

        /** Stale temp files TBxDM made and left: `.tmp` beside a finished file, and the write test's folder. */
        internal suspend fun leftovers(env: SelfCheckEnv): List<File> {
            val now = System.currentTimeMillis()
            val dirs = (listOf(env.internalRoot) + env.folders()).filter { it.isDirectory }.distinctBy { it.absoluteFile.normalize().path }
            val found = LinkedHashSet<File>()
            for (dir in dirs) {
                File(dir, VolumeCheck.DIR).takeIf { it.exists() }?.let { d -> d.listFiles()?.let(found::addAll); found += d }
                dir.walkTopDown().maxDepth(MAX_DEPTH).filter { it.isFile && it.name.endsWith(".tmp") }.forEach { f ->
                    val target = File(f.path.removeSuffix(".tmp"))
                    val ours = f.parentFile?.name == BackupFolder.DIR || f.name.startsWith(".tbdm-queue-") || f.name.startsWith("tbdm-archive-") || f.name.endsWith(Sidecar.SUFFIX + ".tmp")
                    // A sidecar's .tmp is the only copy while its sidecar is missing: never removed then.
                    if (ours && target.exists() && now - f.lastModified() > STALE_MS) found += f
                }
            }
            return found.toList()
        }

        private const val MAX_DEPTH = 6

        private suspend fun leftoverCheck(env: SelfCheckEnv): Outcome {
            val found = leftovers(env)
            if (found.isEmpty()) return Outcome(CheckStatus.Pass, "No leftovers in the download folders")
            val size = found.sumOf { it.length() }
            val text = "${found.size} leftover file(s), ${formatBytes(size)}:\n" + found.take(5).joinToString("\n") { it.path } +
                (if (found.size > 5) "\n…" else "") + if (env.running) "\nPause downloads to remove them." else ""
            return Outcome(CheckStatus.Warn, text, FixKind.RemoveTemp)
        }

        /**
         * Show folders (D-137): the setting, the show folders in use, and each smart folder's pattern
         * compiled by this device's own regex engine (Android's ICU, which the JVM tests don't run) with
         * a folder name whose tokens the pattern provides.
         */
        private suspend fun showFolders(env: SelfCheckEnv): Outcome {
            val repo = env.repo ?: return Outcome(CheckStatus.Skipped, "No TorBox account")
            val on = repo.showFoldersNow()
            val rows = repo.categoriesNow()
            val shows = rows.mapNotNull { it.show?.takeIf { s -> s.isNotEmpty() }?.substringBefore('/') }.distinct()
            val singles = rows.count { it.showFlat }
            val rules = repo.showRulesNow()
            val broken = rules.mapNotNull { r ->
                val error = app.softfog.tbdm.data.ShowFolders.patternError(r.pattern)
                val unknown = app.softfog.tbdm.data.ShowFolders.unknownTokens(r.template, app.softfog.tbdm.data.ShowFolders.groupNames(r.pattern))
                when {
                    error != null -> "\"${r.pattern}\": $error"
                    // Saved before the tester (0.7.43), or on another device's engine.
                    app.softfog.tbdm.data.RuleTest.check(r.pattern, r.examples.filter { it.matches }.map { it.name })?.slow == true -> "\"${r.pattern}\": can hang on some names"
                    r.examples.any { (app.softfog.tbdm.data.ShowFolders.compile(r.pattern)?.containsMatchIn(it.name) == true) != it.matches } -> "\"${r.template}\": a marked name does otherwise than marked"
                    unknown.isNotEmpty() -> "\"${r.template}\": no group named ${unknown.joinToString { "{$it}" }}"
                    else -> null
                }
            }
            // Shows outside a show folder (D-139): Tidy existing files… in the Library's ⋮ can bring them in.
            val outside = rows.count { it.category == app.softfog.tbdm.data.Category.Shows.name && it.show == "" }
            // Tidy paths (D-142): torrents decided tidy, and those that keep TorBox's folders.
            val tidy = rows.count { it.tidy == true }
            val kept = rows.count { it.tidy == false }
            val older = rows.count { it.tidy == true && it.category == app.softfog.tbdm.data.Category.Shows.name && (it.tidyRules ?: app.softfog.tbdm.data.TidyPaths.V1) < app.softfog.tbdm.data.TidyPaths.CURRENT }
            val text = "Show folders ${if (on) "on" else "off"} · ${shows.size} show folder(s) in use, $singles single episode(s) in season folders · ${rules.size} show rule(s)" +
                "\nTidy paths: $tidy torrent(s) tidied" + (if (older > 0) ", $older of them by the rules from before 0.7.41 (Tidy existing files… updates them)" else "") + ", $kept keep TorBox's folders (started before 0.7.29)" +
                "\nSmart rename: ${repo.smartRenameNow()} · ${repo.fileNameCount()} file(s) renamed" +
                "\nSaved files with a fingerprint, so Relink finds them under another name: ${repo.savedNow().let { s -> "${s.count { it.fingerprint != null }} of ${s.size}" }}" +
                (if (outside > 0) "\n$outside Shows torrent(s) keep their own folder (Tidy existing files… in the Library's ⋮ can bring them in)" else "") +
                if (broken.isEmpty()) "" else "\nShow rules that need a look (fix or forget them in Settings → Show rules):\n" + broken.joinToString("\n")
            return Outcome(if (broken.isEmpty()) CheckStatus.Pass else CheckStatus.Warn, text)
        }

        private suspend fun apiKey(env: SelfCheckEnv): Outcome {
            val p = env.profile ?: return Outcome(CheckStatus.Fail, "No TorBox account: add your API key.")
            // The key itself never leaves this function and is never logged.
            val ok = runCatching { env.graph.profiles.apiKey(p).isNotBlank() }
            return ok.fold(
                { if (it) Outcome(CheckStatus.Pass, "The key ending …${p.last4} unseals from Android Keystore") else Outcome(CheckStatus.Fail, "The stored key is empty: add it again.") },
                { e -> Outcome(CheckStatus.Fail, "Android Keystore couldn't unseal the key ending …${p.last4} (${e.javaClass.simpleName}). Remove the account and add the key again.") },
            )
        }

        private suspend fun network(env: SelfCheckEnv): Outcome {
            val lines = mutableListOf<String>()
            val status = env.graph.network.status.value
            env.graph.downloads.state.value.waiting?.let { lines += "Run: ${it.text}" }
            when (status) {
                NetworkMonitor.Status.Offline -> return Outcome(CheckStatus.Warn, (listOf("Offline: downloads wait and resume by themselves when the connection is back.") + lines).joinToString("\n"))
                NetworkMonitor.Status.Limited -> lines.add(0, "Connected, but Android says the internet isn't reachable")
                NetworkMonitor.Status.Online -> lines.add(0, "Online")
            }
            val p = env.profile ?: return Outcome(CheckStatus.Skipped, (lines + "No account to ask TorBox with").joinToString("\n"))
            env.step("Asking TorBox (up to 20 s)")
            val t0 = System.nanoTime()
            val me = withTimeoutOrNull(20_000) { runCatching { env.graph.api(env.graph.profiles.apiKey(p)).me() } }
            val ms = (System.nanoTime() - t0) / 1_000_000
            return when {
                me == null -> Outcome(CheckStatus.Fail, (lines + "TorBox didn't answer within 20 s").joinToString("\n"))
                me.isFailure -> Outcome(CheckStatus.Fail, (lines + "TorBox: ${me.exceptionOrNull()?.message ?: "error"}").joinToString("\n"))
                else -> Outcome(if (status == NetworkMonitor.Status.Online) CheckStatus.Pass else CheckStatus.Warn, (lines + "TorBox answered in $ms ms").joinToString("\n"))
            }
        }

        private suspend fun queueHealth(env: SelfCheckEnv): Outcome {
            val repo = env.repo ?: return Outcome(CheckStatus.Skipped, "No TorBox account yet")
            val q = repo.queueNow()
            if (q.isEmpty()) return Outcome(CheckStatus.Pass, "The queue is empty")
            val lines = mutableListOf<String>()
            lines += q.groupingBy { it.job }.eachCount().entries.joinToString(", ") { "${it.value} ${it.key.label}" }
            var worst = CheckStatus.Pass
            val attention = q.filter { it.job == JobState.NeedsAttention }
            if (attention.isNotEmpty()) {
                worst = CheckStatus.Warn
                attention.groupingBy { it.reason ?: "no reason given" }.eachCount().entries.sortedByDescending { it.value }.take(3)
                    .forEach { (why, n) -> lines += "check: $n need attention: $why" }
            }
            q.count { it.job == JobState.Retrying }.takeIf { it > 0 }?.let { lines += "$it skipped for now, tried again later in the run (D-104)" }
            val resolve = repo.resolver(env.destination)
            val missing = q.filter { it.job == JobState.Completed }.count { !resolve(it).file(it.path).exists() }
            if (missing > 0) lines += "$missing finished file(s) aren't where they were saved (moved or deleted outside TBxDM); they won't download again unless you ask (D-064)"
            val names = repo.torrentNames()
            val gone = q.filter { it.job.pending && it.torrentId !in names }.map { it.torrentId }.distinct().size
            if (gone > 0) { lines += "check: $gone torrent(s) with waiting jobs aren't in the cached library: refresh, then remove them if TorBox no longer has them"; worst = CheckStatus.Warn }
            // Several accounts (D-118): one queue, and each job finds its account by torrent id.
            val accounts = repo.members.first()
            if (accounts.size > 1) {
                val per = q.groupingBy { it.account }.eachCount()
                lines += "Jobs per account: " + accounts.joinToString(", ") { "${it.owner.label} ${per[it.owner.id] ?: 0}" }
                val seen = HashMap<Long, Int>()
                accounts.forEach { m -> m.torrentNames().keys.forEach { id -> seen[id] = (seen[id] ?: 0) + 1 } }
                val shared = seen.count { it.value > 1 }
                if (shared > 0) { lines += "check: $shared torrent id(s) are in more than one account's library; their jobs download with the account shown in Library. Please report this (D-118)"; worst = CheckStatus.Warn }
            }
            return Outcome(worst, lines.joinToString("\n"))
        }

        private suspend fun hosting(env: SelfCheckEnv): Outcome {
            val peers = env.graph.peers
            val paired = peers.peers.value.count { it.kind == Peer.Kind.Client && it.paired }
            val hosts = peers.peers.value.count { it.kind == Peer.Kind.Host }
            if (!peers.hosting.value) return Outcome(CheckStatus.Info, "Hosting is off · $paired paired device(s) may attach here · $hosts remembered host(s)")
            val host = env.graph.host
            val lans = Discovery(env.context).lans()
            // A phone sharing its internet (Bluetooth or Wi-Fi tethering) isn't on a network of its own in Android's list.
            val shared = if (lans.isEmpty()) Discovery.sharedAddresses() else emptyList()
            val attached = host.attached.value.size
            val lines = mutableListOf<String>()
            lines += if (host.listening.value) "Listening on port ${peers.port.value} (protocol $PROTOCOL)" else "Not listening on port ${peers.port.value}" + (host.problem.value?.let { ": $it" } ?: "")
            lines += when {
                lans.isNotEmpty() -> "Addresses: " + lans.joinToString { "${it.address} (${it.name})" }
                shared.isNotEmpty() -> "Addresses: " + shared.joinToString()
                else -> "No local network found (Bluetooth tethering, Wi-Fi or Ethernet)"
            }
            lines += "$paired paired device(s), $attached attached now"
            return Outcome(
                when { !host.listening.value -> CheckStatus.Fail; lans.isEmpty() && shared.isEmpty() && attached == 0 -> CheckStatus.Warn; else -> CheckStatus.Pass },
                lines.joinToString("\n"),
            )
        }
    }
}
