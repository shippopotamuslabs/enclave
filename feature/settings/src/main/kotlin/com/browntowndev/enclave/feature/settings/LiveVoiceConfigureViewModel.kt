package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val LIVE_VOICE_STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the Live Voice configure destination
 * (ENC-521 slice 3): `LiveVoiceConfigureRoute`. The destination binds its
 * own instance over the shared [LiveVoiceConfigureStateHolder], so the
 * draft the main sheet selected on [SettingsViewModel] survives
 * navigation exactly as it did under the graph-scoped
 * [SettingsViewModel]. Transient form state lives in
 * [LiveVoiceConfigureStateHolder], shared with [SettingsViewModel] for
 * the main-sheet selection handoff; the settings-wide snackbar channel
 * and the current API key stay in [ByokConfigureStateHolder] (slice-1
 * design). Repository-backed slices are collected from the same use
 * cases and assembled through the same [SettingsUiStateFactory]
 * pipeline, so the screen renders the identical [SettingsUiState] as
 * before.
 */
@HiltViewModel
internal class LiveVoiceConfigureViewModel
    @Inject
    constructor(
        private val apiProvidersDelegate: SettingsApiProvidersDelegate,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val errorHandler: ViewModelErrorHandler,
        internal val liveVoiceHolder: LiveVoiceConfigureStateHolder,
        internal val byokState: ByokConfigureStateHolder,
    ) : ViewModel() {
        val snackbarMessages: Flow<String> = byokState.snackbarMessages

        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()
        private val assignmentsUseCases = settingsUseCases.assignments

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
                    liveVoiceState = liveVoiceHolder.liveVoiceState,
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
                started = SharingStarted.WhileSubscribed(LIVE_VOICE_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        fun onFetchLiveVoiceModels() =
            apiProvidersDelegate.onFetchLiveVoiceModels(viewModelScope, liveVoiceHolder.liveVoiceState, byokState.currentApiKey)

        fun onLiveVoiceAssetFieldChange(asset: LiveVoiceProviderAssetUi) =
            apiProvidersDelegate.onLiveVoiceAssetFieldChange(
                viewModelScope,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentsUseCases,
                asset = asset,
            )

        fun onSaveLiveVoiceProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveLiveVoiceProvider(
                viewModelScope,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentsUseCases,
                onSuccess = onSuccess,
            )

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(byokState.apiState, byokState.currentApiKey, key)
        }

        fun onSelectReusableLiveVoiceApiCredential(credentialAlias: String?) {
            val provider =
                liveVoiceHolder.liveVoiceState.value.assetDraft
                    ?.provider
                    ?.toDomain()
                    ?: liveVoiceHolder.liveVoiceState.value.selectedAsset
                        ?.provider
                        ?.toDomain()
                    ?: return
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.liveVoice.reusableCredential.select",
                    "Failed to select reusable Live Voice API credential",
                    "",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                val reusableCredential =
                    findReusableCredentialMatch(
                        apiModelAssetsFlow,
                        mediaProviderAssetsFlow,
                        ttsProviderAssetsFlow,
                        liveVoiceProviderAssetsFlow,
                        provider,
                        credentialAlias,
                    )
                val currentProvider =
                    liveVoiceHolder.liveVoiceState.value.assetDraft
                        ?.provider
                        ?.toDomain()
                        ?: liveVoiceHolder.liveVoiceState.value.selectedAsset
                            ?.provider
                            ?.toDomain()
                if (currentProvider != provider) return@launch
                byokState.currentApiKey.value = ""
                liveVoiceHolder.liveVoiceState.update { state ->
                    state.copy(
                        selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                        selectedReusableApiCredentialName = reusableCredential?.displayName,
                        discoveredApiModels = emptyList(),
                        discoveredApiModelScope = null,
                        isDiscoveringApiModels = false,
                        modelSearchQuery = "",
                        modelProviderFilters = emptySet(),
                        modelSortOption = ModelSortOption.A_TO_Z,
                    )
                }
            }
        }

        fun onUpdateLiveVoiceModelSearchQuery(query: String) {
            liveVoiceHolder.liveVoiceState.value = liveVoiceHolder.liveVoiceState.value.copy(modelSearchQuery = query)
        }

        fun onToggleLiveVoiceModelProviderFilter(provider: String) {
            val filters = liveVoiceHolder.liveVoiceState.value.modelProviderFilters
            liveVoiceHolder.liveVoiceState.value =
                liveVoiceHolder.liveVoiceState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
        }

        fun onClearLiveVoiceModelProviderFilters() {
            liveVoiceHolder.liveVoiceState.value = liveVoiceHolder.liveVoiceState.value.copy(modelProviderFilters = emptySet())
        }

        fun onUpdateLiveVoiceModelSortOption(option: ModelSortOption) {
            liveVoiceHolder.liveVoiceState.value = liveVoiceHolder.liveVoiceState.value.copy(modelSortOption = option)
        }

        fun onBackToLiveVoiceList() {
            byokState.currentApiKey.value = ""
            liveVoiceHolder.liveVoiceState.value = LiveVoiceProvidersTransientState()
        }
    }
