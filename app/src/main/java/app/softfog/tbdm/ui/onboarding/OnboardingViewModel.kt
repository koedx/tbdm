package app.softfog.tbdm.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.api.TorBoxException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** First-run steps (spec 03-accounts-onboarding.md, First run). */
enum class Step { Welcome, ApiKey, Storage }

data class KeyState(
    val checking: Boolean = false,
    /** Shown under the field: why the last check failed, in plain words. */
    val error: String? = null,
    /** True after a network failure: offers "Save without checking". */
    val offline: Boolean = false,
    /** Set after a successful save: "Signed in as …". */
    val savedAs: String? = null,
)

class OnboardingViewModel(private val graph: AppGraph, startAt: Step = Step.Welcome) : ViewModel() {
    private val _step = MutableStateFlow(startAt)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _key = MutableStateFlow(KeyState())
    val key: StateFlow<KeyState> = _key.asStateFlow()

    fun go(step: Step) { _step.value = step }

    /** Check & save: `user/me` with the key, then store it Keystore-encrypted. */
    fun checkAndSave(apiKey: String, onSaved: () -> Unit) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) { _key.update { it.copy(error = "Paste your TorBox API key first") }; return }
        _key.value = KeyState(checking = true)
        viewModelScope.launch {
            try {
                val me = graph.api(trimmed).me()
                graph.profiles.saveKey(trimmed, me.id, me.email, me.plan, checked = true)
                _key.value = KeyState(savedAs = me.email)
                onSaved()
            } catch (e: TorBoxException.Unauthorized) {
                _key.value = KeyState(error = "TorBox rejected this key. Check it and try again.")
            } catch (e: TorBoxException.Network) {
                _key.value = KeyState(error = "${e.message}. You can save the key now; it is checked on the first refresh.", offline = true)
            } catch (e: TorBoxException) {
                _key.value = KeyState(error = e.message)
            }
        }
    }

    /** Offline path: store the key unchecked; the first refresh checks it. */
    fun saveUnchecked(apiKey: String, onSaved: () -> Unit) {
        viewModelScope.launch {
            graph.profiles.saveKey(apiKey.trim(), accountId = null, email = null, plan = null, checked = false)
            onSaved()
        }
    }

    fun finish() {
        viewModelScope.launch { graph.profiles.setOnboarded() }
    }

    fun setDestination(path: String) {
        viewModelScope.launch { graph.profiles.setDestination(path.trim()) }
    }
}
