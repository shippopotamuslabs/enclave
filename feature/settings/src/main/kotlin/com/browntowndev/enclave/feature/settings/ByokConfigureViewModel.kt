package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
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

private const val BYOK_STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the BYOK configure destinations
 * (ENC-521 slice 1): `ByokConfigureRoute` and `ByokCustomHeadersRoute`.
 * Each BYOK destination binds its own destination-scoped instance over the
 * shared [ByokConfigureStateHolder], so the preset draft survives the
 * configure ↔ custom-headers round trip exactly as it did under the
 * graph-scoped [SettingsViewModel].
 * Transient form state lives in [ByokConfigureStateHolder], shared with
 * [SettingsViewModel] for the main-sheet selection handoff; repository-backed
 * slices are collected from the same use cases and assembled through
 * the same [SettingsUiStateFactory] pipeline, so the screens render the
 * identical [SettingsUiState] as before.
 */
@HiltViewModel
internal class ByokConfigureViewModel
    @Inject
    constructor(
        private val apiProvidersDelegate: SettingsApiProvidersDelegate,
        private val searchDelegate: SettingsSearchDelegate,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val errorHandler: ViewModelErrorHandler,
        internal val byokState: ByokConfigureStateHolder,
    ) : ViewModel() {
        val snackbarMessages: Flow<String> = byokState.snackbarMessages

        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()
        private val getAuthStateUseCase = settingsUseCases.auth.getAuthState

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
                started = SharingStarted.WhileSubscribed(BYOK_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        fun onApiModelAssetFieldChange(asset: ApiModelAssetUi) =
            apiProvidersDelegate.onApiProviderAssetDraftChange(viewModelScope, byokState.apiState, byokState.currentApiKey, asset)

        fun onApiModelConfigFieldChange(config: ApiModelConfigUi) =
            apiProvidersDelegate.onApiModelConfigFieldChange(byokState.apiState, config)

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(byokState.apiState, byokState.currentApiKey, key)
        }

        fun onTavilyApiKeyChange(key: String) =
            searchDelegate.onTavilyApiKeyChange(
                viewModelScope,
                byokState.currentTavilyApiKey,
                byokState.searchSkillState,
                persistedSettingsFlow,
                key,
            )

        fun onSelectReusableApiCredential(credentialAlias: String?) {
            val provider =
                byokState.apiState.value.assetDraft
                    ?.provider
                    ?.toDomain() ?: return
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.api.reusableCredential.select",
                    "Failed to select reusable API credential",
                    "",
                    classification = FailureClassification.EXPECTED,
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
                if (byokState.apiState.value.assetDraft
                        ?.provider
                        ?.toDomain() != provider
                ) {
                    return@launch
                }
                byokState.currentApiKey.value = ""
                byokState.apiState.update { state ->
                    state.copy(
                        selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                        selectedReusableApiCredentialName = reusableCredential?.displayName,
                        connectionTestStatus = ApiConnectionTestStatus.IDLE,
                    )
                }
            }
        }

        fun onShowOpenRouterProvidersSheet(
            show: Boolean,
            modelId: String = "",
        ) {
            viewModelScope.launch {
                apiProvidersDelegate.onShowOpenRouterProvidersSheet(
                    scope = this,
                    apiState = byokState.apiState,
                    show = show,
                    modelId = modelId,
                )
            }
        }

        fun onSaveApiCredentials(onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit) =
            apiProvidersDelegate.onSaveApiCredentials(
                viewModelScope,
                byokState.apiState,
                byokState.currentApiKey,
                onSuccess,
                { byokState.snackbarChannel.trySend(it) },
                isSignedIn = getAuthStateUseCase().value is AuthState.Authenticated,
            )

        fun onSaveApiModelConfig(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveApiModelConfig(viewModelScope, byokState.apiState, onSuccess)

        fun onSaveSearchSkillSettings(onSuccess: () -> Unit) =
            searchDelegate.onSaveSearchSkillSettings(
                viewModelScope,
                persistedSettingsFlow,
                byokState.searchSkillState,
                byokState.currentTavilyApiKey,
                byokState.currentExaApiKey,
                { getAuthStateUseCase().value is AuthState.Authenticated },
                onSuccess,
            )

        fun onDeleteVaultedApiModelAsset(
            id: ApiCredentialsId,
            vaultCredentialId: String,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteVaultedApiModelAsset(
            viewModelScope,
            byokState.deletionState,
            id,
            vaultCredentialId,
            { byokState.snackbarChannel.trySend(it) },
            onSuccess,
        )

        val onSearchEnabledChange: (Boolean) -> Unit =
            { enabled -> searchDelegate.onSearchEnabledChange(byokState.searchSkillState, enabled) }

        val onClearTavilyApiKey: () -> Unit =
            { searchDelegate.onClearTavilyApiKey(viewModelScope, byokState.currentTavilyApiKey) }

        val onFetchApiModels: () -> Unit =
            { apiProvidersDelegate.onFetchApiModels(viewModelScope, byokState.apiState, byokState.currentApiKey) }

        val onTestApiProviderConnection: () -> Unit =
            {
                apiProvidersDelegate.onTestApiProviderConnection(viewModelScope, byokState.apiState, byokState.currentApiKey) {
                    byokState.snackbarChannel.trySend(it)
                }
            }

        val onUpdateModelSearchQuery: (String) -> Unit =
            { query -> byokState.apiState.value = byokState.apiState.value.copy(modelSearchQuery = query) }

        val onToggleModelProviderFilter: (String) -> Unit =
            { provider ->
                val filters = byokState.apiState.value.modelProviderFilters
                byokState.apiState.value =
                    byokState.apiState.value.copy(
                        modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                    )
            }

        val onClearModelProviderFilters: () -> Unit =
            { byokState.apiState.value = byokState.apiState.value.copy(modelProviderFilters = emptySet()) }

        val onUpdateModelSortOption: (ModelSortOption) -> Unit =
            { option -> byokState.apiState.value = byokState.apiState.value.copy(modelSortOption = option) }

        val onAddCustomHeader: () -> Unit =
            {
                val draft = byokState.apiState.value.presetDraft
                if (draft != null) {
                    byokState.apiState.value =
                        byokState.apiState.value.copy(presetDraft = draft.copy(customHeaders = draft.customHeaders + CustomHeaderUi()))
                }
            }

        val onDeleteCustomHeader: (Int) -> Unit =
            { index ->
                val draft = byokState.apiState.value.presetDraft
                if (draft != null) {
                    byokState.apiState.value =
                        byokState.apiState.value.copy(
                            presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { removeAt(index) }),
                        )
                }
            }

        val onCleanupCustomHeaders: () -> Unit =
            {
                val draft = byokState.apiState.value.presetDraft
                if (draft != null) {
                    byokState.apiState.value =
                        byokState.apiState.value.copy(
                            presetDraft =
                                draft.copy(
                                    customHeaders = draft.customHeaders.filter { it.key.isNotBlank() && it.value.isNotBlank() },
                                ),
                        )
                }
            }

        val onBackToByokList: () -> Unit =
            {
                byokState.currentApiKey.value = ""
                byokState.currentTavilyApiKey.value = ""
                byokState.currentExaApiKey.value = ""
                byokState.searchSkillState.value = SearchSkillTransientState()
            }
    }

internal data class ReusableCredentialMatch(
    val credentialAlias: String,
    val displayName: String,
)
