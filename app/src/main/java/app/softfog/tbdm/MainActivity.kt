package app.softfog.tbdm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.ui.onboarding.OnboardingScreen
import app.softfog.tbdm.ui.onboarding.OnboardingViewModel
import app.softfog.tbdm.ui.theme.TbdmTheme
import app.softfog.tbdm.ui.storage.StorageScreen
import app.softfog.tbdm.ui.log.DiagnosticsScreen
import app.softfog.tbdm.ui.update.UpdateScreen
import app.softfog.tbdm.ui.tree.LibraryScreen
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.QueueScreen
import kotlinx.coroutines.flow.combine

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as TbdmApp).graph
        // Look for a newer build once per real start (not on rotation); the limits in spec 12-updates.md still apply.
        if (savedInstanceState == null) graph.updater.checkOnOpen()
        // One flow, so onboarding state and profile always arrive together (no flicker).
        val start = combine(graph.profiles.onboarded, graph.profiles.activeProfile) { done, profile -> Start(done, profile) }
        setContent {
            TbdmTheme {
                // null while DataStore loads (a few milliseconds).
                val state by start.collectAsStateWithLifecycle(initialValue = null)
                val profile = state?.profile
                when {
                    state == null -> Unit
                    state?.onboarded == false || profile == null -> {
                        val vm: OnboardingViewModel = viewModel(factory = viewModelFactory {
                            initializer { OnboardingViewModel(graph) }
                        })
                        OnboardingScreen(vm, onDone = {})
                    }
                    else -> profile?.let { p ->
                        // One view model per profile: switching accounts opens that profile's cache.
                        val vm: LibraryViewModel = viewModel(key = p.id, factory = viewModelFactory {
                            initializer {
                                LibraryViewModel(
                                    graph.library(p),
                                    graph.downloads,
                                    graph.profiles.destination,
                                    graph.storage,
                                    pauseRun = { DownloadService.pause(applicationContext) },
                                )
                            }
                        })
                        val destination by graph.profiles.destination.collectAsStateWithLifecycle(initialValue = "")
                        var showQueue by rememberSaveable { mutableStateOf(false) }
                        var showStorage by rememberSaveable { mutableStateOf(false) }
                        var showUpdates by rememberSaveable { mutableStateOf(false) }
                        var showLog by rememberSaveable { mutableStateOf(false) }
                        val update by graph.updater.available.collectAsStateWithLifecycle(initialValue = null)
                        when {
                            showStorage -> StorageScreen(destination, onBack = { showStorage = false })
                            showLog -> DiagnosticsScreen(onBack = { showLog = false })
                            showUpdates -> UpdateScreen(graph.updater, onBack = { showUpdates = false })
                            showQueue -> QueueScreen(vm, onBack = { showQueue = false })
                            else -> LibraryScreen(
                                vm, p, destination,
                                onOpenQueue = { showQueue = true },
                                onOpenStorage = { showStorage = true },
                                onOpenUpdates = { showUpdates = true },
                                onOpenLog = { showLog = true },
                                update = update,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class Start(val onboarded: Boolean, val profile: Profile?)
