package com.browntowndev.enclave.feature.settings.navigation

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
