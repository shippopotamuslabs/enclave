package com.browntowndev.enclave.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.navigation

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
        val graphBackStackEntry: (androidx.navigation.NavBackStackEntry) -> androidx.navigation.NavBackStackEntry =
            { navController.getBackStackEntry(SettingsDestination.GRAPH) }
        // ENC-521: the BYOK custom-headers destination scopes its ViewModel
        // to the BYOK configure back-stack entry so both destinations share
        // one ByokConfigureViewModel (and its preset draft). Falls back to
        // the custom-headers entry itself when configure is not on the stack.
        val byokConfigureEntry: (androidx.navigation.NavBackStackEntry) -> androidx.navigation.NavBackStackEntry =
            { entry ->
                navController.currentBackStack.value
                    .firstOrNull { it.destination.route == SettingsDestination.BYOK_CONFIGURE }
                    ?: entry
            }
        settingsMainRoute(onNavigate, onPopBackStack, graphBackStackEntry, onNavigateToProfileBuilder)
        settingsByokConfigureRoute(onNavigate, onPopBackStack)
        settingsTtsConfigureRoute(onPopBackStack, graphBackStackEntry)
        settingsLiveVoiceConfigureRoute(onPopBackStack, graphBackStackEntry)
        settingsMediaConfigureRoute(onPopBackStack, graphBackStackEntry)
        settingsByokCustomHeadersRoute(onPopBackStack, byokConfigureEntry)
        settingsLocalModelConfigureRoute(onPopBackStack, graphBackStackEntry)
        settingsModelConfigureRoute(onPopBackStack, graphBackStackEntry)
        settingsConnectorsRoute(onNavigate, onPopBackStack)
        settingsGitHubConnectorRoute(onPopBackStack)
    }
}
