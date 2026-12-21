package com.browntowndev.enclave.feature.settings.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.settings.ByokConfigureRoute
import com.browntowndev.enclave.feature.settings.ByokCustomHeadersRoute
import com.browntowndev.enclave.feature.settings.ConnectorsRoute
import com.browntowndev.enclave.feature.settings.GitHubConnectorRoute
import com.browntowndev.enclave.feature.settings.LocalModelConfigureRoute
import com.browntowndev.enclave.feature.settings.MediaConfigureRoute
import com.browntowndev.enclave.feature.settings.ModelConfigurationRoute
import com.browntowndev.enclave.feature.settings.ProfileBuilderRoute
import com.browntowndev.enclave.feature.settings.SettingsRoute
import com.browntowndev.enclave.feature.settings.LiveVoiceConfigureRoute
import com.browntowndev.enclave.feature.settings.TtsConfigureRoute

internal fun NavGraphBuilder.settingsMainRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
    onNavigateToProfileBuilder: () -> Unit = {},
) {
    composable(
        route = SettingsDestination.MAIN,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the settings main route (ENC-430, ENC-423/425
        // precedent): one shared HazeState for the glazed top bar; the Neo
        // family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            SettingsRoute(
                onCloseClick = { onPopBackStack() },
                onNavigateToProfileBuilder = onNavigateToProfileBuilder,
                onNavigateToByokConfigure = {
                    onNavigate(SettingsDestination.BYOK_CONFIGURE)
                },
                onNavigateToTtsConfigure = {
                    onNavigate(SettingsDestination.TTS_CONFIGURE)
                },
                onNavigateToLiveVoiceConfigure = {
                    onNavigate(SettingsDestination.LIVE_VOICE_CONFIGURE)
                },
                onNavigateToLocalModelConfigure = {
                    onNavigate(SettingsDestination.LOCAL_MODEL_CONFIGURE)
                },
                onNavigateToModelConfigure = { modelType ->
                    onNavigate(
                        SettingsDestination.MODEL_CONFIGURE.replace("{modelType}", modelType.name),
                    )
                },
                onNavigateToMediaConfigure = {
                    onNavigate(SettingsDestination.MEDIA_CONFIGURE)
                },
                onNavigateToConnectors = {
                    onNavigate(SettingsDestination.CONNECTORS)
                },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsByokConfigureRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.BYOK_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the BYOK configure detail route (ENC-431, ENC-430
        // precedent): one shared HazeState for the glazed back header; the
        // Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            ByokConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                onNavigateToCustomHeaders = {
                    onNavigate(SettingsDestination.BYOK_CUSTOM_HEADERS)
                },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsTtsConfigureRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.TTS_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the TTS configure detail route (ENC-433,
        // ENC-431/432 precedent): one shared HazeState for the glazed back
        // header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            TtsConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsLiveVoiceConfigureRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.LIVE_VOICE_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the live-voice configure detail route (ENC-434,
        // ENC-431/432 precedent): one shared HazeState for the glazed
        // back header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            LiveVoiceConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsMediaConfigureRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.MEDIA_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the media-configure detail route (ENC-435,
        // ENC-431/432/433/434 precedent): one shared HazeState for the
        // glazed back header; the Neo family ignores it (glass disabled
        // in spec).
        EnclaveGlassHost {
            MediaConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsByokCustomHeadersRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.BYOK_CUSTOM_HEADERS,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the BYOK custom-headers detail route (ENC-432,
        // ENC-431 precedent): one shared HazeState for the glazed back
        // header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            ByokCustomHeadersRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsLocalModelConfigureRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.LOCAL_MODEL_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the local-model-configure detail route
        // (ENC-436, ENC-431/432/433/434/435 precedent): one shared
        // HazeState for the glazed back header; the Neo family ignores
        // it (glass disabled in spec).
        EnclaveGlassHost {
            LocalModelConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsModelConfigureRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.MODEL_CONFIGURE,
        arguments =
            listOf(
                navArgument("modelType") {
                    type = NavType.StringType
                },
            ),
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        val modelTypeStr = backStackEntry.arguments?.getString("modelType") ?: return@composable
        if (ModelType.entries.none { it.name == modelTypeStr }) return@composable

        // Glass host for the model-configure detail route (ENC-437,
        // ENC-431/432/433/434/435/436 precedent): one shared HazeState
        // for the glazed back header; the Neo family ignores it (glass
        // disabled in spec).
        EnclaveGlassHost {
            ModelConfigurationRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsConnectorsRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.CONNECTORS,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the connectors detail route (ENC-1086, ENC-431
        // precedent): one shared HazeState for the glazed back header; the
        // Neo family ignores it (glass disabled in spec). The GitHub
        // ViewModel is graph-scoped (settingsGraphEntry), shared with the
        // GitHub detail route below, following ENC-891.
        EnclaveGlassHost {
            ConnectorsRoute(
                onNavigateBack = { onPopBackStack() },
                onNavigateToGitHub = { onNavigate(SettingsDestination.CONNECTOR_GITHUB) },
                gitHubViewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsGitHubConnectorRoute(
    onPopBackStack: () -> Unit,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
) {
    composable(
        route = SettingsDestination.CONNECTOR_GITHUB,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        // Glass host for the GitHub connector detail route (ENC-1086,
        // ENC-431 precedent). ViewModel graph-scoped as above (ENC-891).
        EnclaveGlassHost {
            GitHubConnectorRoute(
                onNavigateBack = { onPopBackStack() },
                gitHubViewModel = hiltViewModel(settingsGraphEntry(backStackEntry, graphBackStackEntry)),
            )
        }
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
private fun settingsGraphEntry(
    backStackEntry: NavBackStackEntry,
    graphBackStackEntry: (NavBackStackEntry) -> NavBackStackEntry,
): NavBackStackEntry = remember(backStackEntry) { graphBackStackEntry(backStackEntry) }
