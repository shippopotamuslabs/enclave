package com.browntowndev.enclave.feature.settings.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.settings.ByokConfigureRoute
import com.browntowndev.enclave.feature.settings.ByokConfigureViewModel
import com.browntowndev.enclave.feature.settings.ByokCustomHeadersRoute
import com.browntowndev.enclave.feature.settings.ConnectorsRoute
import com.browntowndev.enclave.feature.settings.LiveVoiceConfigureRoute
import com.browntowndev.enclave.feature.settings.LiveVoiceConfigureViewModel
import com.browntowndev.enclave.feature.settings.LocalModelConfigureRoute
import com.browntowndev.enclave.feature.settings.LocalModelConfigureViewModel
import com.browntowndev.enclave.feature.settings.MediaConfigureRoute
import com.browntowndev.enclave.feature.settings.MediaConfigureViewModel
import com.browntowndev.enclave.feature.settings.ModelConfigurationRoute
import com.browntowndev.enclave.feature.settings.ModelConfigurationViewModel
import com.browntowndev.enclave.feature.settings.SettingsRoute
import com.browntowndev.enclave.feature.settings.SettingsViewModel
import com.browntowndev.enclave.feature.settings.TtsConfigureRoute
import com.browntowndev.enclave.feature.settings.TtsConfigureViewModel

internal fun NavGraphBuilder.settingsMainRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
    onNavigateToProfileBuilder: () -> Unit = {},
) {
    composable(
        route = SettingsDestination.MAIN,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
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
                // ENC-911: destination binds its own destination-scoped
                // SettingsViewModel instance (plain hiltViewModel on
                // this entry); shared transient state lives in the
                // @Singleton configure holders (ENC-521/ENC-525).
                viewModel = hiltViewModel<SettingsViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsByokConfigureRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.BYOK_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the BYOK configure detail route (ENC-431, ENC-430
        // precedent): one shared HazeState for the glazed back header; the
        // Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            ByokConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                onNavigateToCustomHeaders = {
                    onNavigate(SettingsDestination.BYOK_CUSTOM_HEADERS)
                },
                // ENC-521: each BYOK destination binds its own
                // destination-scoped ByokConfigureViewModel instance (plain
                // hiltViewModel on this entry); preset draft sharing across
                // the configure ↔ custom-headers round trip comes from the
                // shared @Singleton ByokConfigureStateHolder.
                viewModel = hiltViewModel<ByokConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsTtsConfigureRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.TTS_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the TTS configure detail route (ENC-433,
        // ENC-431/432 precedent): one shared HazeState for the glazed back
        // header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            TtsConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                // ENC-521: destination binds its own destination-scoped
                // TtsConfigureViewModel instance (plain hiltViewModel on
                // this entry) over the shared @Singleton
                // TtsConfigureStateHolder.
                viewModel = hiltViewModel<TtsConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsLiveVoiceConfigureRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.LIVE_VOICE_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the live-voice configure detail route (ENC-434,
        // ENC-431/432 precedent): one shared HazeState for the glazed
        // back header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            LiveVoiceConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                // ENC-521: destination binds its own destination-scoped
                // LiveVoiceConfigureViewModel instance (plain hiltViewModel
                // on this entry) over the shared @Singleton
                // LiveVoiceConfigureStateHolder.
                viewModel = hiltViewModel<LiveVoiceConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsMediaConfigureRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.MEDIA_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the media-configure detail route (ENC-435,
        // ENC-431/432/433/434 precedent): one shared HazeState for the
        // glazed back header; the Neo family ignores it (glass disabled
        // in spec).
        EnclaveGlassHost {
            MediaConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                // ENC-521: destination binds its own destination-scoped
                // MediaConfigureViewModel instance (plain hiltViewModel
                // on this entry) over the shared @Singleton
                // MediaConfigureStateHolder.
                viewModel = hiltViewModel<MediaConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsByokCustomHeadersRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.BYOK_CUSTOM_HEADERS,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the BYOK custom-headers detail route (ENC-432,
        // ENC-431 precedent): one shared HazeState for the glazed back
        // header; the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            ByokCustomHeadersRoute(
                onNavigateBack = { onPopBackStack() },
                viewModel = hiltViewModel<ByokConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsLocalModelConfigureRoute(
    onPopBackStack: () -> Unit,
) {
    composable(
        route = SettingsDestination.LOCAL_MODEL_CONFIGURE,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) { _ ->
        // Glass host for the local-model-configure detail route
        // (ENC-436, ENC-431/432/433/434/435 precedent): one shared
        // HazeState for the glazed back header; the Neo family ignores
        // it (glass disabled in spec).
        EnclaveGlassHost {
            LocalModelConfigureRoute(
                onNavigateBack = { onPopBackStack() },
                // ENC-525: destination binds its own destination-scoped
                // LocalModelConfigureViewModel instance (plain
                // hiltViewModel on this entry) over the shared
                // @Singleton LocalModelConfigureStateHolder.
                viewModel = hiltViewModel<LocalModelConfigureViewModel>(),
            )
        }
    }
}

internal fun NavGraphBuilder.settingsModelConfigureRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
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
                onOpenProvidedModel = { modelId ->
                    onNavigate(
                        SettingsDestination.PROVIDED_MODEL_CONFIGURE.replace(
                            "{modelId}",
                            android.net.Uri.encode(modelId),
                        ),
                    )
                },
                // ENC-525: destination binds its own destination-scoped
                // ModelConfigurationViewModel instance (plain
                // hiltViewModel on this entry) over the shared
                // @Singleton AssignmentStateHolder.
                viewModel = hiltViewModel<ModelConfigurationViewModel>(),
            )
        }
    }
}

/**
 * Shared registration for connectors detail routes (ENC-1086): the settings
 * transitions plus the EnclaveGlassHost wrapper (ENC-431 precedent; Neo
 * ignores the host). ViewModels stay destination-scoped per route — the
 * GitHub ViewModel is deliberately not graph-shared across destinations
 * (ForbiddenSharedGraphViewModel forbids sharing one across entries).
 */

internal fun NavGraphBuilder.settingsDetailRoute(
    route: String,
    content: @Composable () -> Unit,
) {
    composable(
        route = route,
        enterTransition = { settingsEnterTransition() },
        exitTransition = { settingsExitTransition() },
        popEnterTransition = { settingsPopEnterTransition() },
        popExitTransition = { settingsPopExitTransition() },
    ) {
        EnclaveGlassHost { content() }
    }
}

internal fun NavGraphBuilder.settingsConnectorsRoute(
    onNavigate: (String) -> Unit,
    onPopBackStack: () -> Unit,
) {
    settingsDetailRoute(SettingsDestination.CONNECTORS) {
        ConnectorsRoute(
            onNavigateBack = { onPopBackStack() },
            onNavigateToDestination = onNavigate,
        )
    }
}
