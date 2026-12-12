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
) {
    val label: String get() = email ?: "Unchecked key (…$last4)"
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
            val profile = Profile(
                id = if (existing >= 0) all[existing].id else UUID.randomUUID().toString(),
                accountId = accountId,
                email = email,
                plan = plan,
                last4 = apiKey.takeLast(4),
                keyIv = b64(sealed.iv),
                keyCiphertext = b64(sealed.ciphertext),
                checkedAt = if (checked) Instant.now().toString() else null,
            )
            if (existing >= 0) all[existing] = profile else all += profile
            prefs[PROFILES] = encode(all)
            prefs[ACTIVE] = profile.id
            saved = profile
        }
        return saved!!
    }

    /**
     * Settings → TorBox accounts → Replace key (D-107): swaps the key of profile [profileId] in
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

    suspend fun setActive(profileId: String) {
        store.edit { it[ACTIVE] = profileId }
    }

    suspend fun remove(profileId: String) {
        store.edit { prefs ->
            prefs[PROFILES] = encode(decode(prefs[PROFILES]).filterNot { it.id == profileId })
            if (prefs[ACTIVE] == profileId) prefs.remove(ACTIVE)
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
        private val LIST = ListSerializer(Profile.serializer())
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
