package app.softfog.tbdm.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What only the host keeps for another device's job (D-122), stored as JSON in
 * [QueueItemEntity.guest]: never synced, backed up or logged.
 */
@Serializable
data class GuestMeta(
    /** The last download link the adding device sent, and when (epoch ms). */
    val link: String? = null,
    val linkAt: Long? = null,
    /** Private jobs: the data key, sealed by this device's Keystore ("iv:ciphertext", base64). */
    val secret: String? = null,
    /** Private jobs: the file id (hex), the blob's file name and the trailer to append (base64). */
    val id: String? = null,
    val file: String? = null,
    val trailer: String? = null,
) {
    /** A link is used for 2.5 hours; TorBox's last about 3 (UNVERIFIED). */
    fun fresh(now: Long = System.currentTimeMillis()) = link != null && linkAt != null && now - linkAt < FRESH_MS

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val FRESH_MS = 150L * 60 * 1000
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        fun of(text: String?): GuestMeta = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: GuestMeta()
    }
}
