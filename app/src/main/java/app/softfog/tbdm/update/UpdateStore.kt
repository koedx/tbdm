package app.softfog.tbdm.update

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the updater remembers (spec 12-updates.md); one JSON value, so it changes atomically. */
@Serializable
data class UpdateData(
    val schedule: String = UpdateSchedule.OnOpen.name,
    val limits: LimitState = LimitState(),
    /** ETag of the last release list, so the next request can be answered with 304. */
    val etag: String? = null,
    /** The newest build found by the last check (it may not be newer than this one). */
    val latest: UpdateRelease? = null,
    /** One sentence about the last check, for Settings → Updates. */
    val lastResult: String? = null,
)

private val Context.updateDataStore by preferencesDataStore(name = "updates")

class UpdateStore(context: Context) {
    private val store = context.applicationContext.updateDataStore
    private val key = stringPreferencesKey("state")

    val data: Flow<UpdateData> = store.data.map { decode(it) }

    suspend fun current(): UpdateData = decode(store.data.first())

    /** Applies [change] to the saved state in one transaction. */
    suspend fun update(change: (UpdateData) -> UpdateData) {
        store.edit { prefs -> prefs[key] = JSON.encodeToString(UpdateData.serializer(), change(decode(prefs))) }
    }

    private fun decode(prefs: Preferences): UpdateData =
        prefs[key]?.let { runCatching { JSON.decodeFromString(UpdateData.serializer(), it) }.getOrNull() } ?: UpdateData()

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
