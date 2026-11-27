package app.softfog.tbdm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.ui.onboarding.OnboardingScreen
import app.softfog.tbdm.ui.onboarding.OnboardingViewModel
import app.softfog.tbdm.ui.theme.TbdmTheme
import kotlinx.coroutines.flow.combine

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as TbdmApp).graph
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
                    else -> profile?.let { LibraryPlaceholder(it) }
                }
            }
        }
    }
}

private data class Start(val onboarded: Boolean, val profile: Profile?)

/** Stand-in until the tree arrives (v0.1 step 5). */
@Composable
private fun LibraryPlaceholder(profile: Profile) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("TBxDM", style = MaterialTheme.typography.headlineMedium)
            Text("Account: ${profile.label}", style = MaterialTheme.typography.bodyLarge)
            Text("The library tree arrives in the next builds.", style = MaterialTheme.typography.bodyMedium)
            Text(AppInfo.HUD, style = MaterialTheme.typography.labelMedium)
        }
    }
}
