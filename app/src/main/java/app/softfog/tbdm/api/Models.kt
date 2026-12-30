package app.softfog.tbdm.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Envelope around every TorBox response. Field names confirmed against a real response
 * on 2026-11-27 (spec 02-torbox-api.md). Unknown fields are ignored, so TorBox can add
 * fields without breaking the app.
 */
@Serializable
data class ApiEnvelope<T>(
    val success: Boolean = false,
    val detail: String? = null,
    val error: String? = null,
    val data: T? = null,
)

/** `GET user/me`. Only the fields the app uses. */
@Serializable
data class UserMe(
    val id: Long,
    val email: String,
    val plan: Int? = null,
    @SerialName("auth_id") val authId: String? = null,
    @SerialName("is_subscribed") val isSubscribed: Boolean? = null,
    @SerialName("premium_expires_at") val premiumExpiresAt: String? = null,
)

/** One item of `GET torrents/mylist`. */
@Serializable
data class TorrentDto(
    val id: Long,
    val name: String,
    val size: Long = 0,
    val hash: String? = null,
    /** The torrent's magnet; null in the user's real response of 2026-11-27 (D-097). */
    val magnet: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    /** When TorBox first cached this torrent (any user); [createdAt] is when it was added to this account (UNVERIFIED). */
    @SerialName("cached_at") val cachedAt: String? = null,
    @SerialName("download_state") val downloadState: String? = null,
    @SerialName("download_finished") val downloadFinished: Boolean? = null,
    @SerialName("download_present") val downloadPresent: Boolean? = null,
    val progress: Double? = null,
    val cached: Boolean? = null,
    val files: List<FileDto> = emptyList(),
)

/**
 * One file of a torrent. [name] includes the torrent folder prefix
 * (`Torrent Name/Subs/x.srt`); [shortName] is the bare filename.
 */
@Serializable
data class FileDto(
    val id: Long,
    val name: String,
    val size: Long = 0,
    @SerialName("short_name") val shortName: String? = null,
    val mimetype: String? = null,
    val hash: String? = null,
    /** Set for videos; the same number [app.softfog.tbdm.data.Fingerprint] works out from the file. */
    @SerialName("opensubtitles_hash") val osHash: String? = null,
)

/** Result of `POST torrents/createtorrent`. Fields UNVERIFIED (spec status.md). */
@Serializable
data class CreatedTorrent(
    @SerialName("torrent_id") val torrentId: Long? = null,
    val name: String? = null,
    val hash: String? = null,
)

/** A `createtorrent` answer and TorBox's `detail` line ("Found Cached Torrent", …). */
data class AddResult(val created: CreatedTorrent, val detail: String?) {
    /** TorBox already had it, so it is ready to download now (detail wording UNVERIFIED). */
    val cached: Boolean get() = detail?.contains("cached", ignoreCase = true) == true
}

/**
 * TorBox timestamps are strings; their exact format is UNVERIFIED, so parsing is lenient:
 * ISO instant, ISO with offset, or ISO local time taken as UTC. Returns null if none fit.
 */
fun parseTorBoxTime(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return runCatching { Instant.parse(value) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC) }.getOrNull()
}
