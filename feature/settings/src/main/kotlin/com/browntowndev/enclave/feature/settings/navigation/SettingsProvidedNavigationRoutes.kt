package com.browntowndev.enclave.feature.settings.navigation

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.settings.ProvidedModelConfigureRoute
import com.browntowndev.enclave.feature.settings.ProvidedModelConfigureViewModel

/** Provided model detail destination (ENC-1077): glass host precedent from the BYOK configure route. */
internal fun NavGraphBuilder.settingsProvidedModelConfigureRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.PROVIDED_MODEL_CONFIGURE,
        arguments =
            listOf(
                navArgument("modelId") {
                    type = NavType.StringType
                },
            ),
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { backStackEntry ->
        val modelId = backStackEntry.arguments?.getString("modelId") ?: return@composable
        if (modelId.isBlank()) return@composable
        EnclaveGlassHost {
            ProvidedModelConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel<ProvidedModelConfigureViewModel>(),
            )
        }
    }
}
