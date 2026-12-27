package com.browntowndev.enclave.feature.settings.navigation

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.settings.EnabledModelsRoute
import com.browntowndev.enclave.feature.settings.GitHubConnectorRoute
import com.browntowndev.enclave.feature.settings.ModelConfigurationViewModel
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

internal fun NavGraphBuilder.settingsEnabledModelsRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
) {
    // Shared detail-route registration (transitions + glass host) via
    // settingsDetailRoute (ENC-1162): the Enabled Models page is its own
    // destination, pushed from the Model Configuration nav card; its
    // back arrow pops back to it.
    settingsDetailRoute(SettingsDestination.ENABLED_MODELS) {
        EnabledModelsRoute(
            onNavigateBack = { onPopBackStack() },
            onOpenProvidedModel = { modelId ->
                onNavigate(
                    SettingsDestination.PROVIDED_MODEL_CONFIGURE.replace(
                        "{modelId}",
                        android.net.Uri.encode(modelId),
                    ),
                )
            },
            // Destination-scoped ModelConfigurationViewModel over the
            // shared @Singleton AssignmentStateHolder (ENC-525 seam):
            // toggles write the same enabled-models state the Model
            // Configuration nav card subtitle reads.
            viewModel = hiltViewModel<ModelConfigurationViewModel>(),
        )
    }
}
