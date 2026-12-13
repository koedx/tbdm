package app.softfog.tbdm.data

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.softfog.tbdm.secure.KeyCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

/**
 * A saved TorBox account (spec 03-accounts-onboarding.md, Profiles). The API key is stored
 * only as Keystore-encrypted bytes; [last4] is kept in clear so Settings can show "…abcd".
 */
@Serializable
data class Profile(
    val id: String,
    val accountId: Long? = null,
    val email: String? = null,
    val plan: Int? = null,
    val last4: String,
    val keyIv: String,
    val keyCiphertext: String,
    /** UTC time of the last successful `user/me`, or null if the key was saved unchecked. */
    val checkedAt: String? = null,
    /** The account marker's letter (D-080), or null for the first letter of the email. */
    val markerLetter: String? = null,
    /** The marker's colour, an index into [AccountMarkers.PALETTE] (D-080); null until assigned. */
    val markerColor: Int? = null,
    /**
     * Order of adding, never reused (D-118): 0 for the first profile. Keeps History entries of
     * different profiles apart when the accounts are read together ([AccountMarkers.journalId]).
     */
    val ordinal: Int = 0,
) {
    val label: String get() = email ?: "Unchecked key (…$last4)"

    /** The marker's letter: the chosen one, else the email's first letter, else "?". */
    val letter: String get() = markerLetter?.takeIf { it.isNotBlank() }?.take(1)?.uppercase()
        ?: email?.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

    /** The marker's colour index, defaulting by the order of adding. */
    val color: Int get() = markerColor ?: (ordinal % AccountMarkers.PALETTE_SIZE)
}

/**
 * What screens show of a profile (D-080): its label, marker and plan; never its key. A host
 * sends these for its accounts in `info` (D-118).
 */
@Serializable
data class AccountTag(val id: String, val label: String, val letter: String, val color: Int, val plan: Int? = null)

fun Profile.tag() = AccountTag(id, label, letter, color, plan)

/** Account markers (D-080): a letter in a filled circle, in one of a fixed set of colours. */
object AccountMarkers {
    const val PALETTE_SIZE = 8

    /** The colours, as ARGB: distinct from each other in light and dark themes, white text readable on each. */
    val PALETTE: List<Long> = listOf(
        0xFF1E6FD9, // blue
        0xFFC2410C, // orange
        0xFF15803D, // green
        0xFF9333EA, // purple
        0xFFBE123C, // rose
        0xFF0F766E, // teal
        0xFF854D0E, // brown
        0xFF475569, // slate
    )

    /** A journal id as seen with every account together: the profile's ordinal in the high bits, so ids never collide. */
    fun journalId(ordinal: Int, id: Long): Long = if (ordinal <= 0) id else (ordinal.toLong() shl 40) or id

    /** The stored id of a journal entry read through [journalId]. */
    fun storedJournalId(id: Long): Long = id and ((1L shl 40) - 1)

    /** The first colour no other profile uses, else by order. */
    fun nextColor(taken: Collection<Int>, ordinal: Int): Int =
        (0 until PALETTE_SIZE).firstOrNull { it !in taken } ?: (ordinal % PALETTE_SIZE)
}

/** One DataStore file per process, as DataStore requires. */
private val Context.dataStore by preferencesDataStore(name = "settings")

/** App-wide settings and profiles, in one DataStore file excluded from backups. */
class ProfileStore(context: Context, private val cipher: KeyCipher = KeyCipher()) {

    private val store: DataStore<Preferences> = context.applicationContext.dataStore

    val profiles: Flow<List<Profile>> = store.data.map { decode(it[PROFILES]) }

    val activeProfile: Flow<Profile?> = store.data.map { prefs ->
        val all = decode(prefs[PROFILES])
        all.firstOrNull { it.id == prefs[ACTIVE] } ?: all.firstOrNull()
    }

    /** True once first-run onboarding has been finished. */
    val onboarded: Flow<Boolean> = store.data.map { it[ONBOARDED] == "1" }

    suspend fun setOnboarded() {
        store.edit { it[ONBOARDED] = "1" }
    }

    val destination: Flow<String> = store.data.map { it[DESTINATION] ?: DEFAULT_DESTINATION }

    /**
     * Saves [apiKey]. If [accountId] matches a saved profile, that profile's key is replaced
     * and its cache and queue are kept; otherwise a new profile is added. The result becomes active.
     */
    suspend fun saveKey(apiKey: String, accountId: Long?, email: String?, plan: Int?, checked: Boolean): Profile {
        val sealed = cipher.seal(apiKey)
        var saved: Profile? = null
        store.edit { prefs ->
            val all = decode(prefs[PROFILES]).toMutableList()
            val existing = accountId?.let { id -> all.indexOfFirst { it.accountId == id } } ?: -1
            val old = all.getOrNull(existing)
            val ordinal = old?.ordinal ?: nextOrdinal(prefs, all)
            val profile = Profile(
                id = old?.id ?: UUID.randomUUID().toString(),
                accountId = accountId,
                email = email,
                plan = plan,
                last4 = apiKey.takeLast(4),
                keyIv = b64(sealed.iv),
                keyCiphertext = b64(sealed.ciphertext),
                checkedAt = if (checked) Instant.now().toString() else null,
                markerLetter = old?.markerLetter,
                markerColor = old?.markerColor ?: AccountMarkers.nextColor(all.map { it.color }, ordinal),
                ordinal = ordinal,
            )
            if (existing >= 0) all[existing] = profile else all += profile
            prefs[PROFILES] = encode(all)
            prefs[NEXT_ORDINAL] = (maxOf(ordinal + 1, (prefs[NEXT_ORDINAL] ?: "0").toIntOrNull() ?: 0)).toString()
            prefs[ACTIVE] = profile.id
            saved = profile
        }
        return saved!!
    }

