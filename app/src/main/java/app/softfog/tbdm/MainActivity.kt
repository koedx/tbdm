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
import kotlinx.coroutines.flow.map
import app.softfog.tbdm.data.tag
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import app.softfog.tbdm.ui.remote.edgeSwipeToOpen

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
        // A magnet link or .torrent opened from another app (D-097); onNewIntent takes later ones.
        if (savedInstanceState == null) app.softfog.tbdm.ui.addtorrent.Incoming.offer(intent)
        // One flow, so onboarding state and profile always arrive together (no flicker).
        val start = combine(graph.profiles.onboarded, graph.profiles.activeProfile) { done, profile -> Start(done, profile) }
        setContent {
            TbdmTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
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
                                    network = graph.network,
                                    accountsFlow = graph.profiles.profiles.map { ps -> ps.map { it.tag() } },
                                    switchLocal = { graph.profiles.setActive(it) },
                                )
                            }
                        })
                        val destination by graph.profiles.destination.collectAsStateWithLifecycle(initialValue = "")
                        var dest by rememberSaveable { mutableStateOf(Dest.Library) }
                        val viewStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                        var showStorage by rememberSaveable { mutableStateOf(false) }
                        var about by rememberSaveable { mutableStateOf(AboutPage.None) }
                        var showLog by rememberSaveable { mutableStateOf(false) }
                        // Settings (D-108) and its TorBox accounts page; sub-screens opened from it return to it.
                        var showSettings by rememberSaveable { mutableStateOf(false) }
                        // The drawer's Storage item opens Settings at its Storage section (D-115).
                        var settingsAt by rememberSaveable { mutableStateOf<app.softfog.tbdm.ui.settings.SettingSection?>(null) }
                        var showAccounts by rememberSaveable { mutableStateOf(false) }
                        var showRules by rememberSaveable { mutableStateOf(false) }
                        val nav: (Dest) -> Unit = { dest = it }
                        // Back from any other view returns to Library (Material's top-level navigation).
                        if (dest != Dest.Library) androidx.activity.compose.BackHandler { dest = Dest.Library }
                        // Sessions drawer (spec 18-sessions.md, D-077): this device or an attached host.
                        val drawer = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
                        val drawerScope = androidx.compose.runtime.rememberCoroutineScope()
                        val remote by graph.sessions.current.collectAsStateWithLifecycle()
                        val remoteId by graph.sessions.currentId.collectAsStateWithLifecycle()
                        val attached by graph.host.attached.collectAsStateWithLifecycle()
                        var showRemoteAccess by rememberSaveable { mutableStateOf(false) }
                        var addSession by rememberSaveable { mutableStateOf(false) }
                        val closeDrawer: () -> Unit = { drawerScope.launch { drawer.close() } }
                        // An incoming torrent opens the Library, where the Add sheet takes it (D-097).
                        val incoming by app.softfog.tbdm.ui.addtorrent.Incoming.pending.collectAsStateWithLifecycle()
                        androidx.compose.runtime.LaunchedEffect(incoming) {
                            if (incoming != null) {
                                dest = Dest.Library; showStorage = false; showLog = false; about = AboutPage.None
                                showSettings = false; showAccounts = false; showRules = false
                                showRemoteAccess = false
                                if (remote != null) graph.sessions.openLocal()
                            }
                        }
                        val bars by graph.viewPrefs.bars.collectAsStateWithLifecycle()
                        val navTrail = androidx.compose.runtime.remember { app.softfog.tbdm.ui.tree.NavTrail() }
                        val gestures by graph.gestures.value.collectAsStateWithLifecycle()
                        // A drawer item replaces whatever secondary screen is open.
                        val closeScreens = {
                            showStorage = false; showLog = false; about = AboutPage.None
                            showSettings = false; showAccounts = false; showRules = false; showRemoteAccess = false; settingsAt = null
                        }
                        // The drawer's stats (D-140): read when it opens and on ⟳, never polled.
                        var drawerStats by androidx.compose.runtime.remember { mutableStateOf<app.softfog.tbdm.ui.remote.DrawerStats?>(null) }
                        var statsKick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
                        androidx.compose.runtime.LaunchedEffect(drawer.isOpen, statsKick, remote) {
                            if (!drawer.isOpen) return@LaunchedEffect
                            val r = remote
                            drawerStats = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                if (r == null) {
                                    val pending = vm.queue.value.filter { it.job.pending }
                                    val (free, total) = app.softfog.tbdm.ui.remote.DrawerStats.space(vm.destination.value)
                                    app.softfog.tbdm.ui.remote.DrawerStats(
                                        "This device", pending.size, pending.sumOf { (it.size - it.bytesOnDisk).coerceAtLeast(0) },
                                        app.softfog.tbdm.power.PowerMonitor.estimateText(graph.powerMonitor.estimate()), free, total,
                                    )
                                } else {
                                    val info = r.info.value
                                    val storage = info?.storages?.firstOrNull { s -> info.destination?.startsWith(s.path.substringBeforeLast("/Download")) == true } ?: info?.storages?.firstOrNull()
                                    app.softfog.tbdm.ui.remote.DrawerStats(
                                        info?.name ?: "Host",
                                        battery = info?.battery?.let { "$it%" + if (info.charging) ", charging" else "" },
                                        free = storage?.free,
                                    )
                                }
                            }
                        }
                        androidx.compose.material3.ModalNavigationDrawer(
                            drawerState = drawer,
                            // Material's own drag listens across the whole screen, which would clash with
                            // swiping jobs; it only closes the drawer. Opening is by the edge strip below (D-115).
                            gesturesEnabled = drawer.isOpen,
                            drawerContent = {
                                app.softfog.tbdm.ui.remote.SessionsDrawerSheet(
                                    graph, remoteId,
                                    onLocal = { graph.sessions.openLocal(); showRemoteAccess = false; showSettings = false; showRules = false; closeDrawer() },
                                    onOpen = { graph.sessions.open(it); showRemoteAccess = false; showSettings = false; showRules = false; closeDrawer() },
                                    onAdd = { addSession = true; closeDrawer() },
                                    onRemoteAccess = { closeScreens(); showRemoteAccess = true; closeDrawer() },
                                    onStorage = { closeScreens(); settingsAt = app.softfog.tbdm.ui.settings.SettingSection.Storage; showSettings = true; closeDrawer() },
                                    onAccount = { closeScreens(); showAccounts = true; closeDrawer() },
                                    onDiagnostics = { closeScreens(); showLog = true; closeDrawer() },
                                    onUpdates = { closeScreens(); about = AboutPage.About; closeDrawer() },
                                    onSettings = { closeScreens(); showSettings = true; closeDrawer() },
                                    onAddTorrent = { closeScreens(); dest = Dest.Library; app.softfog.tbdm.ui.addtorrent.Incoming.openBlank(); closeDrawer() },
                                    stats = drawerStats,
                                    onRefreshStats = { statsKick++ },
                                )
                            },
                        ) {
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            // Only the main views, where ☰ is; sub-screens keep their edges.
                            val onMainView = !(showSettings || showAccounts || showRules || showStorage || showLog || about != AboutPage.None || showRemoteAccess)
                            androidx.compose.foundation.layout.Box(
                                androidx.compose.ui.Modifier.fillMaxSize().then(
                                    androidx.compose.ui.Modifier.edgeSwipeToOpen(gestures.drawerSwipe && !drawer.isOpen && onMainView, density) { drawerScope.launch { drawer.open() } },
                                ),
                            ) {
                            app.softfog.tbdm.ui.remote.ProvideDrawer(open = { drawerScope.launch { drawer.open() } }, attached = attached.size) {
                            app.softfog.tbdm.ui.settings.ProvideSettings(open = { showSettings = true }) { app.softfog.tbdm.ui.common.ProvideAbout(open = { about = AboutPage.About }) {
                            androidx.compose.runtime.CompositionLocalProvider(app.softfog.tbdm.ui.common.LocalBars provides bars, app.softfog.tbdm.ui.tree.LocalNavTrail provides navTrail) {
                                // The same screens for this device and for an attached host (D-110); only the
                                // view model's session differs.
                                val screens: @androidx.compose.runtime.Composable (LibraryViewModel, Profile) -> Unit = { v, prof ->
                                    val onHost = v.remote != null
                                    val sessionDestination = v.destination.collectAsStateWithLifecycle().value
                                    when {
                                        // Accounts and keys are always this device's (D-110, Parity).
                                        showAccounts -> app.softfog.tbdm.ui.settings.AccountsScreen(onBack = { showAccounts = false }, onKeyFixed = vm::keyReplaced)
                                        showStorage && !onHost -> {
                                            StorageScreen(destination, onBack = { showStorage = false }, onChangeDefault = v::chooseDefaultDestination)
                                            // Asked here too, when the default changes from this screen (D-069).
                                            app.softfog.tbdm.ui.tree.RelocateDialog(v)
                                        }
                                        showLog -> DiagnosticsScreen(graph, onBackupNow = vm::backupNow, onBack = { showLog = false })
                                        about == AboutPage.About -> AboutScreen(onBack = { about = AboutPage.None }, onLicenses = { about = AboutPage.Licenses })
                                        about == AboutPage.Licenses -> LicensesScreen(onBack = { about = AboutPage.About })
                                        // Opened from either Settings; the view model is the session's.
                                        showRules -> app.softfog.tbdm.ui.rules.ShowRulesScreen(v, onBack = { showRules = false })
                                        // An attached session's Settings: the host's session settings and this device's own (D-109).
                                        showSettings && onHost -> app.softfog.tbdm.ui.remote.RemoteSettingsScreen(
                                            remote!!,
                                            showRules = v.showRules.collectAsStateWithLifecycle().value.size,
                                            onOpenShowRules = { showRules = true },
                                            onBack = { showSettings = false },
                                            onOpenAccounts = { showAccounts = true },
                                            onOpenRemoteAccess = { showRemoteAccess = true },
                                            onOpenAbout = { about = AboutPage.About },
                                        )
                                        showSettings -> app.softfog.tbdm.ui.settings.SettingsScreen(
                                            v, sessionDestination,
                                            onBack = { showSettings = false; settingsAt = null },
                                            startAt = settingsAt,
                                            onOpenAccounts = { showAccounts = true },
                                            // Storage volumes and their grants need the host's own system dialogs (D-114).
                                            onOpenStorage = { if (onHost) v.say("Storage volumes and their grants are checked on ${remote?.peer?.value?.display ?: "the host"} itself") else showStorage = true },
                                            onOpenShowRules = { showRules = true },
                                            onOpenRemoteAccess = { showRemoteAccess = true },
                                            onOpenLog = { showLog = true },
                                            onOpenAbout = { about = AboutPage.About },
                                        )
                                        // Each view keeps its scroll position, tabs and open folders while another is shown
                                        // (D-126), per session (this device or a host's mirror) and account.
                                        else -> viewStates.SaveableStateProvider("${v.remote?.mirrorId?.value ?: "local"}:${prof.id}:${dest.name}") {
                                            when (dest) {
                                                Dest.Transfers -> QueueScreen(v, onBack = { dest = Dest.Library }, onNavigate = nav, onOpenLog = { showLog = true })
                                                Dest.History -> app.softfog.tbdm.ui.history.HistoryScreen(v, onNavigate = nav, onOpenLog = { showLog = true })
                                                Dest.Saved -> app.softfog.tbdm.ui.saved.SavedScreen(v, sessionDestination, onNavigate = nav, onOpenLog = { showLog = true })
                                                Dest.Library -> LibraryScreen(
                                                    v, prof, sessionDestination,
                                                    onOpenQueue = { dest = Dest.Transfers },
                                                    onOpenAbout = { about = AboutPage.About },
                                                    onOpenLog = { showLog = true },
                                                    onNavigate = nav,
                                                    onManageAccounts = { showAccounts = true },
                                                )
                                            }
                                        }
                                    }
                                }
                                when {
                                    showRemoteAccess -> app.softfog.tbdm.ui.remote.RemoteAccessScreen(graph, onBack = { showRemoteAccess = false })
                                    remote != null -> app.softfog.tbdm.ui.remote.AttachedSession(graph, remote!!, dest, onDisconnect = { graph.sessions.openLocal() }, onNavigate = nav, screens = screens)
                                    else -> screens(vm, p)
                                }
                            } } }

                            }
                            }
                        }
                        if (addSession) app.softfog.tbdm.ui.remote.AddSessionDialog(graph, onDismiss = { addSession = false }, onAdded = { addSession = false; showRemoteAccess = false })
                        // A device asking to pair shows over any screen (D-075).
                        app.softfog.tbdm.ui.remote.PairRequestDialog(graph)
                    }
                }
                app.softfog.tbdm.dev.TraceOverlay()
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        app.softfog.tbdm.ui.addtorrent.Incoming.offer(intent)
    }
}

/** Settings → About → Open-source licences (softfog core, D-056). */
private enum class AboutPage { None, About, Licenses }

private data class Start(val onboarded: Boolean, val profile: Profile?)
