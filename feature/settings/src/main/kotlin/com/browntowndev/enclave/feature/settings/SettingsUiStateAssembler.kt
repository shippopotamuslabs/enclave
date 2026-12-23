package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.core.ui.component.byok.resolveSelectedReusableCredential
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendLabels
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject

class SettingsUiStateAssembler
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

        @Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
        internal fun create(
            persistedSettings: SettingsData,
            localAssets: List<LocalModelAsset>,
            apiAssets: List<ApiModelAsset>,
            ttsAssets: List<TtsProviderAsset>,
            liveVoiceAssets: List<LiveVoiceProviderAsset> = emptyList(),
            mediaAssets: List<MediaProviderAsset>,
            defaultModels: List<DefaultModelAssignment>,
            authState: AuthState,
            entitlementState: EntitlementState = EntitlementState.SignedOut,
            sheetVisibility: SheetVisibilityState,
            memories: List<StoredMemory>,
            feedbackText: String,
            localModelsState: LocalModelsTransientState,
            apiState: ApiProvidersTransientState,
            ttsState: TtsProvidersTransientState,
            liveVoiceState: LiveVoiceProvidersTransientState = LiveVoiceProvidersTransientState(),
            mediaState: MediaProvidersTransientState,
            searchSkillState: SearchSkillTransientState,
            assignmentsState: AssignmentDialogTransientState,
            deletionState: DeletionTransientState,
            memoriesState: MemoriesTransientState,
            dataControlsState: DataControlsTransientState,
            currentTavilyApiKey: String,
            currentExaApiKey: String,
            currentXApiKey: String,
            xSearchState: XSearchTransientState,
            vaultReauthSheet: VaultReauthSheetState,
            usageSpendSummary: UsageSpendSummary,
            modelPackRows: List<ModelPackSettingsRow> = emptyList(),
            syncIndexingStatus: SyncIndexingStatus = SyncIndexingStatus.Idle,
            localModelPresence: Map<com.browntowndev.enclave.domain.model.config.LocalModelId, LocalModelPresenceRow> =
                emptyMap(),
            providedMonthlyUsageResult: com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult? = null,
        ): SettingsUiState {
            val resolvedPackRows = modelPackRows
            val sd15CpuFallbackActive = resolvedPackRows.any { it.sd15CpuFallbackActive }
            val localModels =
                localModelsExcludingPackUtilities(localAssets, resolvedPackRows)
                    .map(localModelAssetUiMapper::map)
                    .map { asset -> asset.withSd15DeviceAwareLabels(sd15CpuFallbackActive) }
                    .map { asset -> asset.withLocalModelPresence(localModelPresence) }
            val refreshedSelectedLocalAsset =
                refreshedSelectedLocalAsset(localModelsState.selectedAsset, localModels)

            val apiModels = apiAssets.map(apiModelAssetUiMapper::map)
            val refreshedSelectedApiAsset =
                refreshedSelectedApiAsset(apiState.selectedAsset, apiModels)

            val defaultTtsProviderId = defaultModels.find { it.modelType == ModelType.TTS }?.ttsProviderId
            val ttsModels =
                ttsAssets.map { asset ->
                    ttsProviderAssetUiMapper.map(asset, isDefault = asset.id == defaultTtsProviderId)
                }
            val refreshedSelectedTtsAsset =
                refreshedSelectedById(ttsState.selectedAsset, ttsModels) { it.id }

            val defaultLiveVoiceProviderId = defaultModels.find { it.modelType == ModelType.LIVE_VOICE }?.liveVoiceProviderId
            val liveVoiceModels =
                liveVoiceAssets.map { asset ->
                    liveVoiceProviderAssetUiMapper.map(asset, isDefault = asset.id == defaultLiveVoiceProviderId)
                }
            val refreshedSelectedLiveVoiceAsset =
                refreshedSelectedById(liveVoiceState.selectedAsset, liveVoiceModels) { it.id }

            val defaultMediaProviderIds = defaultMediaProviderIds(defaultModels)

            val mediaModels =
                mediaAssets.map { asset ->
                    mediaProviderAssetUiMapper.map(
                        asset,
                        isDefault = isDefaultMedia(asset, defaultMediaProviderIds),
                    )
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
                    discovered = apiState.discoveredApiModels,
                    query = apiState.modelSearchQuery,
                    providerFilters = apiState.modelProviderFilters,
                    sortOption = apiState.modelSortOption,
                    requireChatCapability = true,
                )
            val discoveredApiModels = apiDiscovery.first
            val filteredDiscoveredApiModels = apiDiscovery.second

            val ttsDiscovery =
                discoveryFor(
                    discovered = ttsState.discoveredApiModels,
                    query = ttsState.modelSearchQuery,
                    providerFilters = ttsState.modelProviderFilters,
                    sortOption = ttsState.modelSortOption,
                )
            val discoveredTtsModels = ttsDiscovery.first
            val filteredDiscoveredTtsModels = ttsDiscovery.second

            val liveVoiceDiscovery =
                discoveryFor(
                    discovered = liveVoiceState.discoveredApiModels,
                    query = liveVoiceState.modelSearchQuery,
                    providerFilters = liveVoiceState.modelProviderFilters,
                    sortOption = liveVoiceState.modelSortOption,
                )
            val discoveredLiveVoiceModels = liveVoiceDiscovery.first
            val filteredDiscoveredLiveVoiceModels = liveVoiceDiscovery.second

            val mediaDiscovery =
                discoveryFor(
                    discovered = mediaState.discoveredApiModels,
                    query = mediaState.modelSearchQuery,
                    providerFilters = mediaState.modelProviderFilters,
                    sortOption = mediaState.modelSortOption,
                )
            val discoveredMediaModels = mediaDiscovery.first
            val filteredDiscoveredMediaModels = mediaDiscovery.second

            val providedAssetsForEditingSlot =
                providedAssetsForEditingSlot(assignmentsState, authState)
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
                ).map { row -> row.withSd15DeviceAwareLabels(sd15CpuFallbackActive) }

            return SettingsUiState(
                home =
                    SettingsHomeUiState(
                        theme = persistedSettings.theme.toUi(),
                        hapticResponse = persistedSettings.hapticResponse,
                        backgroundInferenceEnabled = persistedSettings.backgroundInferenceEnabled,
                        transcriptionMode = persistedSettings.transcriptionMode.toUi(),
                        dictationStyle = persistedSettings.dictationStyle.toUi(),
                        auth = authState.toUi(),
                        subscription = entitlementState.toSubscriptionUiState(),
                        isLocalModelsSheetOpen = localModelsState.isSheetOpen,
                        isApiProvidersSheetOpen = apiState.isSheetOpen,
                        isDataControlsSheetOpen = sheetVisibility.dataControls,
                        isMemoriesSheetOpen = sheetVisibility.memories,
                        isFeedbackSheetOpen = sheetVisibility.feedback,
                        isUsageSpendSheetOpen = sheetVisibility.usageSpend,
                        isVisionSettingsSheetOpen = sheetVisibility.visionSettings,
                        isTtsProvidersSheetOpen = ttsState.isSheetOpen,
                        isLiveVoiceProvidersSheetOpen = liveVoiceState.isSheetOpen,
                        isMediaProvidersSheetOpen = mediaState.isSheetOpen,
                        isSearchSkillSheetOpen = sheetVisibility.searchSkill,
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
                        showVaultToggle =
                            vaultToggleVisible(apiState.assetDraft, authState is AuthState.Authenticated),
                        storeInVault = apiState.storeInVault,
                        vaultSaveError = apiState.vaultSaveError,
                        parameterSupport = parameterSupport.toUi(),
                        isOpenRouterProvidersSheetOpen = apiState.isOpenRouterProvidersSheetOpen,
                        openRouterEndpointsState =
                            OpenRouterEndpointsUiState(
                                endpoints = apiState.openRouterEndpoints.map { endpoint -> endpoint.toUi() },
                                isLoading = apiState.isLoadingEndpoints,
                                hasError = apiState.endpointFetchError,
                            ),
                        discovery =
                            ApiModelDiscoveryUiState(
                                models = discoveredApiModels,
                                filteredModels = filteredDiscoveredApiModels,
                                isLoading = apiState.isDiscoveringApiModels,
                                isTruncated = apiState.isDiscoveryTruncated,
                                searchQuery = apiState.modelSearchQuery,
                                providerFilters = apiState.modelProviderFilters,
                                sortOption = apiState.modelSortOption,
                            ),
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
                        discovery =
                            ApiModelDiscoveryUiState(
                                models = discoveredTtsModels,
                                filteredModels = filteredDiscoveredTtsModels,
                                isLoading = ttsState.isDiscoveringApiModels,
                                isTruncated = ttsState.isDiscoveryTruncated,
                                searchQuery = ttsState.modelSearchQuery,
                                providerFilters = ttsState.modelProviderFilters,
                                sortOption = ttsState.modelSortOption,
                            ),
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
                        discovery =
                            ApiModelDiscoveryUiState(
                                models = discoveredLiveVoiceModels,
                                filteredModels = filteredDiscoveredLiveVoiceModels,
                                isLoading = liveVoiceState.isDiscoveringApiModels,
                                isTruncated = liveVoiceState.isDiscoveryTruncated,
                                searchQuery = liveVoiceState.modelSearchQuery,
                                providerFilters = liveVoiceState.modelProviderFilters,
                                sortOption = liveVoiceState.modelSortOption,
                            ),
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
                        discovery =
                            ApiModelDiscoveryUiState(
                                models = discoveredMediaModels,
                                filteredModels = filteredDiscoveredMediaModels,
                                isLoading = mediaState.isDiscoveringApiModels,
                                isTruncated = mediaState.isDiscoveryTruncated,
                                searchQuery = mediaState.modelSearchQuery,
                                providerFilters = mediaState.modelProviderFilters,
                                sortOption = mediaState.modelSortOption,
                            ),
                    ),
                searchSkillEditor =
                    SearchSkillEditorUiState(
                        isEditing = searchSkillState.isEditing,
                        enabled = searchSkillState.enabled ?: persistedSettings.searchEnabled,
                        selectedProvider = searchSkillState.selectedProvider ?: persistedSettings.searchProvider.toUi(),
                        tavilyKeyPresent = persistedSettings.tavilyKeyPresent,
                        exaKeyPresent = persistedSettings.exaKeyPresent,
                        currentTavilyApiKey = currentTavilyApiKey,
                        currentExaApiKey = currentExaApiKey,
                        showSwitchAlert = persistedSettings.showSearchProviderSwitchAlert,
                    ),
                xSearchEditor =
                    XSearchEditorUiState(
                        enabled = xSearchState.enabled ?: persistedSettings.xSearchEnabled,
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
        ): List<DefaultModelAssignmentUi> {
            val byModelType = defaultModels.associateBy { it.modelType }
            return VISIBLE_MODEL_ASSIGNMENT_TYPES.map { modelType ->
                byModelType[modelType]
                    ?.let { assignment ->
                        assignment.toUi(
                            isMultimodal =
                                isMultimodalAssignment(
                                    assignment = assignment,
                                    localModels = localModels,
                                    apiModels = apiModels,
                                ),
                        )
                    }
                    ?: emptyAssignment(modelType)
            }
        }

        private fun isMultimodalAssignment(
            assignment: DefaultModelAssignment,
            localModels: List<LocalModelAssetUi>,
            apiModels: List<ApiModelAssetUi>,
        ): Boolean =
            when {
                assignment.apiConfigId != null -> {
                    apiModels.any { asset ->
                        asset.configurations.any { it.id == assignment.apiConfigId?.value && it.isMultimodal }
                    }
                }
                assignment.localConfigId != null -> {
                    localModels.any { asset ->
                        asset.isMultimodal && asset.configurations.any { it.id == assignment.localConfigId?.value }
                    }
                }
                else -> false
            }

        private fun emptyAssignment(modelType: ModelType): DefaultModelAssignmentUi =
            DefaultModelAssignmentUi(
                modelType = modelType.toUi(),
                source = ModelSourceUi.API,
                currentModelName = "None Assigned",
                displayLabel = modelType.displayLabel,
            )

        private fun AuthState.toUi(): AuthStateUi =
            when (this) {
                is AuthState.Authenticated -> AuthStateUi.Authenticated(user.toUi())
                AuthState.Loading -> AuthStateUi.Loading
                AuthState.Unauthenticated -> AuthStateUi.Unauthenticated
                is AuthState.Error -> AuthStateUi.Error(message)
            }

        private fun EntitlementState.toSubscriptionUiState(): SubscriptionUiState =
            when (this) {
                is EntitlementState.Entitled ->
                    SubscriptionUiState.Subscribed(
                        expiryLabel = expiryTimeMillis?.let { formatSubscriptionExpiry(it) },
                    )
                EntitlementState.NotEntitled -> SubscriptionUiState.NotSubscribed
                EntitlementState.Unknown -> SubscriptionUiState.Error
                EntitlementState.SignedOut -> SubscriptionUiState.Hidden
            }

        private fun UserProfile.toUi(): UserProfileUi =
            UserProfileUi(
                uid = uid,
                displayName = displayName,
                email = email,
                photoUrl = photoUrl,
            )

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

        private fun parentCredentialsIdFor(
            draft: ApiModelConfigUi,
            activeApiAsset: ApiModelAssetUi?,
        ): String =
            when {
                draft.credentialsId.isNotEmpty() -> draft.credentialsId
                activeApiAsset != null -> activeApiAsset.credentialsId
                else -> ""
            }

        private fun discoveryFor(
            discovered: List<DiscoveredApiModel>,
            query: String,
            providerFilters: Set<String>,
            sortOption: ModelSortOption,
            requireChatCapability: Boolean = false,
        ): Pair<List<DiscoveredApiModelUi>, List<DiscoveredApiModelUi>> {
            val models = discovered.map(DiscoveredApiModel::toUi)
            val filtered =
                apiDiscoveryUiFilter.filter(
                    models = models,
                    query = query,
                    providerFilters = providerFilters,
                    sortOption = sortOption,
                    requireChatCapability = requireChatCapability,
                )
            return models to filtered
        }

        private fun providedAssetsForEditingSlot(
            assignmentsState: AssignmentDialogTransientState,
            authState: AuthState,
        ): List<ProvidedModelAssetUi> =
            assignmentsState.editingSlot?.let { slot ->
                selectableProvidedAssetsForSlot(
                    modelType = slot,
                    isSignedIn = authState is AuthState.Authenticated,
                )
            } ?: emptyList()

        private fun selectedProvidedModelIdForEditingSlot(
            assignmentsState: AssignmentDialogTransientState,
            defaultModels: List<DefaultModelAssignment>,
            providedAssets: List<ProvidedModelAssetUi>,
        ): String? =
            assignmentsState.editingSlot?.let { slot ->
                defaultModels
                    .firstOrNull { it.modelType == slot && it.source == ModelSource.PROVIDED }
                    ?.providedModelId
                    ?.takeIf { id -> providedAssets.any { it.modelId == id } }
            }

        private fun localModelEditorSelectedAsset(
            refreshedSelected: LocalModelAssetUi?,
            configDraftLocalModelId: String?,
            localModels: List<LocalModelAssetUi>,
        ): LocalModelAssetUi? =
            refreshedSelected
                ?: configDraftLocalModelId
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { id -> localModels.find { it.metadataId == id } }

        private fun vaultToggleVisible(
            assetDraft: ApiModelAssetUi?,
            isSignedIn: Boolean,
        ): Boolean =
            assetDraft?.let { draft ->
                byokVaultToggleVisible(
                    isSignedIn = isSignedIn,
                    provider = draft.provider.toDomain(),
                    credentialsId = draft.credentialsId,
                    vaultCredentialId = draft.byokVaultCredentialId,
                )
            } ?: false

        private companion object {
            val VISIBLE_MODEL_ASSIGNMENT_TYPES =
                listOf(
                    ModelType.FAST,
                    ModelType.THINKING,
                    ModelType.DRAFT_ONE,
                    ModelType.DRAFT_TWO,
                    ModelType.MAIN,
                    ModelType.FINAL_SYNTHESIS,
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

private fun refreshedSelectedLocalAsset(
    selected: LocalModelAssetUi?,
    localModels: List<LocalModelAssetUi>,
): LocalModelAssetUi? =
    selected?.let { current ->
        if (current.metadataId.isEmpty()) {
            current
        } else {
            localModels.find { it.metadataId == current.metadataId }?.let { refreshed ->
                current.copy(configurations = refreshed.configurations)
            } ?: current
        }
    }

private fun refreshedSelectedApiAsset(
    selected: ApiModelAssetUi?,
    apiModels: List<ApiModelAssetUi>,
): ApiModelAssetUi? =
    selected?.let { current ->
        if (current.credentialsId.isEmpty()) {
            current
        } else {
            apiModels.find { it.credentialsId == current.credentialsId }?.let { refreshed ->
                current.copy(configurations = refreshed.configurations)
            } ?: current
        }
    }

private fun <T> refreshedSelectedById(
    selected: T?,
    refreshed: List<T>,
    idOf: (T) -> String,
): T? {
    if (selected == null) return null
    if (idOf(selected).isEmpty()) return selected
    return refreshed.find { idOf(it) == idOf(selected) } ?: selected
}

private data class DefaultMediaProviderIds(
    val image: Set<MediaProviderId>,
    val video: Set<MediaProviderId>,
    val music: Set<MediaProviderId>,
)

private fun defaultMediaProviderIds(
    defaultModels: List<DefaultModelAssignment>,
): DefaultMediaProviderIds =
    DefaultMediaProviderIds(
        image = defaultMediaProviderIdsFor(defaultModels, ModelType.IMAGE_GENERATION, ModelType.IMAGE_EDIT),
        video = defaultMediaProviderIdsFor(defaultModels, ModelType.VIDEO_GENERATION, ModelType.IMAGE_TO_VIDEO),
        music = defaultMediaProviderIdsFor(defaultModels, ModelType.MUSIC_GENERATION),
    )

private fun defaultMediaProviderIdsFor(
    defaultModels: List<DefaultModelAssignment>,
    vararg types: ModelType,
): Set<MediaProviderId> =
    defaultModels
        .filter { it.modelType in types }
        .mapNotNull { it.mediaProviderId }
        .toSet()

private fun isDefaultMedia(
    asset: MediaProviderAsset,
    defaultProviderIds: DefaultMediaProviderIds,
): Boolean =
    when (asset.capability) {
        MediaCapability.IMAGE -> asset.id in defaultProviderIds.image
        MediaCapability.VIDEO -> asset.id in defaultProviderIds.video
        MediaCapability.MUSIC -> asset.id in defaultProviderIds.music
    }


/**
 * Utility pack members (VAE, text encoder) live only on the pack row. Diffusion stays in the flat
 * list so Model Configuration can assign local IMAGE_GENERATION.
 *
 * Match by [LocalModelMetadata.utilityType] (not file name): SDXL diffusion and utility share one
 * zip on disk.
 */

/**
 * Rewrites SD 1.5 "(NPU)" labels to "(CPU)" on devices whose SD 1.5 pathway is the MNN CPU
 * fallback. Names outside the SD 1.5 family pass through unchanged.
 */
internal fun LocalModelAssetUi.withSd15DeviceAwareLabels(sd15CpuFallbackActive: Boolean): LocalModelAssetUi {
    if (!sd15CpuFallbackActive || !isImageGenerationCapable) {
        return this
    }
    return copy(
        friendlyName = LocalImageGenerationBackendLabels.sd15DeviceAware(friendlyName, sd15CpuFallbackActive),
        configurations =
            configurations.map { config ->
                config.copy(
                    displayName =
                        LocalImageGenerationBackendLabels.sd15DeviceAware(
                            config.displayName,
                            sd15CpuFallbackActive,
                        ),
                )
            },
    )
}

/**
 * Overlays the on-disk presence dual-check (ENC-911): a model whose files are
 * not on disk renders as not downloaded even though its registry row and
 * presets exist. No row (legacy/test states) keeps the installed default.
 */
internal fun LocalModelAssetUi.withLocalModelPresence(
    presenceById: Map<com.browntowndev.enclave.domain.model.config.LocalModelId, LocalModelPresenceRow>,
): LocalModelAssetUi {
    val row =
        presenceById[com.browntowndev.enclave.domain.model.config.LocalModelId(metadataId)] ?: return this
    return copy(
        isFilesPresent = row.presence != PackPresenceState.NEEDS_DOWNLOAD,
        hasFailedDownload = row.hasFailedDownload,
    )
}

internal fun DefaultModelAssignmentUi.withSd15DeviceAwareLabels(sd15CpuFallbackActive: Boolean): DefaultModelAssignmentUi {
    if (!sd15CpuFallbackActive || source != ModelSourceUi.ON_DEVICE) {
        return this
    }
    return copy(
        currentModelName = LocalImageGenerationBackendLabels.sd15DeviceAware(currentModelName, sd15CpuFallbackActive),
        presetName =
            presetName?.let {
                LocalImageGenerationBackendLabels.sd15DeviceAware(it, sd15CpuFallbackActive)
            },
    )
}

/**
 * Expiry label for a subscribed row, e.g. "Active until Nov 14, 2023". Formatted in the
 * assembler's presentation layer so the composable only renders strings.
 */
internal fun formatSubscriptionExpiry(expiryTimeMillis: Long): String {
    val date = Instant.ofEpochMilli(expiryTimeMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    val formatted = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.US).format(date)
    return "Active until $formatted"
}

/** Formats domain sync/indexing status into display copy; the domain model carries no presentation strings. */
internal fun SyncIndexingStatus.toUi(): SyncIndexingStatusUi =
    when (this) {
        SyncIndexingStatus.Idle -> SyncIndexingStatusUi.Idle
        is SyncIndexingStatus.Running ->
            SyncIndexingStatusUi.Running(
                label =
                    when (phase) {
                        SyncIndexingPhase.CLOUD_SYNC ->
                            if (totalCount != null) {
                                "Syncing updates ($appliedCount/$totalCount)..."
                            } else {
                                "Syncing updates..."
                            }
                        SyncIndexingPhase.EMBEDDING_INDEXING ->
                            if (totalCount != null) {
                                "Indexing data ($appliedCount/$totalCount)..."
                            } else {
                                "Indexing models and data..."
                            }
                    },
                progressFraction = progressFraction,
            )
        is SyncIndexingStatus.Failed ->
            // Map by typed phase only: the domain reason carries raw worker
            // exception text (e.g. SQLite constraint messages), which must
            // never reach the account card (ENC-1088). The raw cause stays in
            // logs/telemetry upstream.
            SyncIndexingStatusUi.Failed(
                when (phase) {
                    SyncIndexingPhase.CLOUD_SYNC -> "Cloud sync failed"
                    SyncIndexingPhase.EMBEDDING_INDEXING -> "Data indexing failed"
                },
            )
    }

internal fun localModelsExcludingPackUtilities(
    localAssets: List<LocalModelAsset>,
    modelPackRows: List<ModelPackSettingsRow>,
): List<LocalModelAsset> {
    val packMemberUtilityIdentities =
        modelPackRows
            .flatMap { row ->
                row.pack.members
                    .filter { it.role != ModelPackRole.DIFFUSION }
                    .mapNotNull { member ->
                        member.asset.metadata.utilityType?.let { utilityType ->
                            utilityType to member.asset.metadata.sha256
                        }
                    }
            }.toSet()
    return localAssets.filter { asset ->
        val utilityType = asset.metadata.utilityType ?: return@filter true
        (utilityType to asset.metadata.sha256) !in packMemberUtilityIdentities
    }
}
