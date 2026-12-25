package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.resolveSelectedReusableCredential
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import javax.inject.Inject

private data class DiscoveryForArgs(
    val discovered: List<DiscoveredApiModel>,
    val query: String,
    val providerFilters: Set<String>,
    val sortOption: ModelSortOption,
    val isLoading: Boolean,
    val isTruncated: Boolean,
    val requireChatCapability: Boolean = false,
)

internal data class SettingsUiStateCreateArgs(
    val persistedSettings: SettingsData,
    val localAssets: List<LocalModelAsset>,
    val apiAssets: List<ApiModelAsset>,
    val ttsAssets: List<TtsProviderAsset>,
    val liveVoiceAssets: List<LiveVoiceProviderAsset> = emptyList(),
    val mediaAssets: List<MediaProviderAsset>,
    val defaultModels: List<DefaultModelAssignment>,
    val authState: AuthState,
    val entitlementState: EntitlementState = EntitlementState.SignedOut,
    val sheetVisibility: SheetVisibilityState,
    val memories: List<StoredMemory>,
    val feedbackText: String,
    val localModelsState: LocalModelsTransientState,
    val apiState: ApiProvidersTransientState,
    val ttsState: TtsProvidersTransientState,
    val liveVoiceState: LiveVoiceProvidersTransientState = LiveVoiceProvidersTransientState(),
    val mediaState: MediaProvidersTransientState,
    val searchSkillState: SearchSkillTransientState,
    val assignmentsState: AssignmentDialogTransientState,
    val deletionState: DeletionTransientState,
    val memoriesState: MemoriesTransientState,
    val dataControlsState: DataControlsTransientState,
    val currentTavilyApiKey: String,
    val currentExaApiKey: String,
    val currentXApiKey: String,
    val xSearchState: XSearchTransientState,
    val vaultReauthSheet: VaultReauthSheetState,
    val usageSpendSummary: UsageSpendSummary,
    val modelPackRows: List<ModelPackSettingsRow> = emptyList(),
    val syncIndexingStatus: SyncIndexingStatus = SyncIndexingStatus.Idle,
    val localModelPresence: Map<com.browntowndev.enclave.domain.model.config.LocalModelId, LocalModelPresenceRow> = emptyMap(),
    val providedMonthlyUsageResult: com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult? = null,
    val enabledModelsState: EnabledModelsState =
        EnabledModelsState(),
    val enabledModelsTransient: EnabledModelsTransientState = EnabledModelsTransientState(),
    val providedRoster: List<com.browntowndev.enclave.domain.model.config.ProvidedRosterModel> =
        emptyList(),
    val providedDefaultEnabledIds: Set<String> = emptySet(),
    val providedCatalogState: ProvidedCatalogLoadState =
        ProvidedCatalogLoadState.Loaded(providedRoster),
    val byokEnabledModelsState: ByokEnabledModelsState = ByokEnabledModelsState(),
    val localEnabledModelsState: LocalEnabledModelsState = LocalEnabledModelsState(),
)

