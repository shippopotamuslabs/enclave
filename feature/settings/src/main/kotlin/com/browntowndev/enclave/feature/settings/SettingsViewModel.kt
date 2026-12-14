package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.theme.ObserveThemePreferencesUseCase
import com.browntowndev.enclave.application.theme.SetThemeFamilyUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEmbeddingProgressUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.telemetry.ObserveUsageSpendSummaryUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.theme.ThemeFamily
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val STATE_SHARING_TIMEOUT_MS = 5_000L

@Suppress("TooManyFunctions", "LargeClass")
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
        private val cacDelegate: SettingsCacDelegate,
        private val assignmentsDelegate: SettingsAssignmentsDelegate,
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
    ) : ViewModel() {
        private val _sheetVisibility = MutableStateFlow(SheetVisibilityState())
        private val _memoriesState = MutableStateFlow(MemoriesTransientState())
        private val _feedbackText = MutableStateFlow("")
        private val _localModelsState = MutableStateFlow(LocalModelsTransientState())
        private val _apiState = MutableStateFlow(ApiProvidersTransientState())
        private val _searchSkillState = MutableStateFlow(SearchSkillTransientState())
        private val _ttsState = MutableStateFlow(TtsProvidersTransientState())
        private val _liveVoiceState = MutableStateFlow(LiveVoiceProvidersTransientState())
        private val _mediaState = MutableStateFlow(MediaProvidersTransientState())
        private val _assignmentState = MutableStateFlow(AssignmentDialogTransientState())
        private val _deletionState = MutableStateFlow(DeletionTransientState())
        private val _dataControlsState = MutableStateFlow(DataControlsTransientState())
        private val _xSearchState = MutableStateFlow(XSearchTransientState())
        private val _cacState = MutableStateFlow(CacTransientState())
        private val _vaultReauthSheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
        private val _usageSpendPeriod = MutableStateFlow(UsagePeriodUi.LIFETIME)
        private val _snackbarMessages = Channel<String>(Channel.BUFFERED)

        private val _currentApiKey = MutableStateFlow("")
        private val _currentTavilyApiKey = MutableStateFlow("")
        private val _currentExaApiKey = MutableStateFlow("")
        private val _currentXApiKey = MutableStateFlow("")
        private val _currentCacPassword = MutableStateFlow("")

        val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

        private val localModelUseCases = settingsUseCases.localModels
        private val assignmentUseCases = settingsUseCases.assignments
        private val memoriesUseCases = settingsUseCases.memories

        private val localModelAssetsFlow = localModelUseCases.getLocalModelAssets()
        private val utilityModelsFlow = localModelUseCases.observeActiveUtilityModels()
        private val downloadTerminalEventsFlow =
            observeDownloadWorkUseCase()
                .map { snapshot ->
                    snapshot != null && (snapshot.isTerminalSuccess || snapshot.isTerminalFailure)
                }.distinctUntilChanged()

        private val optionalPackDecisionsFlow = localModelUseCases.observeOptionalPackDecisions()
        private val failedDownloadShasFlow = localModelUseCases.observeFailedDownloadShas()

        @OptIn(ExperimentalCoroutinesApi::class)
        private val modelPackRowsFlow =
            combine(
                localModelAssetsFlow,
                utilityModelsFlow,
                downloadTerminalEventsFlow,
                optionalPackDecisionsFlow,
                failedDownloadShasFlow,
            ) { _, _, _, _, failedShas ->
                failedShas
            }.flatMapLatest { failedShas ->
                flow { emit(localModelUseCases.getModelPacksForSettings(failedShas)) }
            }
        private val memoriesFlow =
            memoriesUseCases.getAllMemoriesFlow().map { memories ->
                memories.map { StoredMemory(it.id, it.content, it.category.toUi()) }
            }

        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()

        private val cacEditorFlow =
            combine(persistedSettingsFlow, _cacState, _currentCacPassword) { persisted, transient, password ->
                cacDelegate.buildCacEditorUiState(persisted, transient, password)
            }.distinctUntilChanged()

        private val usageSpendSummaryFlow =
            _usageSpendPeriod.flatMapLatest { period ->
                observeUsageSpendSummaryUseCase(period.toDomain())
            }.distinctUntilChanged()

        private val themeFamilyFlow =
            observeThemePreferencesUseCase().map { prefs ->
                when (prefs.family) {
                    ThemeFamily.Tonal -> ThemeFamilyUi.Tonal
                    ThemeFamily.NeoBrutalist -> ThemeFamilyUi.NeoBrutalist
                }
            }.distinctUntilChanged()

        private val _themeFamily: StateFlow<ThemeFamilyUi> =
            themeFamilyFlow.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = ThemeFamilyUi.Tonal,
            )

        // Shared assembled upstream (ENC-880): the factory's heavy mapping runs once behind
        // this flow; every public state below is a cheap `copy()`/slice stitch over it, so a
        // change to a split-out slice never re-emits the primary state (StateFlow conflates
        // the stripped primary when only a split slice moved).
        private val assembledUiState: StateFlow<SettingsUiState> =
            combine(
                settingsUiStateFactory.observeUiState(
                    SettingsUiStateSources(
                        persistedSettings = persistedSettingsFlow,
                        localAssets = localModelAssetsFlow,
                        apiAssets = settingsUseCases.apiProviders.getApiModelAssets(),
                        ttsAssets = settingsUseCases.tts.getTtsProviders(),
                        liveVoiceAssets = settingsUseCases.liveVoice.getLiveVoiceProviders(),
                        mediaAssets = settingsUseCases.media.getMediaProviders(),
                        defaultModels = assignmentUseCases.getDefaultModels(),
                        authState = settingsUseCases.auth.getAuthState(),
                        entitlementState = observeEntitlementStateUseCase(),
                        sheetVisibility = _sheetVisibility,
                        memories = memoriesFlow,
                        feedbackText = _feedbackText,
                        localModelsState = _localModelsState,
                        apiState = _apiState,
                        ttsState = _ttsState,
                        liveVoiceState = _liveVoiceState,
                        mediaState = _mediaState,
                        searchSkillState = _searchSkillState,
                        assignmentsState = _assignmentState,
                        deletionState = _deletionState,
                        memoriesState = _memoriesState,
                        dataControlsState = _dataControlsState,
                        currentTavilyApiKey = _currentTavilyApiKey,
                        currentExaApiKey = _currentExaApiKey,
                        currentXApiKey = _currentXApiKey,
                        xSearchState = _xSearchState,
                        isReindexing = observeEmbeddingProgress.isReindexing,
                        reindexProgress = observeEmbeddingProgress.progress,
                        vaultReauthSheet = _vaultReauthSheet,
                        usageSpendSummary = usageSpendSummaryFlow,
                        modelPackRows = modelPackRowsFlow,
                    ),
                ),
                _themeFamily,
                _currentApiKey,
            ) { state, family, apiKey ->
                state.copy(home = state.home.copy(themeFamily = family), currentApiKey = apiKey)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        private fun <T> sliceState(
            initialValue: T,
            slice: (SettingsUiState) -> T,
        ): StateFlow<T> =
            assembledUiState
                .map(slice)
                .distinctUntilChanged()
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                    initialValue = initialValue,
                )

        /**
         * Primary state: home/core content needing one consistent snapshot (ENC-880).
         * Split slices are stripped to defaults here (no field in two states); sheet-open
         * flags for split sheets live in their slice states. Vision/OSS/TOS visibility has
         * no slice of its own, so those flags stay primary.
         */
        val uiState: StateFlow<SettingsUiState> =
            sliceState(SettingsUiState()) { state ->
                state.copy(
                    customization = CustomizationUiState(),
                    dataControls = DataControlsUiState(),
                    memories = MemoriesUiState(),
                    feedback = FeedbackUiState(),
                    usageSpend = UsageSpendSheetUiState(),
                    localModelsSheet = LocalModelsSheetUiState(),
                    localModelEditor = LocalModelEditorUiState(),
                    apiProvidersSheet = ApiProvidersSheetUiState(),
                    apiProviderEditor = ApiProviderEditorUiState(),
                    searchSkillEditor = SearchSkillEditorUiState(),
                    xSearchEditor = XSearchEditorUiState(),
                    ttsProvidersSheet = TtsProvidersSheetUiState(),
                    ttsProviderEditor = TtsProviderEditorUiState(),
                    liveVoiceProvidersSheet = LiveVoiceProvidersSheetUiState(),
                    liveVoiceProviderEditor = LiveVoiceProviderEditorUiState(),
                    mediaProvidersSheet = MediaProvidersSheetUiState(),
                    mediaProviderEditor = MediaProviderEditorUiState(),
                    assignments = ModelAssignmentsUiState(),
                    deletion = DeletionFlowUiState(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    currentApiKey = "",
                    cacEditor = CacEditorUiState(),
                    home =
                        state.home.copy(
                            isLocalModelsSheetOpen = false,
                            isApiProvidersSheetOpen = false,
                            isDataControlsSheetOpen = false,
                            isMemoriesSheetOpen = false,
                            isFeedbackSheetOpen = false,
                            isUsageSpendSheetOpen = false,
                            isTtsProvidersSheetOpen = false,
                            isLiveVoiceProvidersSheetOpen = false,
                            isMediaProvidersSheetOpen = false,
                            isSearchSkillSheetOpen = false,
                            searchSkillTabIndex = 0,
                        ),
                )
            }

        val customizationState: StateFlow<CustomizationUiState> =
            sliceState(CustomizationUiState()) { it.customization }
        val dataControlsState: StateFlow<DataControlsUiState> =
            sliceState(DataControlsUiState()) { it.dataControls }
        val memoriesState: StateFlow<MemoriesUiState> =
            sliceState(MemoriesUiState()) { it.memories }
        val feedbackState: StateFlow<FeedbackUiState> =
            sliceState(FeedbackUiState()) { it.feedback }
        val usageSpendState: StateFlow<UsageSpendSheetUiState> =
            sliceState(UsageSpendSheetUiState()) { it.usageSpend }
        val localModelsSheetState: StateFlow<LocalModelsSheetUiState> =
            sliceState(LocalModelsSheetUiState()) { it.localModelsSheet }
        val localModelEditorState: StateFlow<LocalModelEditorUiState> =
            sliceState(LocalModelEditorUiState()) { it.localModelEditor }
        val apiProvidersSheetState: StateFlow<ApiProvidersSheetUiState> =
            sliceState(ApiProvidersSheetUiState()) { it.apiProvidersSheet }
        val apiProviderEditorState: StateFlow<ApiProviderEditorUiState> =
            sliceState(ApiProviderEditorUiState()) { it.apiProviderEditor }
        val searchEditorsState: StateFlow<SearchEditorsUiState> =
            sliceState(SearchEditorsUiState()) { state ->
                SearchEditorsUiState(
                    searchSkill = state.searchSkillEditor,
                    xSearch = state.xSearchEditor,
                    tabIndex = state.home.searchSkillTabIndex,
                    isSheetOpen = state.home.isSearchSkillSheetOpen,
                )
            }
        val ttsProvidersSheetState: StateFlow<TtsProvidersSheetUiState> =
            sliceState(TtsProvidersSheetUiState()) { it.ttsProvidersSheet }
        val ttsProviderEditorState: StateFlow<TtsProviderEditorUiState> =
            sliceState(TtsProviderEditorUiState()) { it.ttsProviderEditor }
        val liveVoiceProvidersSheetState: StateFlow<LiveVoiceProvidersSheetUiState> =
            sliceState(LiveVoiceProvidersSheetUiState()) { it.liveVoiceProvidersSheet }
        val liveVoiceProviderEditorState: StateFlow<LiveVoiceProviderEditorUiState> =
            sliceState(LiveVoiceProviderEditorUiState()) { it.liveVoiceProviderEditor }
        val mediaProvidersSheetState: StateFlow<MediaProvidersSheetUiState> =
            sliceState(MediaProvidersSheetUiState()) { it.mediaProvidersSheet }
        val mediaProviderEditorState: StateFlow<MediaProviderEditorUiState> =
            sliceState(MediaProviderEditorUiState()) { it.mediaProviderEditor }
        val assignmentsState: StateFlow<ModelAssignmentsUiState> =
            sliceState(ModelAssignmentsUiState()) { it.assignments }
        val deletionState: StateFlow<DeletionFlowUiState> =
            sliceState(DeletionFlowUiState()) { it.deletion }
        val vaultReauthState: StateFlow<VaultReauthSheetState> =
            sliceState(VaultReauthSheetState.Hidden) { it.vaultReauthSheet }

        /** CAC editor (clauses 1/2/4): own URL/password keystrokes, own configure destination. */
        val cacEditorState: StateFlow<CacEditorUiState> =
            cacEditorFlow.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                initialValue = CacEditorUiState(),
            )

        /** Shared editor secret (clause 1): per-keystroke, consumed only by configure routes. */
        val currentApiKeyState: StateFlow<String> = _currentApiKey.asStateFlow()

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

        fun onShowCustomizationSheet(show: Boolean) = generalDelegate.onShowCustomizationSheet(_sheetVisibility, show)

        fun onCustomizationEnabledChange(enabled: Boolean) = generalDelegate.onCustomizationEnabledChange(viewModelScope, enabled)

        fun onPromptOptionChange(option: SystemPromptOptionUi) = generalDelegate.onPromptOptionChange(viewModelScope, option)

        fun onCustomPromptTextChange(text: String) = generalDelegate.onCustomPromptTextChange(viewModelScope, text)

        fun onSaveCustomization() = generalDelegate.onSaveCustomization(_sheetVisibility)

        fun onShowTosSheet(show: Boolean) = generalDelegate.onShowTosSheet(_sheetVisibility, show)

        fun onShowFeedbackSheet(show: Boolean) = generalDelegate.onShowFeedbackSheet(_sheetVisibility, show)

        fun onShowUsageSpendSheet(show: Boolean) = generalDelegate.onShowUsageSpendSheet(_sheetVisibility, show)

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

        fun onAutomaticErrorTrackingChange(enabled: Boolean) =
            dataControlsDelegate.onAutomaticErrorTrackingChange(viewModelScope, enabled)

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
        ) = localModelsDelegate.onDeleteLocalModelConfig(viewModelScope, _deletionState, id, onSuccess)

        fun onDeleteLocalModelAsset(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onDeleteLocalModelAsset(viewModelScope, _deletionState, id)

        fun onReDownloadLocalModel(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onReDownloadLocalModel(viewModelScope, id)

        fun onDownloadModelPack(packId: String) = localModelsDelegate.onDownloadModelPack(viewModelScope, packId)

        fun onReDownloadModelPack(packId: String) = localModelsDelegate.onReDownloadModelPack(viewModelScope, packId)

        fun onDeleteModelPack(packId: String) = localModelsDelegate.onDeleteModelPack(viewModelScope, _deletionState, packId)

        fun onClearSelectedLocalModel() {
            _localModelsState.value = _localModelsState.value.copy(selectedAsset = null, configDraft = null)
        }

        // --- API Providers (BYOK) ---
        fun onShowByokSheet(show: Boolean) = apiProvidersDelegate.onShowByokSheet(_apiState, show)

        fun onShowOpenRouterProvidersSheet(
            show: Boolean,
            modelId: String = "",
            currentApiKey: String = "",
            credentialAlias: String? = null,
            baseUrl: String? = null,
        ) {
            viewModelScope.launch {
                apiProvidersDelegate.onShowOpenRouterProvidersSheet(
                    scope = this,
                    apiState = _apiState,
                    show = show,
                    modelId = modelId,
                    currentApiKey = currentApiKey,
                    credentialAlias = credentialAlias,
                    baseUrl = baseUrl,
                    onShowSnackbar = { msg -> _snackbarMessages.trySend(msg) },
                )
            }
        }

        fun onSelectApiModelAsset(asset: ApiModelAssetUi?) =
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, _apiState, _currentApiKey, asset)

        fun onApiProviderAssetDraftChange(asset: ApiModelAssetUi) =
            apiProvidersDelegate.onApiProviderAssetDraftChange(viewModelScope, _apiState, _currentApiKey, asset)

        fun onApiModelAssetFieldChange(asset: ApiModelAssetUi) =
            apiProvidersDelegate.onApiProviderAssetDraftChange(viewModelScope, _apiState, _currentApiKey, asset)

        fun onApiModelConfigFieldChange(config: ApiModelConfigUi) = apiProvidersDelegate.onApiModelConfigFieldChange(_apiState, config)

        fun onSelectApiModelConfig(config: ApiModelConfigUi?) = apiProvidersDelegate.onSelectApiModelConfig(_apiState, config)

        fun onFetchApiModels() = apiProvidersDelegate.onFetchApiModels(viewModelScope, _apiState, _currentApiKey)

        fun onTestApiProviderConnection() =
            apiProvidersDelegate.onTestApiProviderConnection(viewModelScope, _apiState, _currentApiKey) {
                _snackbarMessages.trySend(it)
            }

        fun onSaveApiCredentials(onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit) =
            apiProvidersDelegate.onSaveApiCredentials(viewModelScope, _apiState, _currentApiKey, onSuccess) {
                _snackbarMessages.trySend(it)
            }

        fun onStartCreateApiModelAsset() = apiProvidersDelegate.onStartCreateApiModelAsset(_apiState)

        fun onShowTtsProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowTtsProvidersSheet(_ttsState, show)

        fun onShowLiveVoiceProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowLiveVoiceProvidersSheet(_liveVoiceState, show)

        fun onFetchTtsModels() = apiProvidersDelegate.onFetchTtsModels(viewModelScope, _ttsState, _currentApiKey)

        fun onFetchLiveVoiceModels() = apiProvidersDelegate.onFetchLiveVoiceModels(viewModelScope, _liveVoiceState, _currentApiKey)

        fun onStartCreateTtsProviderAsset() = apiProvidersDelegate.onStartCreateTtsProviderAsset(_ttsState)

        fun onStartCreateLiveVoiceProviderAsset() = apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(_liveVoiceState)

        fun onTtsAssetFieldChange(asset: TtsProviderAssetUi) =
            apiProvidersDelegate.onTtsAssetFieldChange(
                viewModelScope,
                _ttsState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onSaveTtsProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveTtsProvider(
                viewModelScope,
                _ttsState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onSelectTtsProviderAsset(asset: TtsProviderAssetUi?) =
            apiProvidersDelegate.onSelectTtsProviderAsset(viewModelScope, _ttsState, _currentApiKey, asset)

        fun onLiveVoiceAssetFieldChange(asset: LiveVoiceProviderAssetUi) =
            apiProvidersDelegate.onLiveVoiceAssetFieldChange(
                viewModelScope,
                _liveVoiceState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onSaveLiveVoiceProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveLiveVoiceProvider(
                viewModelScope,
                _liveVoiceState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onSelectLiveVoiceProviderAsset(asset: LiveVoiceProviderAssetUi?) =
            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(viewModelScope, _liveVoiceState, _currentApiKey, asset)

        fun onDeleteLiveVoiceProviderAsset(id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId) =
            apiProvidersDelegate.onDeleteLiveVoiceProviderAsset(viewModelScope, id, assignmentUseCases)

        fun onShowMediaProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowMediaProvidersSheet(_mediaState, show)

        fun onStartCreateMediaProviderAsset() = apiProvidersDelegate.onStartCreateMediaProviderAsset(_mediaState)

        fun onMediaAssetFieldChange(asset: MediaProviderAssetUi) =
            apiProvidersDelegate.onMediaAssetFieldChange(
                viewModelScope,
                _mediaState,
                _apiState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                asset = asset,
            )

        fun onFetchMediaModels() = apiProvidersDelegate.onFetchMediaModels(viewModelScope, _mediaState, _currentApiKey)

        fun onSelectMediaProviderAsset(asset: MediaProviderAssetUi?) =
            apiProvidersDelegate.onSelectMediaProviderAsset(viewModelScope, _mediaState, _apiState, _currentApiKey, asset)

        fun onSaveMediaProvider(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveMediaProvider(
                viewModelScope,
                _mediaState,
                _currentApiKey,
                assignmentsUseCases = assignmentUseCases,
                onSuccess = onSuccess,
            )

        fun onDeleteApiModelAsset(
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteApiModelAsset(viewModelScope, _deletionState, id, onSuccess)

        fun onDeleteApiModelConfig(
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) = apiProvidersDelegate.onDeleteApiModelConfig(viewModelScope, _deletionState, id, onSuccess)

        fun onDeleteTtsProviderAsset(id: TtsProviderId) = apiProvidersDelegate.onDeleteTtsProviderAsset(viewModelScope, id)

        fun onDeleteMediaProviderAsset(id: MediaProviderId) = apiProvidersDelegate.onDeleteMediaProviderAsset(viewModelScope, id)

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(_apiState, _currentApiKey, key)
        }

        fun onSaveApiModelConfig(onSuccess: () -> Unit) =
            apiProvidersDelegate.onSaveApiModelConfig(viewModelScope, _apiState, onSuccess)

        fun onSelectReusableApiCredential(credentialAlias: String?) {
            val provider =
                _apiState.value.assetDraft
                    ?.provider
                    ?.toDomain() ?: return
            val reusableCredential = findReusableCredential(provider, credentialAlias)
            _currentApiKey.value = ""
            _apiState.value =
                _apiState.value.copy(
                    selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                    selectedReusableApiCredentialName = reusableCredential?.displayName,
                    connectionTestStatus = ApiConnectionTestStatus.IDLE,
                )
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
            val reusableCredential = findReusableCredential(provider, credentialAlias)
            _currentApiKey.value = ""
            _liveVoiceState.value =
                _liveVoiceState.value.copy(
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

        fun onSelectReusableTtsApiCredential(credentialAlias: String?) {
            val provider =
                _ttsState.value.assetDraft
                    ?.provider
                    ?.toDomain()
                    ?: _ttsState.value.selectedAsset
                        ?.provider
                        ?.toDomain()
                    ?: return
            val reusableCredential = findReusableCredential(provider, credentialAlias)
            _currentApiKey.value = ""
            _apiState.value =
                _apiState.value.copy(
                    discoveredApiModels = emptyList(),
                    discoveredApiModelScope = null,
                    isDiscoveringApiModels = false,
                    modelSearchQuery = "",
                    modelProviderFilters = emptySet(),
                    modelSortOption = ModelSortOption.A_TO_Z,
                )
            _ttsState.value =
                _ttsState.value.copy(
                    selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                    selectedReusableApiCredentialName = reusableCredential?.displayName,
                )
        }

        fun onSelectReusableMediaApiCredential(credentialAlias: String?) {
            val draft = _mediaState.value.assetDraft ?: return
            val reusableCredential =
                findReusableCredential(
                    provider = draft.provider.toDomain(),
                    credentialAlias = credentialAlias,
                    excludeMediaProviderId = draft.id.takeIf { it.isNotEmpty() }?.let { MediaProviderId(it) },
                )
            _currentApiKey.value = ""
            _mediaState.value =
                _mediaState.value.copy(
                    selectedReusableApiCredentialAlias = reusableCredential?.credentialAlias,
                    selectedReusableApiCredentialName = reusableCredential?.displayName,
                    discoveredApiModels = emptyList(),
                    discoveredApiModelScope = null,
                    isDiscoveringApiModels = false,
                    modelSearchQuery = "",
                    modelProviderFilters = emptySet(),
                    modelSortOption = ModelSortOption.A_TO_Z,
                )
            if (reusableCredential != null) {
                onFetchMediaModels()
            }
        }

        private fun findReusableCredential(
            provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
            credentialAlias: String?,
            excludeApiCredentialsId: com.browntowndev.enclave.domain.model.config.ApiCredentialsId? = null,
            excludeMediaProviderId: com.browntowndev.enclave.domain.model.config.MediaProviderId? = null,
            excludeTtsProviderId: com.browntowndev.enclave.domain.model.config.TtsProviderId? = null,
            excludeLiveVoiceProviderId: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId? = null,
        ): ReusableApiCredentialUi? {
            if (credentialAlias.isNullOrBlank()) return null
            return reusableCredentialsForProvider(
                provider = provider.toAssignmentUi(),
                apiAssets = apiProvidersSheetState.value.assets,
                mediaAssets = mediaProvidersSheetState.value.assets,
                ttsAssets = ttsProvidersSheetState.value.assets,
                liveVoiceAssets = liveVoiceProvidersSheetState.value.assets,
                excludeApiCredentialsId = excludeApiCredentialsId?.value,
                excludeMediaProviderId = excludeMediaProviderId?.value,
                excludeTtsProviderId = excludeTtsProviderId?.value,
                excludeLiveVoiceProviderId = excludeLiveVoiceProviderId?.value,
            ).find { it.credentialAlias == credentialAlias }
        }

        fun onUpdateModelSearchQuery(query: String) {
            _apiState.value = _apiState.value.copy(modelSearchQuery = query)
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

        fun onToggleModelProviderFilter(provider: String) {
            val filters = _apiState.value.modelProviderFilters
            _apiState.value =
                _apiState.value.copy(
                    modelProviderFilters = if (filters.contains(provider)) filters - provider else filters + provider,
                )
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

        fun onClearModelProviderFilters() {
            _apiState.value = _apiState.value.copy(modelProviderFilters = emptySet())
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

        fun onUpdateModelSortOption(option: ModelSortOption) {
            _apiState.value = _apiState.value.copy(modelSortOption = option)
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

        fun onAddCustomHeader() {
            val draft = _apiState.value.presetDraft ?: return
            _apiState.value = _apiState.value.copy(presetDraft = draft.copy(customHeaders = draft.customHeaders + CustomHeaderUi()))
        }

        fun onDeleteCustomHeader(index: Int) {
            val draft = _apiState.value.presetDraft ?: return
            _apiState.value =
                _apiState.value.copy(
                    presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { removeAt(index) }),
                )
        }

        fun onCustomHeaderChange(
            index: Int,
            header: CustomHeaderUi,
        ) {
            val draft = _apiState.value.presetDraft ?: return
            _apiState.value =
                _apiState.value.copy(
                    presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { this[index] = header }),
                )
        }

        fun onCleanupCustomHeaders() {
            val draft = _apiState.value.presetDraft ?: return
            _apiState.value =
                _apiState.value.copy(
                    presetDraft = draft.copy(customHeaders = draft.customHeaders.filter { it.key.isNotBlank() && it.value.isNotBlank() }),
                )
        }

        fun onBackToMediaList() {
            _currentApiKey.value = ""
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

        fun onSearchEnabledChange(enabled: Boolean) = searchDelegate.onSearchEnabledChange(_searchSkillState, enabled)

        fun onTavilyApiKeyChange(key: String) =
            searchDelegate.onTavilyApiKeyChange(
                _currentTavilyApiKey,
                _searchSkillState,
                searchEditorsState.value.searchSkill.tavilyKeyPresent,
                key,
            )

        fun onClearTavilyApiKey() = searchDelegate.onClearTavilyApiKey(viewModelScope, _currentTavilyApiKey)

        fun onExaApiKeyChange(key: String) =
            searchDelegate.onExaApiKeyChange(_currentExaApiKey, _searchSkillState, searchEditorsState.value.searchSkill.exaKeyPresent, key)

        fun onClearExaApiKey() = searchDelegate.onClearExaApiKey(viewModelScope, _currentExaApiKey)

        fun onSearchProviderChange(provider: SearchProviderUi) = searchDelegate.onSearchProviderChange(_searchSkillState, provider)

        fun onUpdateShowSearchProviderSwitchAlert(show: Boolean) =
            searchDelegate.onUpdateShowSearchProviderSwitchAlert(viewModelScope, show)

        fun onSaveSearchSkillSettings(onSuccess: () -> Unit) =
            searchDelegate.onSaveSearchSkillSettings(
                viewModelScope,
                searchEditorsState.value.searchSkill,
                _searchSkillState,
                _currentTavilyApiKey,
                _currentExaApiKey,
                onSuccess,
            )

        fun onXSearchEnabledChange(enabled: Boolean) = searchDelegate.onXSearchEnabledChange(_xSearchState, enabled)

        fun onXApiKeyChange(key: String) = searchDelegate.onXApiKeyChange(_currentXApiKey, key)

        fun onClearXApiKey() = searchDelegate.onClearXApiKey(viewModelScope, _currentXApiKey)

        fun onSaveXSearchSettings(onSuccess: () -> Unit) =
            searchDelegate.onSaveXSearchSettings(
                viewModelScope,
                searchEditorsState.value.xSearch,
                _xSearchState,
                _currentXApiKey,
                onSuccess,
            )

        // --- CAC Remote Coding (ENC-381) ---
        fun onCacUrlChange(url: String) = cacDelegate.onCacUrlChange(_cacState, _currentCacPassword, cacEditorState.value, url)

        fun onCacPasswordChange(password: String) =
            cacDelegate.onCacPasswordChange(_cacState, _currentCacPassword, cacEditorState.value, password)

        fun onCacDefaultEnvironmentChange(environment: String) = cacDelegate.onCacDefaultEnvironmentChange(_cacState, environment)

        fun onCacProjectChange(project: String) = cacDelegate.onCacProjectChange(_cacState, project)

        fun onCacConnectionTestStarted() = cacDelegate.onCacConnectionTestStarted(_cacState)

        fun onCacConnectionTestSucceeded(
            environments: List<String>,
            diagnostic: CacConnectionDiagnostic? = null,
        ) = cacDelegate.onCacConnectionTestSucceeded(
            _cacState,
            _currentCacPassword,
            cacEditorState.value,
            environments,
            diagnostic,
        )

        fun onCacConnectionTestFailed(diagnostic: CacConnectionDiagnostic? = null) =
            cacDelegate.onCacConnectionTestFailed(_cacState, diagnostic)

        fun onTestCacConnection() =
            cacDelegate.onCacTestConnection(
                viewModelScope,
                _cacState,
                _currentCacPassword,
                cacEditorState.value,
            ) { message -> _snackbarMessages.trySend(message) }

        fun onSaveCacSettings(onSuccess: () -> Unit) =
            cacDelegate.onSaveCacSettings(viewModelScope, cacEditorState.value, _currentCacPassword, onSuccess)

        fun onClearCacMcpPassword() = cacDelegate.onClearCacMcpPassword(viewModelScope, _cacState, _currentCacPassword)

        fun onRemoveCacSettings(onSuccess: () -> Unit) =
            cacDelegate.onRemoveCacSettings(viewModelScope, _cacState, _currentCacPassword, onSuccess)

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
                selection.apiAsset?.let { apiProvidersDelegate.onSelectApiAsset(viewModelScope, _apiState, _currentApiKey, it) }
            }
        }

        fun onSetDefaultModel(
            modelType: ModelType,
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId? = null,
            mediaProviderId: MediaProviderId? = null,
            liveVoiceProviderId: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId? = null,
        ) = assignmentsDelegate.onSetDefaultModel(
            viewModelScope,
            _assignmentState,
            modelType,
            localConfigId,
            apiConfigId,
            ttsProviderId,
            mediaProviderId,
            liveVoiceProviderId,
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
            _deletionState,
            replacementLocalConfigId,
            replacementApiConfigId,
            replacementMediaProviderId,
        )

        fun onDismissDeletionSafety() = deletionHelper.onDismissDeletionSafety(_deletionState)

        // --- Navigation / Multi-State Resets ---
        fun onClearSelectedModel() {
            localModelsDelegate.onSelectLocalModelAsset(_localModelsState, null)
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, _apiState, _currentApiKey, null)
        }

        fun onBackToByokList() {
            _currentApiKey.value = ""
            _currentTavilyApiKey.value = ""
            _currentExaApiKey.value = ""
            _searchSkillState.value = SearchSkillTransientState()
        }

        fun onBackToTtsList() {
            _currentApiKey.value = ""
            _ttsState.value = TtsProvidersTransientState()
        }

        fun onBackToLiveVoiceList() {
            _currentApiKey.value = ""
            _liveVoiceState.value = LiveVoiceProvidersTransientState()
        }
    }

private fun UsagePeriodUi.toDomain(): UsagePeriod =
    when (this) {
        UsagePeriodUi.LIFETIME -> UsagePeriod.LIFETIME
        UsagePeriodUi.CURRENT_MONTH -> UsagePeriod.CURRENT_MONTH
    }