    /**
     * Settings → TorBox accounts → Replace key (D-108): swaps the key of profile [profileId] in
     * place, keeping its id, cache and queue. [me] is TorBox's answer for the new key, or null
     * when it was saved unchecked (offline); the first refresh then checks it.
     */
    suspend fun replaceKey(profileId: String, apiKey: String, me: app.softfog.tbdm.api.UserMe?) {
        val sealed = cipher.seal(apiKey)
        store.edit { prefs ->
            prefs[PROFILES] = encode(decode(prefs[PROFILES]).map {
                if (it.id != profileId) it else it.copy(
                    accountId = me?.id ?: it.accountId,
                    email = me?.email ?: it.email,
                    plan = me?.plan ?: it.plan,
                    last4 = apiKey.takeLast(4),
                    keyIv = b64(sealed.iv),
                    keyCiphertext = b64(sealed.ciphertext),
                    checkedAt = if (me != null) Instant.now().toString() else null,
                )
            })
        }
    }

    /** Records a successful key check for an existing profile (first refresh after an offline save). */
    suspend fun markChecked(profileId: String, accountId: Long, email: String, plan: Int?) {
        store.edit { prefs ->
            prefs[PROFILES] = encode(decode(prefs[PROFILES]).map {
                if (it.id == profileId) it.copy(accountId = accountId, email = email, plan = plan, checkedAt = Instant.now().toString()) else it
            })
        }
    }

    /** Settings → TorBox accounts → the marker (D-080): [letter] null for the email's first letter. */
    suspend fun setMarker(profileId: String, letter: String?, color: Int) {
        store.edit { prefs ->
            prefs[PROFILES] = encode(decode(prefs[PROFILES]).map {
                if (it.id == profileId) it.copy(markerLetter = letter?.trim()?.take(1)?.uppercase()?.takeIf { l -> l.isNotEmpty() }, markerColor = color.coerceIn(0, AccountMarkers.PALETTE_SIZE - 1)) else it
            })
        }
    }

    /** Ordinals are never reused, so a removed profile's History ids can't come back under another (D-118). */
    private fun nextOrdinal(prefs: Preferences, all: List<Profile>): Int =
        maxOf((prefs[NEXT_ORDINAL] ?: "0").toIntOrNull() ?: 0, (all.maxOfOrNull { it.ordinal } ?: -1) + 1)

    suspend fun setActive(profileId: String) {
        store.edit { it[ACTIVE] = profileId }
    }

    /**
     * Forgets a profile and its key (D-118). Another profile becomes active when it was the active
     * one; with none left, first-run onboarding shows again. The caller deletes its database.
     */
    suspend fun remove(profileId: String) {
        store.edit { prefs ->
            val left = decode(prefs[PROFILES]).filterNot { it.id == profileId }
            prefs[PROFILES] = encode(left)
            if (prefs[ACTIVE] == profileId) {
                val next = left.firstOrNull()
                if (next != null) prefs[ACTIVE] = next.id else prefs.remove(ACTIVE)
            }
            if (left.isEmpty()) prefs.remove(ONBOARDED)
        }
    }

    suspend fun setDestination(path: String) {
        store.edit { it[DESTINATION] = path }
    }

    /** The plaintext key, held only by the caller and only while needed. */
    fun apiKey(profile: Profile): String =
        cipher.open(KeyCipher.Sealed(unb64(profile.keyIv), unb64(profile.keyCiphertext)))

    suspend fun current(): Profile? = activeProfile.first()

    private fun decode(raw: String?): List<Profile> =
        if (raw.isNullOrEmpty()) emptyList() else runCatching { JSON.decodeFromString(LIST, raw) }.getOrDefault(emptyList())

    private fun encode(list: List<Profile>): String = JSON.encodeToString(LIST, list)

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String) = Base64.decode(text, Base64.NO_WRAP)

    companion object {
        const val DEFAULT_DESTINATION = "/storage/emulated/0/Download/torbox"
        private val PROFILES = stringPreferencesKey("profiles")
        private val ACTIVE = stringPreferencesKey("active_profile")
        private val DESTINATION = stringPreferencesKey("destination")
        private val ONBOARDED = stringPreferencesKey("onboarded")
        private val NEXT_ORDINAL = stringPreferencesKey("next_profile_ordinal")
        private val LIST = ListSerializer(Profile.serializer())
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