// ENC-943 (LargeClass, 582 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
@Suppress("LargeClass")
class SettingsUiStateAssembler
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val localModelAssetUiMapper: LocalModelAssetUiMapper,
        private val apiModelAssetUiMapper: ApiModelAssetUiMapper,
        private val ttsProviderAssetUiMapper: TtsProviderAssetUiMapper,
        private val liveVoiceProviderAssetUiMapper: LiveVoiceProviderAssetUiMapper,
        private val mediaProviderAssetUiMapper: MediaProviderAssetUiMapper,
        private val apiDiscoveryUiFilter: ApiDiscoveryUiFilter,
        private val applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
        private val usageSpendUiMapper: UsageSpendUiMapper,
        private val modelPackUiMapper: ModelPackUiMapper,
    ) {
        // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
        @Suppress("LongParameterList")
        constructor(
            localModelAssetUiMapper: LocalModelAssetUiMapper,
            apiModelAssetUiMapper: ApiModelAssetUiMapper,
            ttsProviderAssetUiMapper: TtsProviderAssetUiMapper,
            mediaProviderAssetUiMapper: MediaProviderAssetUiMapper,
            apiDiscoveryUiFilter: ApiDiscoveryUiFilter,
            applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
            usageSpendUiMapper: UsageSpendUiMapper,
            modelPackUiMapper: ModelPackUiMapper,
        ) : this(
            localModelAssetUiMapper = localModelAssetUiMapper,
            apiModelAssetUiMapper = apiModelAssetUiMapper,
            ttsProviderAssetUiMapper = ttsProviderAssetUiMapper,
            liveVoiceProviderAssetUiMapper = LiveVoiceProviderAssetUiMapper(),
            mediaProviderAssetUiMapper = mediaProviderAssetUiMapper,
            apiDiscoveryUiFilter = apiDiscoveryUiFilter,
            applyApiModelMetadataDefaultsUseCase = applyApiModelMetadataDefaultsUseCase,
            usageSpendUiMapper = usageSpendUiMapper,
            modelPackUiMapper = modelPackUiMapper,
        )

        // ENC-943 (LongMethod, 433 lines): settings UI-state assembly is one cohesive mapping over all settings domains; grouping rejected: extracting would fragment the declarative reading order.
        @Suppress("LongMethod")
        internal fun create(args: SettingsUiStateCreateArgs): SettingsUiState {
            val persistedSettings = args.persistedSettings
            val localAssets = args.localAssets
            val apiAssets = args.apiAssets
            val ttsAssets = args.ttsAssets
            val liveVoiceAssets = args.liveVoiceAssets
            val mediaAssets = args.mediaAssets
            val defaultModels = args.defaultModels
            val authState = args.authState
            val entitlementState = args.entitlementState
            val sheetVisibility = args.sheetVisibility
            val memories = args.memories
            val feedbackText = args.feedbackText
            val localModelsState = args.localModelsState
            val apiState = args.apiState
            val ttsState = args.ttsState
            val liveVoiceState = args.liveVoiceState
            val mediaState = args.mediaState
            val searchSkillState = args.searchSkillState
            val assignmentsState = args.assignmentsState
            val deletionState = args.deletionState
            val memoriesState = args.memoriesState
            val dataControlsState = args.dataControlsState
            val currentTavilyApiKey = args.currentTavilyApiKey
            val currentExaApiKey = args.currentExaApiKey
            val currentXApiKey = args.currentXApiKey
            val xSearchState = args.xSearchState
            val vaultReauthSheet = args.vaultReauthSheet
            val usageSpendSummary = args.usageSpendSummary
            val modelPackRows = args.modelPackRows
            val syncIndexingStatus = args.syncIndexingStatus
            val localModelPresence = args.localModelPresence
            val providedMonthlyUsageResult = args.providedMonthlyUsageResult
            val accountPresence =
                deriveAccountPresence(
                    authenticated =
                        when (authState) {
                            is AuthState.Authenticated -> true
                            AuthState.Unauthenticated -> false
                            else -> null
                        },
                    choice = persistedSettings.accountPresenceChoice,
                )
            val isNoAccount = accountPresence == AccountPresence.NoAccount

            val resolvedPackRows = modelPackRows
            val sd15CpuFallbackActive = resolvedPackRows.any { it.sd15CpuFallbackActive }
            val localModels =
                localModelsExcludingPackUtilities(localAssets, resolvedPackRows)
                    .map(localModelAssetUiMapper::map)
                    .map { asset -> asset.withSd15DeviceAwareLabels(sd15CpuFallbackActive) }
                    .map { asset -> asset.withLocalModelPresence(localModelPresence) }
            val refreshedSelectedLocalAsset =
                refreshedSelectedLocalAsset(localModelsState.selectedAsset, localModels)

            val apiModels = if (isNoAccount) emptyList() else apiAssets.map(apiModelAssetUiMapper::map)
            val refreshedSelectedApiAsset =
                refreshedSelectedApiAsset(apiState.selectedAsset, apiModels)

            val defaultTtsProviderId = defaultModels.find { it.modelType == ModelType.TTS }?.ttsProviderId
            val ttsModels =
                if (isNoAccount) {
                    emptyList()
                } else {
                    ttsAssets.map { asset ->
                        ttsProviderAssetUiMapper.map(asset, isDefault = asset.id == defaultTtsProviderId)
                    }
                }
            val refreshedSelectedTtsAsset =
                refreshedSelectedById(ttsState.selectedAsset, ttsModels) { it.id }

            val defaultLiveVoiceProviderId = defaultModels.find { it.modelType == ModelType.LIVE_VOICE }?.liveVoiceProviderId
            val liveVoiceModels =
                if (isNoAccount) {
                    emptyList()
                } else {
                    liveVoiceAssets.map { asset ->
                        liveVoiceProviderAssetUiMapper.map(asset, isDefault = asset.id == defaultLiveVoiceProviderId)
                    }
                }
            val refreshedSelectedLiveVoiceAsset =
                refreshedSelectedById(liveVoiceState.selectedAsset, liveVoiceModels) { it.id }

            val defaultMediaProviderIds = defaultMediaProviderIds(defaultModels)

            val mediaModels =
                if (isNoAccount) {
                    emptyList()
                } else {
                    mediaAssets.map { asset ->
                        mediaProviderAssetUiMapper.map(
                            asset,
                            isDefault = isDefaultMedia(asset, defaultMediaProviderIds),
                        )
                    }
                }
            val refreshedSelectedMediaAsset =
                refreshedSelectedById(mediaState.selectedAsset, mediaModels) { it.id }

            val activeApiAsset = apiState.assetDraft ?: refreshedSelectedApiAsset
            val activePresetDraft = apiState.presetDraft
            val parameterSupport =
                parameterSupportFor(activeApiAsset, activePresetDraft)
            val selectedReusableCredential =
                resolveSelectedReusableCredential(
                    alias = apiState.selectedReusableApiCredentialAlias,
                    displayNameFallback = apiState.selectedReusableApiCredentialName,
                    apiModels = apiModels,
                    mediaModels = mediaModels,
                    ttsModels = ttsModels,
                )

            val selectedTtsReusableCredential =
                resolveSelectedReusableCredential(
                    alias = ttsState.selectedReusableApiCredentialAlias,
                    displayNameFallback = ttsState.selectedReusableApiCredentialName,
                    apiModels = apiModels,
                    mediaModels = mediaModels,
                    ttsModels = ttsModels,
                )

            val selectedLiveVoiceReusableCredential =
                resolveSelectedReusableCredential(
                    alias = liveVoiceState.selectedReusableApiCredentialAlias,
                    displayNameFallback = liveVoiceState.selectedReusableApiCredentialName,
                    apiModels = apiModels,
                    mediaModels = mediaModels,
                    ttsModels = ttsModels,
                )

            val selectedMediaReusableCredential =
                resolveSelectedReusableCredential(
                    alias = mediaState.selectedReusableApiCredentialAlias,
                    displayNameFallback = mediaState.selectedReusableApiCredentialName,
                    apiModels = apiModels,
                    mediaModels = mediaModels,
                    ttsModels = ttsModels,
                )

            val selectedDiscoveredModel =
                apiState.discoveredApiModels.find { it.id == activePresetDraft?.modelId }
            val normalizedPresetDraft =
                normalizedPresetDraft(apiState.presetDraft, activeApiAsset, selectedDiscoveredModel)

            val apiDiscovery =
                discoveryFor(
                    discoveryForArgs =
                        DiscoveryForArgs(
                            discovered = apiState.discoveredApiModels,
                            query = apiState.modelSearchQuery,
                            providerFilters = apiState.modelProviderFilters,
                            sortOption = apiState.modelSortOption,
                            isLoading = apiState.isDiscoveringApiModels,
                            isTruncated = apiState.isDiscoveryTruncated,
                            requireChatCapability = true,
                        ),
                )

            val ttsDiscovery =
                discoveryFor(
                    discoveryForArgs =
                        DiscoveryForArgs(
                            discovered = ttsState.discoveredApiModels,
                            query = ttsState.modelSearchQuery,
                            providerFilters = ttsState.modelProviderFilters,
                            sortOption = ttsState.modelSortOption,
                            isLoading = ttsState.isDiscoveringApiModels,
                            isTruncated = ttsState.isDiscoveryTruncated,
                        ),
                )

            val liveVoiceDiscovery =
                discoveryFor(
                    discoveryForArgs =
                        DiscoveryForArgs(
                            discovered = liveVoiceState.discoveredApiModels,
                            query = liveVoiceState.modelSearchQuery,
                            providerFilters = liveVoiceState.modelProviderFilters,
                            sortOption = liveVoiceState.modelSortOption,
                            isLoading = liveVoiceState.isDiscoveringApiModels,
                            isTruncated = liveVoiceState.isDiscoveryTruncated,
                        ),
                )

            val mediaDiscovery =
                discoveryFor(
                    discoveryForArgs =
                        DiscoveryForArgs(
                            discovered = mediaState.discoveredApiModels,
                            query = mediaState.modelSearchQuery,
                            providerFilters = mediaState.modelProviderFilters,
                            sortOption = mediaState.modelSortOption,
                            isLoading = mediaState.isDiscoveringApiModels,
                            isTruncated = mediaState.isDiscoveryTruncated,
                        ),
                )

            val providedAssetsForEditingSlot =
                providedAssetsForEditingSlot(
                    assignmentsState,
                    authState,
                    args.enabledModelsState,
                    catalog = args.providedRoster,
                    defaultEnabledIds = args.providedDefaultEnabledIds,
                )
            val selectedProvidedModelIdForEditingSlot =
                selectedProvidedModelIdForEditingSlot(
                    assignmentsState = assignmentsState,
                    defaultModels = defaultModels,
                    providedAssets = providedAssetsForEditingSlot,
                )
            val assignmentRows =
                buildVisibleAssignments(
                    defaultModels = defaultModels,
                    localModels = localModels,
                    apiModels = apiModels,
                    providedRoster = if (isNoAccount) emptyList() else args.providedRoster,
                ).map { row -> row.withSd15DeviceAwareLabels(sd15CpuFallbackActive) }

            return SettingsUiState(
                home =
                    SettingsHomeUiState(
                        theme = persistedSettings.theme.toUi(),
                        hapticResponse = persistedSettings.hapticResponse,
                        backgroundInferenceEnabled = persistedSettings.backgroundInferenceEnabled,
                        transcriptionMode =
                            if (isNoAccount) {
                                TranscriptionModeUi.LOCAL
                            } else {
                                persistedSettings.transcriptionMode.toUi()
                            },
                        dictationStyle = persistedSettings.dictationStyle.toUi(),
                        auth = authState.toUi(),
                        accountPresence = accountPresence.toUi(),
                        subscription = entitlementState.toSubscriptionUiState(),
                        isLocalModelsSheetOpen = localModelsState.isSheetOpen,
                        isApiProvidersSheetOpen = !isNoAccount && apiState.isSheetOpen,
                        isDataControlsSheetOpen = sheetVisibility.dataControls,
                        isMemoriesSheetOpen = sheetVisibility.memories,
                        isFeedbackSheetOpen = sheetVisibility.feedback,
                        isUsageSpendSheetOpen = !isNoAccount && sheetVisibility.usageSpend,
                        isVisionSettingsSheetOpen = sheetVisibility.visionSettings,
                        isTtsProvidersSheetOpen = !isNoAccount && ttsState.isSheetOpen,
                        isLiveVoiceProvidersSheetOpen = !isNoAccount && liveVoiceState.isSheetOpen,
                        isMediaProvidersSheetOpen = !isNoAccount && mediaState.isSheetOpen,
                        isSearchSkillSheetOpen = !isNoAccount && sheetVisibility.searchSkill,
                        isOssLicensesSheetOpen = sheetVisibility.ossLicenses,
                        isTosSheetOpen = sheetVisibility.tos,
                        searchSkillTabIndex = sheetVisibility.searchSkillTabIndex,
                        syncIndexingStatus = syncIndexingStatus.toUi(),
                    ),
                customization =
                    CustomizationUiState(
                        isSheetOpen = sheetVisibility.customization,
                        enabled = persistedSettings.customizationEnabled,
                        selectedPromptOption = persistedSettings.selectedPromptOption.toUi(),
                        customPromptText = persistedSettings.customPromptText,
                    ),
                dataControls =
                    DataControlsUiState(
                        isSheetOpen = sheetVisibility.dataControls,
                        canDeleteAccount = !isNoAccount,
                        allowMemories = persistedSettings.allowMemories,
                        automaticErrorTrackingEnabled = persistedSettings.automaticErrorTrackingEnabled,
                        pendingAction = dataControlsState.pendingAction,
                        isDeleting = dataControlsState.isDeleting,
                        deleteError = dataControlsState.deleteError,
                    ),
                memories =
                    MemoriesUiState(
                        isSheetOpen = sheetVisibility.memories,
                        memories = memories,
                        memoryDraft = memoriesState.memoryDraft,
                        isEditing = memoriesState.isEditing,
                    ),
                feedback =
                    FeedbackUiState(
                        isSheetOpen = sheetVisibility.feedback,
                        feedbackText = feedbackText,
                    ),
                usageSpend =
                    usageSpendUiMapper.mapUsageSpend(
                        summary = usageSpendSummary,
                        isVisible = sheetVisibility.usageSpend,
                        providedResult = providedMonthlyUsageResult,
                    ),
                localModelsSheet =
                    LocalModelsSheetUiState(
                        isVisible = localModelsState.isSheetOpen,
                        modelPacks = resolvedPackRows.map(modelPackUiMapper::map),
                        models = localModels.filter { !it.isSoftDeleted },
                        availableDownloads = localModels.filter { it.isSoftDeleted },
                        selectedAsset = refreshedSelectedLocalAsset,
                    ),
                localModelEditor =
                    LocalModelEditorUiState(
                        selectedAsset =
                            localModelEditorSelectedAsset(
                                refreshedSelectedLocalAsset,
                                localModelsState.configDraft?.localModelId,
                                localModels,
                            ),
                        configDraft = localModelsState.configDraft,
                    ),
                apiProvidersSheet =
                    ApiProvidersSheetUiState(
                        isVisible = apiState.isSheetOpen,
                        assets = apiModels,
                        selectedAsset = refreshedSelectedApiAsset,
                    ),
                apiProviderEditor =
                    ApiProviderEditorUiState(
                        assetDraft = apiState.assetDraft,
                        selectedReusableCredential = selectedReusableCredential,
                        presetDraft = normalizedPresetDraft,
                        connectionTestStatus = apiState.connectionTestStatus,
                        vaultEnrollmentApplies =
                            apiState.assetDraft?.let { draft ->
                                byokVaultEnrollmentApplies(
                                    isSignedIn = authState is AuthState.Authenticated,
                                    provider = draft.provider.toDomain(),
                                    credentialsId = draft.credentialsId,
                                    vaultCredentialId = draft.byokVaultCredentialId,
                                )
                            } ?: false,
                        vaultSaveError = apiState.vaultSaveError,
                        parameterSupport = parameterSupport.toUi(),
                        isOpenRouterProvidersSheetOpen = apiState.isOpenRouterProvidersSheetOpen,
                        openRouterEndpointsState =
                            OpenRouterEndpointsUiState(
                                endpoints = apiState.openRouterEndpoints.map { endpoint -> endpoint.toUi() },
                                isLoading = apiState.isLoadingEndpoints,
                                hasError = apiState.endpointFetchError,
                            ),
                        discovery = apiDiscovery,
                    ),
                ttsProvidersSheet =
                    TtsProvidersSheetUiState(
                        isVisible = ttsState.isSheetOpen,
                        assets = ttsModels,
                        selectedAsset = refreshedSelectedTtsAsset,
                        // Provided TTS (ENC-1158): signed-in only, mirroring
                        // the Provided chat picker gating. Signed-out users
                        // see no cloud entry here and local/BYOK assignment
                        // is unchanged. The synthetic entry joins only the
                        // picker list; the manage sheet keeps BYOK assets.
                        pickerAssets =
                            ttsModels +
                                listOfNotNull(
                                    providedTtsAssetUi(
                                        ttsProviderAssetUiMapper = ttsProviderAssetUiMapper,
                                        isSignedIn = authState is AuthState.Authenticated,
                                        isDefault =
                                            defaultTtsProviderId ==
                                                com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset.ID,
                                    ),
                                ),
                    ),
                ttsProviderEditor =
                    TtsProviderEditorUiState(
                        isEditing = ttsState.selectedAsset != null || ttsState.assetDraft != null,
                        assetDraft = ttsState.assetDraft,
                        selectedReusableCredential = selectedTtsReusableCredential,
                        discovery = ttsDiscovery,
                    ),
                liveVoiceProvidersSheet =
                    LiveVoiceProvidersSheetUiState(
                        isVisible = liveVoiceState.isSheetOpen,
                        assets = liveVoiceModels,
                        selectedAsset = refreshedSelectedLiveVoiceAsset,
                    ),
                liveVoiceProviderEditor =
                    LiveVoiceProviderEditorUiState(
                        isEditing = liveVoiceState.selectedAsset != null || liveVoiceState.assetDraft != null,
                        assetDraft = liveVoiceState.assetDraft,
                        selectedReusableCredential = selectedLiveVoiceReusableCredential,
                        discovery = liveVoiceDiscovery,
                    ),
                mediaProvidersSheet =
                    MediaProvidersSheetUiState(
                        isVisible = mediaState.isSheetOpen,
                        assets = mediaModels,
                        selectedAsset = refreshedSelectedMediaAsset,
                    ),
                mediaProviderEditor =
                    MediaProviderEditorUiState(
                        isEditing = mediaState.selectedAsset != null || mediaState.assetDraft != null,
                        assetDraft = mediaState.assetDraft,
                        selectedReusableCredential = selectedMediaReusableCredential,
                        discovery = mediaDiscovery,
                    ),
                searchSkillEditor =
                    SearchSkillEditorUiState(
                        isEditing = searchSkillState.isEditing,
                        enabled = !isNoAccount && (searchSkillState.enabled ?: persistedSettings.searchEnabled),
                        selectedProvider = searchSkillState.selectedProvider ?: persistedSettings.searchProvider.toUi(),
                        tavilyKeyPresent = persistedSettings.tavilyKeyPresent,
                        exaKeyPresent = persistedSettings.exaKeyPresent,
                        currentTavilyApiKey = currentTavilyApiKey,
                        currentExaApiKey = currentExaApiKey,
                        showSwitchAlert = persistedSettings.showSearchProviderSwitchAlert,
                    ),
                xSearchEditor =
                    XSearchEditorUiState(
                        enabled = !isNoAccount && (xSearchState.enabled ?: persistedSettings.xSearchEnabled),
                        apiKeyPresent = persistedSettings.xApiKeyPresent,
                        currentApiKey = currentXApiKey,
                    ),
                assignments =
                    ModelAssignmentsUiState(
                        assignments = assignmentRows,
                        isDialogOpen = assignmentsState.isOpen,
                        editingSlot = assignmentsState.editingSlot?.toUi(),
                        providedAssets = providedAssetsForEditingSlot,
                        selectedProvidedModelId = selectedProvidedModelIdForEditingSlot,
                    ),
                enabledModels =
                    buildEnabledModelsUiState(
                        enabledState = args.enabledModelsState,
                        transient = args.enabledModelsTransient,
                        defaultModels = defaultModels,
                        catalog = if (isNoAccount) emptyList() else args.providedRoster,
                        defaultEnabledIds = args.providedDefaultEnabledIds,
                        catalogState = args.providedCatalogState,
                        byokState = args.byokEnabledModelsState,
                        accountPresence = accountPresence.toUi(),
                        byokCatalog =
                            if (isNoAccount) {
                                emptyList()
                            } else {
                                apiAssets
                                .filter { it.credentials.provider == ApiProvider.OPENROUTER }
                                .flatMap { asset ->
                                    asset.configurations.map { config ->
                                        ByokEnabledModelCatalogEntry(
                                            configId = config.id.value,
                                            displayName = config.displayName,
                                            modelId = config.modelId,
                                            isMultimodal = config.isMultimodal,
                                            promptUsdPerMillion = config.pricing.promptUsdPerMillion ?: 0.0,
                                            completionUsdPerMillion = config.pricing.completionUsdPerMillion ?: 0.0,
                                            contextLength = config.contextWindow,
                                        )
                                    }
                                }
                            },
                        localState = args.localEnabledModelsState,
                        localCatalog =
                            localAssets.flatMap { asset ->
                                asset.configurations.map { config ->
                                    LocalEnabledModelCatalogEntry(
                                        configId = config.id.value,
                                        displayName = config.displayName,
                                        assetDisplayName = asset.metadata.displayName,
                                        contextLength = config.contextWindow,
                                    )
                                }
                            },
                    ),
                deletion =
                    DeletionFlowUiState(
                        showLastModelAlert = deletionState.showLastModelAlert,
                        pendingTarget = deletionState.pendingTarget,
                        modelTypesNeedingReassignment = deletionState.modelTypesNeedingReassignment.map { modelType -> modelType.toUi() },
                        reassignmentOptions = deletionState.reassignmentOptions,
                    ),
                vaultReauthSheet = vaultReauthSheet,
            )
        }

        private fun buildVisibleAssignments(
            defaultModels: List<DefaultModelAssignment>,
            localModels: List<LocalModelAssetUi>,
            apiModels: List<ApiModelAssetUi>,
            providedRoster: List<com.browntowndev.enclave.domain.model.config.ProvidedRosterModel> =
                emptyList(),
        ): List<DefaultModelAssignmentUi> {
            val byModelType = defaultModels.associateBy { it.modelType }
            return VISIBLE_MODEL_ASSIGNMENT_TYPES.map { modelType ->
                val domainAssignment =
                    byModelType[modelType]
                        ?: if (modelType == ModelType.DEFAULT) {
                            legacyDefaultAssignment(byModelType)
                        } else {
                            null
                        }
                domainAssignment
                    ?.let { assignment ->
                        assignment.toUi(
                            isMultimodal =
                                isMultimodalAssignment(
                                    assignment = assignment,
                                    localModels = localModels,
                                    apiModels = apiModels,
                                ),
                            providedRoster = providedRoster,
                        )
                    }
                    ?: emptyAssignment(modelType)
            }
        }

        private fun parameterSupportFor(
            activeApiAsset: ApiModelAssetUi?,
            activePresetDraft: ApiModelConfigUi?,
        ): ApiModelParameterSupport =
            activeApiAsset?.let {
                applyApiModelMetadataDefaultsUseCase.parameterSupport(
                    provider = it.provider.toDomain(),
                    modelId = activePresetDraft?.modelId.orEmpty(),
                )
            } ?: ApiModelParameterSupport.DEFAULT

        private fun normalizedPresetDraft(
            draft: ApiModelConfigUi?,
            activeApiAsset: ApiModelAssetUi?,
            selectedDiscoveredModel: DiscoveredApiModel?,
        ): ApiModelConfigUi? =
            draft?.let { current ->
                val normalized =
                    applyApiModelMetadataDefaultsUseCase(
                        provider = activeApiAsset?.provider?.toDomain(),
                        modelId = current.modelId,
                        currentReasoningEffort = current.reasoningEffort?.toDomain(),
                        currentMaxTokens = current.maxTokens.toIntOrNull(),
                        currentContextWindow = current.contextWindow.toIntOrNull(),
                        discoveredModel = selectedDiscoveredModel,
                    )
                current.copy(
                    credentialsId = parentCredentialsIdFor(current, activeApiAsset),
                    reasoningEffort = normalized.reasoningEffort?.toAssignmentUi(),
                    maxTokens = normalized.maxTokens?.toString() ?: current.maxTokens,
                    contextWindow = normalized.contextWindow?.toString() ?: current.contextWindow,
                )
            }

        private fun discoveryFor(discoveryForArgs: DiscoveryForArgs): ApiModelDiscoveryUiState {
            val models = discoveryForArgs.discovered.map(DiscoveredApiModel::toUi)
            val filtered =
                apiDiscoveryUiFilter.filter(
                    models = models,
                    query = discoveryForArgs.query,
                    providerFilters = discoveryForArgs.providerFilters,
                    sortOption = discoveryForArgs.sortOption,
                    requireChatCapability = discoveryForArgs.requireChatCapability,
                )
            return ApiModelDiscoveryUiState(
                models = models,
                filteredModels = filtered,
                isLoading = discoveryForArgs.isLoading,
                isTruncated = discoveryForArgs.isTruncated,
                searchQuery = discoveryForArgs.query,
                providerFilters = discoveryForArgs.providerFilters,
                sortOption = discoveryForArgs.sortOption,
            )
        }

        // Legacy FAST/THINKING rows converge on the single DEFAULT slot (ENC-649);
        // crew seats are edited in-chat, so they stay out of Settings state.
        private fun legacyDefaultAssignment(
            byModelType: Map<ModelType, DefaultModelAssignment>,
        ): DefaultModelAssignment? =
            byModelType[ModelType.FAST] ?: byModelType[ModelType.THINKING]

        private companion object {
            val VISIBLE_MODEL_ASSIGNMENT_TYPES =
                listOf(
                    ModelType.DEFAULT,
                    ModelType.TTS,
                    ModelType.LIVE_VOICE,
                    ModelType.IMAGE_GENERATION,
                    ModelType.IMAGE_EDIT,
                    ModelType.VIDEO_GENERATION,
                    ModelType.IMAGE_TO_VIDEO,
                    ModelType.VISION,
                )
        }
    }
