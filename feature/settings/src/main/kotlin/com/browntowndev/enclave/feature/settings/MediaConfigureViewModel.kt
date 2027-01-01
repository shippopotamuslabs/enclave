package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val MEDIA_STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the Media configure destination
 * (ENC-521 slice 4): `MediaConfigureRoute`. The destination binds its
 * own instance over the shared [MediaConfigureStateHolder], so the
 * draft the main sheet selected on [SettingsViewModel] survives
 * navigation exactly as it did under the graph-scoped
 * [SettingsViewModel]. Transient form state lives in
 * [MediaConfigureStateHolder], shared with [SettingsViewModel] for
 * the main-sheet selection handoff; the settings-wide snackbar channel
 * and the current API key stay in [ByokConfigureStateHolder] (slice-1
 * design). Repository-backed slices are collected from the same use
 * cases and assembled through the same [SettingsUiStateFactory]
 * pipeline, so the screen renders the identical [SettingsUiState] as
 * before.
 */
@HiltViewModel
internal class MediaConfigureViewModel
    @Inject
    constructor(
        private val apiProvidersDelegate: SettingsApiProvidersDelegate,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val errorHandler: ViewModelErrorHandler,
        internal val mediaHolder: MediaConfigureStateHolder,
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
                    mediaState = mediaHolder.mediaState,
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
                started = SharingStarted.WhileSubscribed(MEDIA_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        fun onFetchMediaModels() = apiProvidersDelegate.onFetchMediaModels(viewModelScope, mediaHolder.mediaState, byokState.currentApiKey)

        fun onMediaAssetFieldChange(asset: MediaProviderAssetUi) =
            apiProvidersDelegate.onMediaAssetFieldChange(
                session =
                    MediaProviderEditingSession(
                        scope = viewModelScope,
                        mediaState = mediaHolder.mediaState,
                        apiState = byokState.apiState,
                        currentApiKey = byokState.currentApiKey,
                    ),
                assignmentsUseCases = assignmentsUseCases,
                asset = asset,
            )

        fun onSaveMediaProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveMediaProvider(
                viewModelScope,
                mediaHolder.mediaState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentsUseCases,
                onSuccess = onSuccess,
            )

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(byokState.apiState, byokState.currentApiKey, key)
        }

        fun onSelectReusableMediaApiCredential(credentialAlias: String?) {
            val draft = mediaHolder.mediaState.value.assetDraft ?: return
            val provider = draft.provider.toDomain()
            val excludeMediaProviderId = draft.id.takeIf { it.isNotEmpty() }?.let { MediaProviderId(it) }
            viewModelScope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.media.reusableCredential.select",
                    "Failed to select reusable Media API credential",
                    "",
                ),
            ) {
                val reusableCredential =
                    findReusableCredentialMatch(
                        CredentialAssetFlows(
                            apiAssets = apiModelAssetsFlow,
                            mediaAssets = mediaProviderAssetsFlow,
                            ttsAssets = ttsProviderAssetsFlow,
                            liveVoiceAssets = liveVoiceProviderAssetsFlow,
                        ),
                        provider = provider,
                        credentialAlias = credentialAlias,
                        excludeMediaProviderId = excludeMediaProviderId,
                    )
                if (mediaHolder.mediaState.value.assetDraft
                        ?.provider
                        ?.toDomain() != provider
                ) {
                    return@launch
                }
                byokState.currentApiKey.value = ""
                mediaHolder.mediaState.update { state ->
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
                if (reusableCredential != null) {
                    onFetchMediaModels()
                }
            }
        }

        fun onUpdateMediaModelSearchQuery(query: String) {
            mediaHolder.mediaState.value = mediaHolder.mediaState.value.copy(modelSearchQuery = query)
        }

        fun onToggleMediaModelProviderFilter(provider: String) {
            val filters = mediaHolder.mediaState.value.modelProviderFilters
            mediaHolder.mediaState.value =
                mediaHolder.mediaState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
        }

        fun onClearMediaModelProviderFilters() {
            mediaHolder.mediaState.value = mediaHolder.mediaState.value.copy(modelProviderFilters = emptySet())
        }

        fun onUpdateMediaModelSortOption(option: ModelSortOption) {
            mediaHolder.mediaState.value = mediaHolder.mediaState.value.copy(modelSortOption = option)
        }

        fun onBackToMediaList() {
            byokState.currentApiKey.value = ""
            mediaHolder.mediaState.value =
                mediaHolder.mediaState.value.copy(
                    selectedAsset = null,
                    assetDraft = null,
                    selectedReusableApiCredentialAlias = null,
                    selectedReusableApiCredentialName = null,
                    isDiscoveringApiModels = false,
                    discoveredApiModels = emptyList(),
                )
        }
    }
