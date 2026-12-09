package app.softfog.tbdm

import app.softfog.tbdm.ui.tree.Dest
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
import app.softfog.core.SoftFog
import app.softfog.core.about.AboutScreen
import app.softfog.core.about.LicensesScreen
import app.softfog.tbdm.ui.tree.LibraryScreen
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.QueueScreen
import kotlinx.coroutines.flow.combine

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as TbdmApp).graph
        // A real start, not a rotation: the silent update check, within its schedule and limits (softfog 02-updates.md).
        if (savedInstanceState == null) {
            SoftFog.updater.checkOnOpen()
            // Downloads paused for an update resume on the new version's first start (D-060).
            (application as TbdmApp).busyHook.resumeAfterUpdate()
        }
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
                                    volumes = { app.softfog.tbdm.storage.Volumes.mounted(applicationContext) },
                                    setDefault = { graph.profiles.setDestination(it) },
                                )
                            }
                        })
                        val destination by graph.profiles.destination.collectAsStateWithLifecycle(initialValue = "")
                        var dest by rememberSaveable { mutableStateOf(Dest.Library) }
                        var showStorage by rememberSaveable { mutableStateOf(false) }
                        var about by rememberSaveable { mutableStateOf(AboutPage.None) }
                        var showLog by rememberSaveable { mutableStateOf(false) }
                        val nav: (Dest) -> Unit = { dest = it }
                        // Back from any other view returns to Library (Material's top-level navigation).
                        if (dest != Dest.Library) androidx.activity.compose.BackHandler { dest = Dest.Library }
                        when {
                            showStorage -> {
                                StorageScreen(destination, onBack = { showStorage = false }, onChangeDefault = vm::chooseDefaultDestination)
                                // Asked here too, when the default changes from this screen (D-069).
                                app.softfog.tbdm.ui.tree.DestinationAskDialog(vm)
                            }
                            showLog -> DiagnosticsScreen(onBack = { showLog = false })
                            about == AboutPage.About -> AboutScreen(onBack = { about = AboutPage.None }, onLicenses = { about = AboutPage.Licenses })
                            about == AboutPage.Licenses -> LicensesScreen(onBack = { about = AboutPage.About })
                            dest == Dest.Transfers -> QueueScreen(vm, onBack = { dest = Dest.Library }, onNavigate = nav, onOpenLog = { showLog = true })
                            dest == Dest.History -> app.softfog.tbdm.ui.history.HistoryScreen(vm, onNavigate = nav, onOpenLog = { showLog = true })
                            dest == Dest.Saved -> app.softfog.tbdm.ui.saved.SavedScreen(vm, destination, onNavigate = nav, onOpenLog = { showLog = true })
                            else -> LibraryScreen(
                                vm, p, destination,
                                onOpenQueue = { dest = Dest.Transfers },
                                onOpenStorage = { showStorage = true },
                                onOpenAbout = { about = AboutPage.About },
                                onOpenLog = { showLog = true },
                                onNavigate = nav,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** ⋮ → About → Open-source licences (softfog core, D-056). */
private enum class AboutPage { None, About, Licenses }

private data class Start(val onboarded: Boolean, val profile: Profile?)
