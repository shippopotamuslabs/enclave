package com.browntowndev.enclave.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.settings.ProfileBuilderRoute

fun NavGraphBuilder.profileBuilderGraph(onBack: () -> Unit) {
    profileBuilderMainRoute(onBack = onBack)
}

fun NavGraphBuilder.settingsGraph(
    navController: NavController,
    onNavigateToProfileBuilder: () -> Unit = {},
) {
    navigation(
        startDestination = SettingsDestination.MAIN,
        route = SettingsDestination.GRAPH,
    ) {
        val onNavigate: (String) -> Unit = { route -> navController.navigate(route) }
        val onPopBackStack: () -> Unit = { navController.popBackStack() }
        settingsMainRoute(onNavigate, onPopBackStack, onNavigateToProfileBuilder)
        settingsByokConfigureRoute(onNavigate, onPopBackStack)
        settingsTtsConfigureRoute(onPopBackStack)
        settingsLiveVoiceConfigureRoute(onPopBackStack)
        settingsMediaConfigureRoute(onPopBackStack)
        settingsByokCustomHeadersRoute(onPopBackStack)
        settingsLocalModelConfigureRoute(onPopBackStack)
        settingsModelConfigureRoute(onNavigate, onPopBackStack)
        settingsEnabledModelsRoute(onNavigate, onPopBackStack)
        settingsProvidedModelConfigureRoute(onPopBackStack)
        settingsConnectorsRoute(onNavigate, onPopBackStack)
        settingsGitHubConnectorRoute(onPopBackStack)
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
