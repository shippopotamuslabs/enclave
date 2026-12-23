package com.browntowndev.enclave.feature.settings.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.settings.GitHubConnectorRoute
import com.browntowndev.enclave.feature.settings.ProfileBuilderRoute

internal fun NavGraphBuilder.settingsGitHubConnectorRoute(onPopBackStack: () -> Unit) {
    settingsDetailRoute(SettingsDestination.CONNECTOR_GITHUB) {
        GitHubConnectorRoute(onNavigateBack = { onPopBackStack() })
    }
}

internal fun NavGraphBuilder.profileBuilderMainRoute(onBack: () -> Unit) {
    composable(
        route = "profile_builder_main",
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) {
        // Glass host for the profile-builder detail route (ENC-438,
        // ENC-431..437 precedent): one shared HazeState for the glazed
        // back header and step indicator; the Neo family ignores it
        // (glass disabled in spec).
        EnclaveGlassHost {
            ProfileBuilderRoute(onBack = onBack)
        }
    }
}

/**
 * Resolves the settings graph parent entry a destination's ViewModel is
 * scoped to (ENC-891). Binding itself happens at the graph call sites via
 * `hiltViewModel(entry)`; this helper binds nothing.
 */

@Composable
internal fun settingsGraphEntry(
    backStackEntry: NavBackStackEntry,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
): NavBackStackEntry = remember(backStackEntry) { graphBackStackEntry(backStackEntry) }
