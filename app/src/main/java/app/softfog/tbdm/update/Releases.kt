package app.softfog.tbdm.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class GhAsset(
    val name: String,
    val size: Long,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String,
)

@Serializable
data class GhRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GhAsset> = emptyList(),
)

/** A release the updater can install: its APK, size and the SHA-256 GitHub reports for it. */
@Serializable
data class UpdateRelease(
    val tag: String,
    val run: Int,
    val name: String,
    val size: Long,
    val sha256: String,
    val url: String,
) {
    /** "0.4.3" from "tbdm-0.4.3-abc1234.apk". */
    val versionName: String? get() = VERSION.find(name)?.groupValues?.get(1)

    private companion object {
        val VERSION = Regex("^tbdm-(\\d+\\.\\d+\\.\\d+)-")
    }
}

/** Picks the release to offer, by apkdelta's "run-number" rule (spec 12-updates.md). */
object Releases {
    private val json = Json { ignoreUnknownKeys = true }
    private val RUN = Regex("^dev-.*-run(\\d+)$")
    private val DIGEST = Regex("sha256:([0-9a-f]{64})")
    private val ASSET = Regex("^tbdm-[A-Za-z0-9._+-]+\\.apk$")

    /** The newest usable build in a `releases` answer, or null. Releases without a digest are skipped. */
    fun latest(body: String): UpdateRelease? {
        val list = json.decodeFromString(ListSerializer(GhRelease.serializer()), body)
        return list.asSequence()
            .filter { !it.draft }
            .mapNotNull { r ->
                val run = RUN.find(r.tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val asset = r.assets.singleOrNull { ASSET.matches(it.name) } ?: return@mapNotNull null
                val sha = DIGEST.matchEntire(asset.digest ?: "")?.groupValues?.get(1) ?: return@mapNotNull null
                UpdateRelease(r.tag, run, asset.name, asset.size, sha, asset.url)
            }
            .maxByOrNull { it.run }
    }

    /**
     * Is [rel] newer than this build? Builds made by CI know their run number ([installedRun] > 0);
     * for others (local builds, or builds made before the number was recorded) the version name decides.
     */
    fun isNewer(rel: UpdateRelease, installedRun: Int, installedVersion: String): Boolean =
        if (installedRun > 0) rel.run > installedRun
        else compareVersions(rel.versionName ?: return false, installedVersion) > 0

    fun compareVersions(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }
}
