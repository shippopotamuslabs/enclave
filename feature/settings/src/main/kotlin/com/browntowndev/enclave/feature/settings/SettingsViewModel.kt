package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.theme.SetThemeFamilyUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.telemetry.ObserveUsageSpendSummaryUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.theme.ThemeFamily
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STATE_SHARING_TIMEOUT_MS = 5_000L

// ENC-943 (TooManyFunctions, 148 functions): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LargeClass, 874 lines): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LongParameterList, 19 params): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
@Suppress("TooManyFunctions", "LargeClass", "LongParameterList")
@HiltViewModel
internal class SettingsViewModel
    @Inject
    constructor(
        private val generalDelegate: SettingsGeneralDelegate,
        private val memoriesDelegate: SettingsMemoriesDelegate,
        private val dataControlsDelegate: SettingsDataControlsDelegate,
        private val localModelsDelegate: SettingsLocalModelsDelegate,
        private val apiProvidersDelegate: SettingsApiProvidersDelegate,
        private val searchDelegate: SettingsSearchDelegate,
        private val assignmentsDelegate: SettingsAssignmentsDelegate,
        private val usageSpendDelegate: SettingsUsageSpendDelegate,
        private val deletionHelper: SettingsDeletionHelper,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val observeUsageSpendSummaryUseCase: ObserveUsageSpendSummaryUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val observeEmbeddingProgress: ObserveEmbeddingProgressUseCase,
        private val observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
        private val observeThemePreferencesUseCase: ObserveThemePreferencesUseCase,
        private val setThemeFamilyUseCase: SetThemeFamilyUseCase,
        private val byokState: ByokConfigureStateHolder,
    ) : ViewModel() {
        private val _sheetVisibility = MutableStateFlow(SheetVisibilityState())
        private val _memoriesState = MutableStateFlow(MemoriesTransientState())
        private val _feedbackText = MutableStateFlow("")
        private val _localModelsState = MutableStateFlow(LocalModelsTransientState())
        private val _ttsState = MutableStateFlow(TtsProvidersTransientState())
        private val _liveVoiceState = MutableStateFlow(LiveVoiceProvidersTransientState())
        private val _mediaState = MutableStateFlow(MediaProvidersTransientState())
        private val _assignmentState = MutableStateFlow(AssignmentDialogTransientState())
        private val _dataControlsState = MutableStateFlow(DataControlsTransientState())
        private val _xSearchState = MutableStateFlow(XSearchTransientState())
        private val _vaultReauthSheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
        private val _usageSpendPeriod = MutableStateFlow(UsagePeriodUi.LIFETIME)
        private val _providedUsageOpenRequests = MutableStateFlow(0)
        private val _snackbarMessages = Channel<String>(Channel.BUFFERED)

        private val _currentXApiKey = MutableStateFlow("")

        val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

        private val localModelUseCases = settingsUseCases.localModels
        private val assignmentUseCases = settingsUseCases.assignments
        private val memoriesUseCases = settingsUseCases.memories
        private val getAuthStateUseCase = settingsUseCases.auth.getAuthState

        private val localModelAssetsFlow = localModelUseCases.getLocalModelAssets()
        private val utilityModelsFlow = localModelUseCases.observeActiveUtilityModels()
        private val downloadTerminalEventsFlow =
            observeDownloadWorkUseCase()
                .map { snapshot ->
                    snapshot != null && (snapshot.isTerminalSuccess || snapshot.isTerminalFailure)
                }.distinctUntilChanged()

        private val optionalPackDecisionsFlow = localModelUseCases.observeOptionalPackDecisions()
        private val failedDownloadShasFlow = localModelUseCases.observeFailedDownloadShas()

        /**
         * Shared retrigger skeleton for one-shot settings snapshots: each new
         * trigger value cancels the in-flight fetch and emits a fresh snapshot.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun <T, R> retriggerOnDownloadInputs(
            trigger: Flow<T>,
            fetch: suspend (T) -> R,
        ): Flow<R> =
            trigger.flatMapLatest { value ->
                flow { emit(fetch(value)) }
            }

        private val modelPackRowsFlow =
            retriggerOnDownloadInputs(
                trigger =
                    combine(
                        localModelAssetsFlow,
                        utilityModelsFlow,
                        downloadTerminalEventsFlow,
                        optionalPackDecisionsFlow,
                        failedDownloadShasFlow,
                    ) { _, _, _, _, failedShas ->
                        failedShas
                    },
            ) { failedShas ->
                localModelUseCases.getModelPacksForSettings(failedShas)
            }

        private val localModelPresenceFlow =
            retriggerOnDownloadInputs(
                trigger =
                    combine(
                        localModelAssetsFlow,
                        downloadTerminalEventsFlow,
                        failedDownloadShasFlow,
                    ) { assets, _, failedShas ->
                        assets to failedShas
                    },
            ) { (assets, failedShas) ->
                localModelUseCases.getLocalModelPresenceForSettings(assets, failedShas)
            }
        private val memoriesFlow =
            memoriesUseCases.getAllMemoriesFlow().map { memories ->
                memories.map { StoredMemory(it.id, it.content, it.category.toUi()) }
            }

        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()

        private val usageSpendSummaryFlow =
            _usageSpendPeriod
                .flatMapLatest { period ->
                    observeUsageSpendSummaryUseCase(period.toDomain())
                }.distinctUntilChanged()

        private val providedMonthlyUsageFlow = usageSpendDelegate.providedMonthlyUsageFlow(_providedUsageOpenRequests)

        private val themeFamilyFlow =
            observeThemePreferencesUseCase()
                .map { prefs ->
                    when (prefs.family) {
                        ThemeFamily.Tonal -> ThemeFamilyUi.Tonal
                        ThemeFamily.NeoBrutalist -> ThemeFamilyUi.NeoBrutalist
                    }
                }.distinctUntilChanged()

        val uiState: StateFlow<SettingsUiState> =
            combine(
                settingsUiStateFactory.observeUiState(
                    SettingsUiStateSources(
                        persistedSettings = persistedSettingsFlow,
                        localAssets = localModelAssetsFlow,
                        apiAssets = apiModelAssetsFlow,
                        ttsAssets = ttsProviderAssetsFlow,
                        liveVoiceAssets = liveVoiceProviderAssetsFlow,
                        mediaAssets = mediaProviderAssetsFlow,
                        defaultModels = assignmentUseCases.getDefaultModels(),
                        authState = settingsUseCases.auth.getAuthState(),
                        entitlementState = observeEntitlementStateUseCase(),
                        sheetVisibility = _sheetVisibility,
                        memories = memoriesFlow,
                        feedbackText = _feedbackText,
                        localModelsState = _localModelsState,
                        apiState = byokState.apiState,
                        ttsState = _ttsState,
                        liveVoiceState = _liveVoiceState,
                        mediaState = _mediaState,
                        searchSkillState = byokState.searchSkillState,
                        assignmentsState = _assignmentState,
                        deletionState = byokState.deletionState,
                        memoriesState = _memoriesState,
                        dataControlsState = _dataControlsState,
                        currentTavilyApiKey = byokState.currentTavilyApiKey,
                        currentExaApiKey = byokState.currentExaApiKey,
                        currentXApiKey = _currentXApiKey,
                        xSearchState = _xSearchState,
                        syncIndexingStatus = observeEmbeddingProgress.syncIndexingStatus,
                        vaultReauthSheet = _vaultReauthSheet,
                        usageSpendSummary = usageSpendSummaryFlow,
                        providedMonthlyUsageResult = providedMonthlyUsageFlow,
                        modelPackRows = modelPackRowsFlow,
                        localModelPresence = localModelPresenceFlow,
                    ),
                ),
                themeFamilyFlow,
                byokState.currentApiKey,
            ) { state, family, apiKey ->
                state.copy(home = state.home.copy(themeFamily = family), currentApiKey = apiKey)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        fun onThemeFamilyChange(family: ThemeFamilyUi) {
            viewModelScope.launch {
                setThemeFamilyUseCase(
                    when (family) {
                        ThemeFamilyUi.Tonal -> ThemeFamily.Tonal
                        ThemeFamilyUi.NeoBrutalist -> ThemeFamily.NeoBrutalist
                    },
                )
            }
        }

        // --- General / Auth ---
        fun onThemeChange(theme: AppThemeUi) = generalDelegate.onThemeChange(viewModelScope, theme.toDomain())

        fun onHapticResponseChange(enabled: Boolean) = generalDelegate.onHapticResponseChange(viewModelScope, enabled)

        fun onBackgroundInferenceChange(enabled: Boolean) = generalDelegate.onBackgroundInferenceChange(viewModelScope, enabled)

        fun onTranscriptionModeChange(mode: TranscriptionModeUi) =
            generalDelegate.onTranscriptionModeChange(viewModelScope, mode.toDomain())

        fun onDictationStyleChange(style: DictationStyleUi) = generalDelegate.onDictationStyleChange(viewModelScope, style.toDomain())

        fun onLoginWithGoogle() = generalDelegate.onLoginWithGoogle(viewModelScope, _vaultReauthSheet)

        fun onLogout() = generalDelegate.onLogout(viewModelScope)

        /**
         * Settings re-auth sheet handlers — the post-Settings-sign-in flow that mirrors the
         * cold-start vault unlock + reconciliation in `MainViewModel`.
         */
        fun onSubmitVaultReauthPassword(password: String) =
            generalDelegate.onSubmitVaultReauthPassword(viewModelScope, _vaultReauthSheet, password)

        fun onConfirmAdoptCloudFromSettings() = generalDelegate.onConfirmAdoptCloud(viewModelScope, _vaultReauthSheet)

        fun onCancelVaultReauth() = generalDelegate.onCancelVaultReauth(_vaultReauthSheet)

        fun onRetrySyncAndIndexing() = generalDelegate.onRetrySyncAndIndexing(viewModelScope)

        fun onShowCustomizationSheet(show: Boolean) = generalDelegate.onShowCustomizationSheet(_sheetVisibility, show)

        fun onCustomizationEnabledChange(enabled: Boolean) = generalDelegate.onCustomizationEnabledChange(viewModelScope, enabled)

        fun onPromptOptionChange(option: SystemPromptOptionUi) = generalDelegate.onPromptOptionChange(viewModelScope, option)

        fun onCustomPromptTextChange(text: String) = generalDelegate.onCustomPromptTextChange(viewModelScope, text)

        fun onSaveCustomization() = generalDelegate.onSaveCustomization(_sheetVisibility)

        fun onShowTosSheet(show: Boolean) = generalDelegate.onShowTosSheet(_sheetVisibility, show)

        fun onShowFeedbackSheet(show: Boolean) = generalDelegate.onShowFeedbackSheet(_sheetVisibility, show)

        fun onShowUsageSpendSheet(show: Boolean) =
            usageSpendDelegate.onShowUsageSpendSheet(_sheetVisibility, _providedUsageOpenRequests, show)

        fun onUsageSpendPeriodChange(period: UsagePeriodUi) {
            _usageSpendPeriod.value = period
        }

        fun onShowOssLicensesSheet(show: Boolean) = generalDelegate.onShowOssLicensesSheet(_sheetVisibility, show)

        fun onShowVisionSettingsSheet(show: Boolean) = generalDelegate.onShowVisionSettingsSheet(_sheetVisibility, show)

        fun onFeedbackTextChange(text: String) = generalDelegate.onFeedbackTextChange(_feedbackText, text)

        fun onSubmitFeedback() = generalDelegate.onSubmitFeedback(_feedbackText, _sheetVisibility)

        // --- Memories ---
        fun onShowDataControlsSheet(show: Boolean) =
            dataControlsDelegate.onShowDataControlsSheet(_sheetVisibility, _dataControlsState, show)

        fun onRequestDeleteAllChats() = dataControlsDelegate.onRequestDeleteAllChats(_dataControlsState)

        fun onRequestDeleteAllMedia() = dataControlsDelegate.onRequestDeleteAllMedia(_dataControlsState)

        fun onRequestDeleteAllMemories() = dataControlsDelegate.onRequestDeleteAllMemories(_dataControlsState)

        fun onRequestDeleteAllArtifacts() = dataControlsDelegate.onRequestDeleteAllArtifacts(_dataControlsState)

        fun onRequestDeleteAccount() = dataControlsDelegate.onRequestDeleteAccount(_dataControlsState)

        fun onDismissDataControlsConfirmation() = dataControlsDelegate.onDismissDataControlsConfirmation(_dataControlsState)

        fun onAutomaticErrorTrackingChange(enabled: Boolean) = dataControlsDelegate.onAutomaticErrorTrackingChange(viewModelScope, enabled)

        fun onConfirmDeleteAllChats() =
            dataControlsDelegate.onConfirmDeleteAllChats(viewModelScope, _dataControlsState) { _snackbarMessages.trySend(it) }

        fun onConfirmDeleteAllMedia() =
            dataControlsDelegate.onConfirmDeleteAllMedia(viewModelScope, _dataControlsState) { _snackbarMessages.trySend(it) }

        fun onConfirmDeleteAllMemories() =
            dataControlsDelegate.onConfirmDeleteAllMemories(viewModelScope, _dataControlsState) { _snackbarMessages.trySend(it) }

        fun onConfirmDeleteAllArtifacts() =
            dataControlsDelegate.onConfirmDeleteAllArtifacts(viewModelScope, _dataControlsState) { _snackbarMessages.trySend(it) }

        fun onConfirmDeleteAccount() = dataControlsDelegate.onConfirmDeleteAccount(viewModelScope, _dataControlsState)

        fun onShowMemoriesSheet(show: Boolean) = memoriesDelegate.onShowMemoriesSheet(_sheetVisibility, _memoriesState, show)

        fun onAddMemory() = memoriesDelegate.onAddMemory(_memoriesState)

        fun onEditMemory(memory: StoredMemory) = memoriesDelegate.onEditMemory(_memoriesState, memory)

        fun onUpdateMemoryDraft(
            text: String,
            category: MemoryCategoryUi,
        ) = memoriesDelegate.onUpdateMemoryDraft(_memoriesState, text, category)

        fun onSaveMemory() = memoriesDelegate.onSaveMemory(viewModelScope, _memoriesState)

        fun onCancelMemoryEdit() = memoriesDelegate.onCancelMemoryEdit(_memoriesState)

        fun onDeleteMemory(memoryId: String) = memoriesDelegate.onDeleteMemory(viewModelScope, memoryId)

        fun onAllowMemoriesChange(enabled: Boolean) = memoriesDelegate.onAllowMemoriesChange(viewModelScope, enabled)

        fun onDeleteAllMemories(memories: List<StoredMemory>) = memoriesDelegate.onDeleteAllMemories(viewModelScope, memories)

        // --- Local Models ---
        fun onShowModelConfigSheet(show: Boolean) = localModelsDelegate.onShowModelConfigSheet(_localModelsState, show)

        fun onSelectLocalModelAsset(asset: LocalModelAssetUi?) = localModelsDelegate.onSelectLocalModelAsset(_localModelsState, asset)

        fun onSelectLocalModelConfig(config: LocalModelConfigUi?) = localModelsDelegate.onSelectLocalModelConfig(_localModelsState, config)

        fun onLocalModelConfigFieldChange(config: LocalModelConfigUi) =
            localModelsDelegate.onModelConfigFieldChange(_localModelsState, config)

        fun onSaveLocalModelConfig(onSuccess: () -> Unit) =
            localModelsDelegate.onSaveLocalModelConfig(viewModelScope, _localModelsState, onSuccess)

        fun onDeleteLocalModelConfig(
            id: LocalModelConfigurationId,
            onSuccess: () -> Unit,
        ) = localModelsDelegate.onDeleteLocalModelConfig(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteLocalModelAsset(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onDeleteLocalModelAsset(viewModelScope, byokState.deletionState, id)

        fun onReDownloadLocalModel(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onReDownloadLocalModel(viewModelScope, id)

        fun onDownloadModelPack(packId: String) = localModelsDelegate.onDownloadModelPack(viewModelScope, packId)

        fun onReDownloadModelPack(packId: String) = localModelsDelegate.onReDownloadModelPack(viewModelScope, packId)

        fun onDeleteModelPack(packId: String) = localModelsDelegate.onDeleteModelPack(viewModelScope, byokState.deletionState, packId)

        fun onClearSelectedLocalModel() {
            _localModelsState.value = _localModelsState.value.copy(selectedAsset = null, configDraft = null)
        }

        // --- API Providers (BYOK) ---
        fun onShowByokSheet(show: Boolean) = apiProvidersDelegate.onShowByokSheet(byokState.apiState, show)

        fun onSelectApiModelAsset(asset: ApiModelAssetUi?) =
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, asset)

        fun onSelectApiModelConfig(config: ApiModelConfigUi?) = apiProvidersDelegate.onSelectApiModelConfig(byokState.apiState, config)

        fun onDeleteVaultedApiModelAsset(
            id: ApiCredentialsId,
            vaultCredentialId: String,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteVaultedApiModelAsset(
            viewModelScope,
            byokState.deletionState,
            id,
            vaultCredentialId,
            { _snackbarMessages.trySend(it) },
            onSuccess,
        )

        fun onStartCreateApiModelAsset() = apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)

        fun onShowTtsProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowTtsProvidersSheet(_ttsState, show)

        fun onShowLiveVoiceProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowLiveVoiceProvidersSheet(_liveVoiceState, show)

        fun onFetchTtsModels() = apiProvidersDelegate.onFetchTtsModels(viewModelScope, _ttsState, byokState.currentApiKey)

        fun onFetchLiveVoiceModels() = apiProvidersDelegate.onFetchLiveVoiceModels(viewModelScope, _liveVoiceState, byokState.currentApiKey)

        fun onStartCreateTtsProviderAsset() = apiProvidersDelegate.onStartCreateTtsProviderAsset(_ttsState)

        fun onStartCreateLiveVoiceProviderAsset() = apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(_liveVoiceState)

        fun onTtsAssetFieldChange(asset: TtsProviderAssetUi) =
            apiProvidersDelegate.onTtsAssetFieldChange(
                viewModelScope,
                _ttsState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onSaveTtsProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveTtsProvider(
                viewModelScope,
                _ttsState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onSelectTtsProviderAsset(asset: TtsProviderAssetUi?) =
            apiProvidersDelegate.onSelectTtsProviderAsset(viewModelScope, _ttsState, byokState.currentApiKey, asset)

        fun onLiveVoiceAssetFieldChange(asset: LiveVoiceProviderAssetUi) =
            apiProvidersDelegate.onLiveVoiceAssetFieldChange(
                viewModelScope,
                _liveVoiceState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onSaveLiveVoiceProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveLiveVoiceProvider(
                viewModelScope,
                _liveVoiceState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onSelectLiveVoiceProviderAsset(asset: LiveVoiceProviderAssetUi?) =
            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(viewModelScope, _liveVoiceState, byokState.currentApiKey, asset)

        fun onDeleteLiveVoiceProviderAsset(id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId) =
            apiProvidersDelegate.onDeleteLiveVoiceProviderAsset(viewModelScope, id, assignmentUseCases)

        fun onShowMediaProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowMediaProvidersSheet(_mediaState, show)

        fun onStartCreateMediaProviderAsset() = apiProvidersDelegate.onStartCreateMediaProviderAsset(_mediaState)

        fun onMediaAssetFieldChange(asset: MediaProviderAssetUi) =
            apiProvidersDelegate.onMediaAssetFieldChange(
                viewModelScope,
                _mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onFetchMediaModels() = apiProvidersDelegate.onFetchMediaModels(viewModelScope, _mediaState, byokState.currentApiKey)

        fun onSelectMediaProviderAsset(asset: MediaProviderAssetUi?) =
            apiProvidersDelegate.onSelectMediaProviderAsset(viewModelScope, _mediaState, byokState.apiState, byokState.currentApiKey, asset)

        fun onSaveMediaProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveMediaProvider(
                viewModelScope,
                _mediaState,
                byokState.currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onDeleteApiModelAsset(
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteApiModelAsset(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteApiModelConfig(
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) = apiProvidersDelegate.onDeleteApiModelConfig(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteTtsProviderAsset(id: TtsProviderId) = apiProvidersDelegate.onDeleteTtsProviderAsset(viewModelScope, id)

        fun onDeleteMediaProviderAsset(id: MediaProviderId) = apiProvidersDelegate.onDeleteMediaProviderAsset(viewModelScope, id)

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(byokState.apiState, byokState.currentApiKey, key)
        }

        fun onSelectReusableLiveVoiceApiCredential(credentialAlias: String?) {
            val provider =
                _liveVoiceState.value.assetDraft
                    ?.provider
                    ?.toDomain()
                    ?: _liveVoiceState.value.selectedAsset
                        ?.provider
                        ?.toDomain()
                    ?: return
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.liveVoice.reusableCredential.select",
                    "Failed to select reusable Live Voice API credential",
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
                val currentProvider =
                    _liveVoiceState.value.assetDraft
                        ?.provider
                        ?.toDomain()
                        ?: _liveVoiceState.value.selectedAsset
                            ?.provider
                            ?.toDomain()
                if (currentProvider != provider) return@launch
                byokState.currentApiKey.value = ""
                _liveVoiceState.update { state ->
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

        fun onSelectReusableTtsApiCredential(credentialAlias: String?) {
            val provider =
                _ttsState.value.assetDraft
                    ?.provider
                    ?.toDomain()
                    ?: _ttsState.value.selectedAsset
                        ?.provider
                        ?.toDomain()
                    ?: return
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.tts.reusableCredential.select",
                    "Failed to select reusable TTS API credential",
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
                val currentProvider =
                    _ttsState.value.assetDraft
                        ?.provider
                        ?.toDomain()
                        ?: _ttsState.value.selectedAsset
                            ?.provider
                            ?.toDomain()
                if (currentProvider != provider) return@launch
                byokState.currentApiKey.value = ""
                byokState.apiState.update { state ->
                    state.copy(
                        discoveredApiModels = emptyList(),
                        discoveredApiModelScope = null,
                        isDiscoveringApiModels = false,
                        modelSearchQuery = "",
                        modelProviderFilters = emptySet(),
                        modelSortOption = ModelSortOption.A_TO_Z,
                    )
                }
                _ttsState.update { state ->
                    state.copy(
                        selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                        selectedReusableApiCredentialName = reusableCredential?.displayName,
                    )
                }
            }
        }

        fun onSelectReusableMediaApiCredential(credentialAlias: String?) {
            val draft = _mediaState.value.assetDraft ?: return
            val provider = draft.provider.toDomain()
            val excludeMediaProviderId = draft.id.takeIf { it.isNotEmpty() }?.let { MediaProviderId(it) }
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.media.reusableCredential.select",
                    "Failed to select reusable Media API credential",
                    "",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val reusableCredential =
                    findReusableCredentialMatch(
                        apiAssets = apiModelAssetsFlow,
                        mediaAssets = mediaProviderAssetsFlow,
                        ttsAssets = ttsProviderAssetsFlow,
                        liveVoiceAssets = liveVoiceProviderAssetsFlow,
                        provider = provider,
                        credentialAlias = credentialAlias,
                        excludeMediaProviderId = excludeMediaProviderId,
                    )
                if (_mediaState.value.assetDraft
                        ?.provider
                        ?.toDomain() != provider
                ) {
                    return@launch
                }
                byokState.currentApiKey.value = ""
                _mediaState.update { state ->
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

        fun onUpdateTtsModelSearchQuery(query: String) {
            _ttsState.value = _ttsState.value.copy(modelSearchQuery = query)
        }

        fun onUpdateLiveVoiceModelSearchQuery(query: String) {
            _liveVoiceState.value = _liveVoiceState.value.copy(modelSearchQuery = query)
        }

        fun onUpdateMediaModelSearchQuery(query: String) {
            _mediaState.value = _mediaState.value.copy(modelSearchQuery = query)
        }

        fun onToggleTtsModelProviderFilter(provider: String) {
            val filters = _ttsState.value.modelProviderFilters
            _ttsState.value =
                _ttsState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
        }

        fun onToggleLiveVoiceModelProviderFilter(provider: String) {
            val filters = _liveVoiceState.value.modelProviderFilters
            _liveVoiceState.value =
                _liveVoiceState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
        }

        fun onToggleMediaModelProviderFilter(provider: String) {
            val filters = _mediaState.value.modelProviderFilters
            _mediaState.value =
                _mediaState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
        }

        fun onClearTtsModelProviderFilters() {
            _ttsState.value = _ttsState.value.copy(modelProviderFilters = emptySet())
        }

        fun onClearLiveVoiceModelProviderFilters() {
            _liveVoiceState.value = _liveVoiceState.value.copy(modelProviderFilters = emptySet())
        }

        fun onClearMediaModelProviderFilters() {
            _mediaState.value = _mediaState.value.copy(modelProviderFilters = emptySet())
        }

        fun onUpdateTtsModelSortOption(option: ModelSortOption) {
            _ttsState.value = _ttsState.value.copy(modelSortOption = option)
        }

        fun onUpdateLiveVoiceModelSortOption(option: ModelSortOption) {
            _liveVoiceState.value = _liveVoiceState.value.copy(modelSortOption = option)
        }

        fun onUpdateMediaModelSortOption(option: ModelSortOption) {
            _mediaState.value = _mediaState.value.copy(modelSortOption = option)
        }

        fun onBackToMediaList() {
            byokState.currentApiKey.value = ""
            _mediaState.value =
                _mediaState.value.copy(
                    selectedAsset = null,
                    assetDraft = null,
                    selectedReusableApiCredentialAlias = null,
                    selectedReusableApiCredentialName = null,
                    isDiscoveringApiModels = false,
                    discoveredApiModels = emptyList(),
                )
        }

        // --- Search ---
        fun onShowSearchSkillSheet(show: Boolean) = generalDelegate.onShowSearchSkillSheet(_sheetVisibility, show)

        fun onSearchSkillTabChange(index: Int) = generalDelegate.onSearchSkillTabChange(_sheetVisibility, index)

        fun onSearchEnabledChange(enabled: Boolean) = searchDelegate.onSearchEnabledChange(byokState.searchSkillState, enabled)

        fun onTavilyApiKeyChange(key: String) {
            byokState.currentTavilyApiKey.value = key
            if (key.isBlank()) {
                viewModelScope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "settings.search.tavilyKey.change",
                        "Failed to update Tavily API key",
                        "",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    val persisted = persistedSettingsFlow.first()
                    val latestKey = byokState.currentTavilyApiKey.value
                    if (latestKey.isBlank()) {
                        searchDelegate.onTavilyApiKeyChange(
                            byokState.currentTavilyApiKey,
                            byokState.searchSkillState,
                            persisted.tavilyKeyPresent,
                            latestKey,
                        )
                    }
                }
            }
        }

        fun onClearTavilyApiKey() = searchDelegate.onClearTavilyApiKey(viewModelScope, byokState.currentTavilyApiKey)

        fun onExaApiKeyChange(key: String) {
            byokState.currentExaApiKey.value = key
            if (key.isBlank()) {
                viewModelScope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "settings.search.exaKey.change",
                        "Failed to update Exa API key",
                        "",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    val persisted = persistedSettingsFlow.first()
                    val latestKey = byokState.currentExaApiKey.value
                    if (latestKey.isBlank()) {
                        searchDelegate.onExaApiKeyChange(
                            byokState.currentExaApiKey,
                            byokState.searchSkillState,
                            persisted.exaKeyPresent,
                            latestKey,
                        )
                    }
                }
            }
        }

        fun onClearExaApiKey() = searchDelegate.onClearExaApiKey(viewModelScope, byokState.currentExaApiKey)

        fun onSearchProviderChange(provider: SearchProviderUi) = searchDelegate.onSearchProviderChange(byokState.searchSkillState, provider)

        fun onUpdateShowSearchProviderSwitchAlert(show: Boolean) =
            searchDelegate.onUpdateShowSearchProviderSwitchAlert(viewModelScope, show)

        fun onSaveSearchSkillSettings(onSuccess: () -> Unit) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.skill.save",
                    "Failed to save search skill settings",
                    "Failed to save search settings",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val persisted = persistedSettingsFlow.first()
                searchDelegate.onSaveSearchSkillSettings(
                    viewModelScope,
                    buildSearchSkillEditorState(
                        persisted,
                        byokState.searchSkillState.value,
                        byokState.currentTavilyApiKey.value,
                        byokState.currentExaApiKey.value,
                    ),
                    byokState.searchSkillState,
                    byokState.currentTavilyApiKey,
                    byokState.currentExaApiKey,
                    getAuthStateUseCase().value is AuthState.Authenticated,
                    onSuccess,
                )
            }
        }

        fun onXSearchEnabledChange(enabled: Boolean) = searchDelegate.onXSearchEnabledChange(_xSearchState, enabled)

        fun onXApiKeyChange(key: String) = searchDelegate.onXApiKeyChange(_currentXApiKey, key)

        fun onClearXApiKey() = searchDelegate.onClearXApiKey(viewModelScope, _currentXApiKey)

        fun onSaveXSearchSettings(onSuccess: () -> Unit) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.search.x.save",
                    "Failed to save X search settings",
                    "Failed to save X settings",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val persisted = persistedSettingsFlow.first()
                searchDelegate.onSaveXSearchSettings(
                    viewModelScope,
                    buildXSearchEditorState(persisted),
                    _xSearchState,
                    _currentXApiKey,
                    getAuthStateUseCase().value is AuthState.Authenticated,
                    onSuccess,
                )
            }
        }

        private fun buildXSearchEditorState(persisted: SettingsData): XSearchEditorUiState =
            XSearchEditorUiState(
                enabled = _xSearchState.value.enabled ?: persisted.xSearchEnabled,
                apiKeyPresent = persisted.xApiKeyPresent,
                currentApiKey = _currentXApiKey.value,
            )

        // --- Assignments ---
        fun onSelectModelType(modelType: ModelType) {
            assignmentsDelegate.onShowAssignmentDialog(_assignmentState, true, modelType)
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.model.selection.resolve",
                    "Failed to resolve model selection",
                    "",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val selection = assignmentUseCases.resolveAssignedModelSelection(modelType) ?: return@launch
                selection.apiAsset?.let {
                    apiProvidersDelegate.onSelectApiAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, it)
                }
            }
        }

        fun onSetDefaultModel(
            modelType: ModelType,
            target: com.browntowndev.enclave.domain.model.config.DefaultModelTarget,
        ) = assignmentsDelegate.onSetDefaultModel(
            viewModelScope,
            _assignmentState,
            modelType,
            target,
        )

        fun onShowAssignmentDialog(
            show: Boolean,
            modelType: ModelType?,
        ) = assignmentsDelegate.onShowAssignmentDialog(_assignmentState, show, modelType)

        // --- Deletion Safety ---
        fun onConfirmDeletionWithReassignment(
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId? = null,
        ) = deletionHelper.onConfirmDeletionWithReassignment(
            viewModelScope,
            byokState.deletionState,
            replacementLocalConfigId,
            replacementApiConfigId,
            replacementMediaProviderId,
        )

        fun onDismissDeletionSafety() = deletionHelper.onDismissDeletionSafety(byokState.deletionState)

        // --- Navigation / Multi-State Resets ---
        fun onClearSelectedModel() {
            localModelsDelegate.onSelectLocalModelAsset(_localModelsState, null)
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, null)
        }

        fun onBackToTtsList() {
            byokState.currentApiKey.value = ""
            _ttsState.value = TtsProvidersTransientState()
        }

        fun onBackToLiveVoiceList() {
            byokState.currentApiKey.value = ""
            _liveVoiceState.value = LiveVoiceProvidersTransientState()
        }

        override fun onCleared() {
            // ENC-521: the shared BYOK holder outlives this graph-scoped
            // ViewModel only until the settings graph is popped; reset it so
            // the next settings entry starts clean, as the old graph-scoped
            // flows did.
            byokState.reset()
            super.onCleared()
        }
    }

private fun UsagePeriodUi.toDomain(): UsagePeriod =
    when (this) {
        UsagePeriodUi.LIFETIME -> UsagePeriod.LIFETIME
        UsagePeriodUi.CURRENT_MONTH -> UsagePeriod.CURRENT_MONTH
    }
