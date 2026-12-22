package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val LOCAL_MODEL_STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the Local Model configure destination
 * (ENC-525): `LocalModelConfigureRoute`. The destination binds its own
 * instance over the shared [LocalModelConfigureStateHolder], so the
 * draft the main sheet selected on [SettingsViewModel] survives
 * navigation exactly as it did under the graph-scoped
 * [SettingsViewModel]. Transient form state lives in
 * [LocalModelConfigureStateHolder], shared with [SettingsViewModel] for
 * the main-sheet selection handoff; the settings-wide snackbar channel
 * and the current API key stay in [ByokConfigureStateHolder] (slice-1
 * design). Repository-backed slices are collected from the same use
 * cases and assembled through the same [SettingsUiStateFactory]
 * pipeline, so the screen renders the identical [SettingsUiState] as
 * before.
 */
@HiltViewModel
internal class LocalModelConfigureViewModel
    @Inject
    constructor(
        private val localModelsDelegate: SettingsLocalModelsDelegate,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
        internal val localModelHolder: LocalModelConfigureStateHolder,
        internal val byokState: ByokConfigureStateHolder,
    ) : ViewModel() {
        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()

        val uiState: StateFlow<SettingsUiState> =
            combine(
                settingsUiStateFactory.observeDestinationUiState(
                    persistedSettings = persistedSettingsFlow,
                    apiAssets = apiModelAssetsFlow,
                    ttsAssets = ttsProviderAssetsFlow,
                    liveVoiceAssets = liveVoiceProviderAssetsFlow,
                    mediaAssets = mediaProviderAssetsFlow,
                    defaultModels = settingsUseCases.assignments.getDefaultModels(),
                    authState = settingsUseCases.auth.getAuthState(),
                    apiState = byokState.apiState,
                    localModelsState = localModelHolder.localModelsState,
                    localAssets = settingsUseCases.localModels.getLocalModelAssets(),
                    modelPackRows = localModelPackRowsFlow(settingsUseCases.localModels, observeDownloadWorkUseCase),
                    localModelPresence = localModelPresenceFlow(settingsUseCases.localModels, observeDownloadWorkUseCase),
                    searchSkillState = byokState.searchSkillState,
                    deletionState = byokState.deletionState,
                    currentTavilyApiKey = byokState.currentTavilyApiKey,
                    currentExaApiKey = byokState.currentExaApiKey,
                ),
                byokState.currentApiKey,
            ) { state, apiKey ->
                state.copy(currentApiKey = apiKey)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(LOCAL_MODEL_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        fun onLocalModelConfigFieldChange(config: LocalModelConfigUi) =
            localModelsDelegate.onModelConfigFieldChange(localModelHolder.localModelsState, config)

        fun onSaveLocalModelConfig(onSuccess: () -> Unit) =
            localModelsDelegate.onSaveLocalModelConfig(viewModelScope, localModelHolder.localModelsState, onSuccess)

        fun onClearSelectedLocalModel() {
            localModelHolder.localModelsState.value =
                localModelHolder.localModelsState.value.copy(selectedAsset = null, configDraft = null)
        }
    }
