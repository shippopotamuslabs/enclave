package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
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
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STATE_SHARING_TIMEOUT_MS = 5_000L

// ENC-943 (TooManyFunctions, 97 functions): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LargeClass, 390 lines): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LongParameterList, 24 params): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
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
        private val observeEnabledModelsUseCase: ObserveEnabledModelsUseCase,
        private val setModelEnabledUseCase: SetModelEnabledUseCase,
        private val byokState: ByokConfigureStateHolder,
        private val ttsHolder: TtsConfigureStateHolder,
        private val liveVoiceHolder: LiveVoiceConfigureStateHolder,
        private val mediaHolder: MediaConfigureStateHolder,
        private val localModelHolder: LocalModelConfigureStateHolder,
        private val assignmentHolder: AssignmentStateHolder,
    ) : ViewModel() {
        private val _sheetVisibility = MutableStateFlow(SheetVisibilityState())
        private val _memoriesState = MutableStateFlow(MemoriesTransientState())
        private val _feedbackText = MutableStateFlow("")
        private val _enabledModelsTransient = MutableStateFlow(EnabledModelsTransientState())
        private val _dataControlsState = MutableStateFlow(DataControlsTransientState())
        private val _xSearchState = MutableStateFlow(XSearchTransientState())
        private val _vaultReauthSheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
        private val _usageSpendPeriod = MutableStateFlow(UsagePeriodUi.LIFETIME)
        private val _providedUsageOpenRequests = MutableStateFlow(0)

        private val _currentXApiKey = MutableStateFlow("")

        val snackbarMessages: Flow<String> = byokState.snackbarMessages

        private val localModelUseCases = settingsUseCases.localModels
        private val assignmentUseCases = settingsUseCases.assignments
        private val memoriesUseCases = settingsUseCases.memories
        private val getAuthStateUseCase = settingsUseCases.auth.getAuthState

        private val localModelAssetsFlow = localModelUseCases.getLocalModelAssets()

        private val modelPackRowsFlow = localModelPackRowsFlow(localModelUseCases, observeDownloadWorkUseCase)

        private val localModelPresenceFlow = localModelPresenceFlow(localModelUseCases, observeDownloadWorkUseCase)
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
                        localModelsState = localModelHolder.localModelsState,
                        apiState = byokState.apiState,
                        ttsState = ttsHolder.ttsState,
                        liveVoiceState = liveVoiceHolder.liveVoiceState,
                        mediaState = mediaHolder.mediaState,
                        searchSkillState = byokState.searchSkillState,
                        assignmentsState = assignmentHolder.assignmentsState,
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
                        enabledModelsState = observeEnabledModelsUseCase(),
                        enabledModelsTransient = _enabledModelsTransient,
                    ),
                ),
                byokState.currentApiKey,
            ) { state, apiKey ->
                state.copy(currentApiKey = apiKey)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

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
            dataControlsDelegate.onConfirmDeleteAllChats(viewModelScope, _dataControlsState) { byokState.snackbarChannel.trySend(it) }

        fun onConfirmDeleteAllMedia() =
            dataControlsDelegate.onConfirmDeleteAllMedia(viewModelScope, _dataControlsState) { byokState.snackbarChannel.trySend(it) }

        fun onConfirmDeleteAllMemories() =
            dataControlsDelegate.onConfirmDeleteAllMemories(viewModelScope, _dataControlsState) { byokState.snackbarChannel.trySend(it) }

        fun onConfirmDeleteAllArtifacts() =
            dataControlsDelegate.onConfirmDeleteAllArtifacts(viewModelScope, _dataControlsState) { byokState.snackbarChannel.trySend(it) }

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
        fun onShowModelConfigSheet(show: Boolean) =
            localModelsDelegate.onShowModelConfigSheet(localModelHolder.localModelsState, show)

        fun onSelectLocalModelAsset(asset: LocalModelAssetUi?) =
            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, asset)

        fun onSelectLocalModelConfig(config: LocalModelConfigUi?) =
            localModelsDelegate.onSelectLocalModelConfig(localModelHolder.localModelsState, config)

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
            { byokState.snackbarChannel.trySend(it) },
            onSuccess,
        )

        fun onStartCreateApiModelAsset() = apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)

        fun onShowTtsProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowTtsProvidersSheet(ttsHolder.ttsState, show)

        fun onShowLiveVoiceProvidersSheet(show: Boolean) =
            apiProvidersDelegate.onShowLiveVoiceProvidersSheet(liveVoiceHolder.liveVoiceState, show)

        fun onStartCreateTtsProviderAsset() = apiProvidersDelegate.onStartCreateTtsProviderAsset(ttsHolder.ttsState)

        fun onStartCreateLiveVoiceProviderAsset() =
            apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(liveVoiceHolder.liveVoiceState)

        fun onSelectTtsProviderAsset(asset: TtsProviderAssetUi?) =
            apiProvidersDelegate.onSelectTtsProviderAsset(viewModelScope, ttsHolder.ttsState, byokState.currentApiKey, asset)

        fun onSelectLiveVoiceProviderAsset(asset: LiveVoiceProviderAssetUi?) =
            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(
                viewModelScope,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                asset,
            )

        fun onDeleteLiveVoiceProviderAsset(id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId) =
            apiProvidersDelegate.onDeleteLiveVoiceProviderAsset(viewModelScope, id, assignmentUseCases)

        fun onShowMediaProvidersSheet(show: Boolean) =
            apiProvidersDelegate.onShowMediaProvidersSheet(mediaHolder.mediaState, show)

        fun onStartCreateMediaProviderAsset() =
            apiProvidersDelegate.onStartCreateMediaProviderAsset(mediaHolder.mediaState)

        fun onSelectMediaProviderAsset(asset: MediaProviderAssetUi?) =
            apiProvidersDelegate.onSelectMediaProviderAsset(
                viewModelScope,
                mediaHolder.mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                asset,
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

        // --- Search ---
        fun onShowSearchSkillSheet(show: Boolean) = generalDelegate.onShowSearchSkillSheet(_sheetVisibility, show)

        fun onSearchSkillTabChange(index: Int) = generalDelegate.onSearchSkillTabChange(_sheetVisibility, index)

        fun onSearchEnabledChange(enabled: Boolean) = searchDelegate.onSearchEnabledChange(byokState.searchSkillState, enabled)

        fun onTavilyApiKeyChange(key: String) =
            searchDelegate.onTavilyApiKeyChange(
                viewModelScope,
                byokState.currentTavilyApiKey,
                byokState.searchSkillState,
                persistedSettingsFlow,
                key,
            )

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
            assignmentsDelegate.onShowAssignmentDialog(assignmentHolder.assignmentsState, true, modelType)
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
            assignmentHolder.assignmentsState,
            modelType,
            target,
        )

        // --- Enabled Models (ENC-644) ---

        fun onModelConfigurationTabChange(tab: ModelConfigurationTabUi) {
            _enabledModelsTransient.value =
                _enabledModelsTransient.value.copy(tab = tab, blockedMessage = null)
        }

        fun onEnabledModelsSearchQueryChange(query: String) {
            _enabledModelsTransient.value =
                _enabledModelsTransient.value.copy(searchQuery = query, blockedMessage = null)
        }

        fun onEnabledModelsLabChange(lab: String?) {
            _enabledModelsTransient.value =
                _enabledModelsTransient.value.copy(selectedLab = lab, blockedMessage = null)
        }

        fun onEnabledModelsSortChange(sort: EnabledModelsSortUi) {
            _enabledModelsTransient.value =
                _enabledModelsTransient.value.copy(sort = sort, blockedMessage = null)
        }

        /**
         * Toggles one catalog model through the allowlist use case (ENC-664).
         * The current catalog ids seed an unseeded store as the baseline, so
         * the first toggle never wipes other models. A disable blocked by an
         * active slot assignment surfaces as [EnabledModelsTransientState.blockedMessage].
         */
        fun onToggleEnabledModel(
            modelId: String,
            enabled: Boolean,
        ) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.toggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val outcome =
                    setModelEnabledUseCase(
                        modelId = modelId,
                        enabled = enabled,
                        baselineModelIds =
                            com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog.models
                                .map { it.modelId }
                                .toSet(),
                    )
                _enabledModelsTransient.value =
                    when (outcome) {
                        is com.browntowndev.enclave.domain.model.config
                        .SetEnabledModelOutcome.BlockedByActiveAssignments ->
                            _enabledModelsTransient.value.copy(
                                blockedMessage =
                                    "Reassign this model from " +
                                        "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                        "first, then disable it.",
                            )
                        com.browntowndev.enclave.domain.model.config
                        .SetEnabledModelOutcome.InvalidModelId ->
                            _enabledModelsTransient.value.copy(
                                blockedMessage = "Could not update this model.",
                            )
                        com.browntowndev.enclave.domain.model.config
                        .SetEnabledModelOutcome.Updated ->
                            _enabledModelsTransient.value.copy(blockedMessage = null)
                    }
            }
        }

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
            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, null)
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, null)
        }

        override fun onCleared() {
            // ENC-521: the shared BYOK, TTS, Live Voice, Media,
            // Local Model, and Assignment holders outlive this
            // graph-scoped ViewModel only until the settings graph is
            // popped; reset them so the next settings entry starts
            // clean, as the old graph-scoped flows did.
            byokState.reset()
            ttsHolder.reset()
            liveVoiceHolder.reset()
            mediaHolder.reset()
            localModelHolder.reset()
            assignmentHolder.reset()
            super.onCleared()
        }
    }

private fun UsagePeriodUi.toDomain(): UsagePeriod =
    when (this) {
        UsagePeriodUi.LIFETIME -> UsagePeriod.LIFETIME
        UsagePeriodUi.CURRENT_MONTH -> UsagePeriod.CURRENT_MONTH
    }
