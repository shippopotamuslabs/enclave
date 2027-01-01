package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import java.math.BigDecimal
import javax.inject.Inject

internal data class SheetVisibilityState(
    val customization: Boolean = false,
    val dataControls: Boolean = false,
    val memories: Boolean = false,
    val feedback: Boolean = false,
    val usageSpend: Boolean = false,
    val visionSettings: Boolean = false,
    val searchSkill: Boolean = false,
    val tos: Boolean = false,
    val searchSkillTabIndex: Int = 0,
    val ossLicenses: Boolean = false,
)

internal data class LocalModelsTransientState(
    val isSheetOpen: Boolean = false,
    val selectedAsset: LocalModelAssetUi? = null,
    val selectedConfig: LocalModelConfigUi? = null,
    val configDraft: LocalModelConfigUi? = null,
)

internal data class ApiProvidersTransientState(
    val isSheetOpen: Boolean = false,
    val selectedAsset: ApiModelAssetUi? = null,
    val assetDraft: ApiModelAssetUi? = null,
    val selectedReusableApiCredentialAlias: String? = null,
    val selectedReusableApiCredentialName: String? = null,
    val presetDraft: ApiModelConfigUi? = null,
    val discoveredApiModels: List<DiscoveredApiModel> = emptyList(),
    val discoveredApiModelScope: ApiModelDiscoveryScope? = null,
    val isDiscoveringApiModels: Boolean = false,
    val isDiscoveryTruncated: Boolean = false,
    val modelSearchQuery: String = "",
    val modelProviderFilters: Set<String> = emptySet(),
    val modelSortOption: ModelSortOption = ModelSortOption.A_TO_Z,
    val connectionTestStatus: ApiConnectionTestStatus = ApiConnectionTestStatus.IDLE,
    val connectionTestFingerprint: String? = null,
    val vaultSaveError: String? = null,
    // ENC-1165: true while a credential save is in flight; guards re-entry
    // and drives the disabled/progress Save button.
    val isSavingCredentials: Boolean = false,
    val isOpenRouterProvidersSheetOpen: Boolean = false,
    val isLoadingEndpoints: Boolean = false,
    val endpointFetchError: Boolean = false,
    val openRouterEndpoints: List<com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint> = emptyList(),
)

// ENC-1165: the one place the in-flight credential-save flag clears; both
// credential-save coordinators call it, so the clear points stay in sync.
internal fun MutableStateFlow<ApiProvidersTransientState>.clearSavingCredentials() {
    update { it.copy(isSavingCredentials = false) }
}

internal data class MemoriesTransientState(
    val memoryDraft: StoredMemory? = null,
    val isEditing: Boolean = false,
)

internal data class DataControlsTransientState(
    val pendingAction: DataControlsPendingAction? = null,
    val isDeleting: Boolean = false,
    val deleteError: String? = null,
)

internal data class SearchSkillTransientState(
    val isEditing: Boolean = false,
    val enabled: Boolean? = null,
    val selectedProvider: SearchProviderUi? = null,
    val showSwitchAlert: Boolean? = null,
)

internal data class XSearchTransientState(
    val enabled: Boolean? = null,
)

/**
 * Shared transient state for provider-asset sheets (TTS, LiveVoice, Media);
 * the identical `with*` transformers live here once, not in wiring.
 */
internal data class ProviderAssetTransientState<A>(
    val isSheetOpen: Boolean = false,
    val selectedAsset: A? = null,
    val assetDraft: A? = null,
    val selectedReusableApiCredentialAlias: String? = null,
    val selectedReusableApiCredentialName: String? = null,
    val discoveredApiModels: List<DiscoveredApiModel> = emptyList(),
    val discoveredApiModelScope: ApiModelDiscoveryScope? = null,
    val isDiscoveringApiModels: Boolean = false,
    val isDiscoveryTruncated: Boolean = false,
    val modelSearchQuery: String = "",
    val modelProviderFilters: Set<String> = emptySet(),
    val modelSortOption: ModelSortOption = ModelSortOption.A_TO_Z,
) where A : ProviderAssetUi<*> {
    fun withSheetOpen(show: Boolean): ProviderAssetTransientState<A> = copy(isSheetOpen = show)

    fun withCreatedDraft(draft: A): ProviderAssetTransientState<A> = copy(selectedAsset = null, assetDraft = draft)

    fun withFieldChanged(asset: A): ProviderAssetTransientState<A> {
        val providerChanged = assetDraft?.provider != asset.provider
        return copy(
            assetDraft = asset,
            selectedReusableApiCredentialAlias = if (providerChanged) null else selectedReusableApiCredentialAlias,
            selectedReusableApiCredentialName = if (providerChanged) null else selectedReusableApiCredentialName,
        )
    }

    fun withSelected(asset: A?): ProviderAssetTransientState<A> =
        copy(
            selectedAsset = asset,
            assetDraft = asset,
            selectedReusableApiCredentialAlias = null,
            selectedReusableApiCredentialName = null,
            discoveredApiModels = emptyList(),
            discoveredApiModelScope = null,
        )

    fun withDiscovering(flag: Boolean): ProviderAssetTransientState<A> = copy(isDiscoveringApiModels = flag)

    fun withDiscoveryCleared(): ProviderAssetTransientState<A> = copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null)

    fun withDiscovered(
        models: List<DiscoveredApiModel>,
        scope: ApiModelDiscoveryScope,
        truncated: Boolean,
    ) = copy(discoveredApiModels = models, discoveredApiModelScope = scope, isDiscoveryTruncated = truncated)

    fun resetToEmpty(): ProviderAssetTransientState<A> = ProviderAssetTransientState()

    fun resolveCredentialAlias(asset: A): String? =
        resolveReusableCredentialAlias(selectedReusableApiCredentialAlias, asset.credentialAlias)
}

internal typealias LiveVoiceProvidersTransientState = ProviderAssetTransientState<LiveVoiceProviderAssetUi>

internal typealias TtsProvidersTransientState = ProviderAssetTransientState<TtsProviderAssetUi>

internal typealias MediaProvidersTransientState = ProviderAssetTransientState<MediaProviderAssetUi>

internal data class AssignmentDialogTransientState(
    val isOpen: Boolean = false,
    val editingSlot: com.browntowndev.enclave.domain.model.inference.ModelType? = null,
    /** Role-named save failure shown inside the open sheet (ENC-1311). */
    val errorMessage: String? = null,
)

/** UI-only state for the Enabled Models section (ENC-644); durable facts stay in the allowlist store. */
internal data class EnabledModelsTransientState(
    val sourceTab: EnabledModelsSourceTabUi = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
    val searchQuery: String = "",
    val selectedLabs: Set<String>? = null,
    val availableOnly: Boolean = false,
    val enabledOnly: Boolean = false,
    val sortOption: EnabledModelsSortOptionUi = EnabledModelsSortOptionUi.NAME_ASCENDING,
    val blockedMessage: EnabledModelsBlockedReason? = null,
    val mediaSearch: MediaSearchUiState = MediaSearchUiState(),
)

internal data class DeletionTransientState(
    val showLastModelAlert: Boolean = false,
    val pendingTarget: PendingDeletionTarget? = null,
    val modelTypesNeedingReassignment: List<com.browntowndev.enclave.domain.model.inference.ModelType> = emptyList(),
    val reassignmentOptions: List<ReassignmentOptionUi> = emptyList(),
)

/** ENC-1372: account-switch wipe confirmation state for the settings home slice. */
internal data class AccountSwitchWipeState(
    val pendingAccountSwitchWipe: Boolean = false,
    val isAccountSwitchWipeRunning: Boolean = false,
    val accountSwitchWipeLocalDataMayBeDeleted: Boolean = false,
)

internal data class SettingsUiStateSources(
    val persistedSettings: Flow<SettingsData>,
    val localAssets: Flow<List<LocalModelAsset>>,
    val apiAssets: Flow<List<ApiModelAsset>>,
    val ttsAssets: Flow<List<TtsProviderAsset>>,
    val liveVoiceAssets: Flow<List<LiveVoiceProviderAsset>>,
    val mediaAssets: Flow<List<MediaProviderAsset>>,
    val defaultModels: Flow<List<DefaultModelAssignment>>,
    val authState: Flow<AuthState>,
    val entitlementState: Flow<EntitlementState> = flowOf(EntitlementState.SignedOut),
    val sheetVisibility: StateFlow<SheetVisibilityState>,
    val memories: Flow<List<StoredMemory>>,
    val feedbackText: StateFlow<String>,
    val localModelsState: StateFlow<LocalModelsTransientState>,
    val apiState: StateFlow<ApiProvidersTransientState>,
    val ttsState: StateFlow<TtsProvidersTransientState>,
    val liveVoiceState: StateFlow<LiveVoiceProvidersTransientState>,
    val mediaState: StateFlow<MediaProvidersTransientState>,
    val searchSkillState: StateFlow<SearchSkillTransientState>,
    val assignmentsState: StateFlow<AssignmentDialogTransientState>,
    val deletionState: StateFlow<DeletionTransientState>,
    val memoriesState: StateFlow<MemoriesTransientState>,
    val dataControlsState: StateFlow<DataControlsTransientState>,
    val currentTavilyApiKey: StateFlow<String>,
    val currentExaApiKey: StateFlow<String>,
    val currentXApiKey: StateFlow<String>,
    val xSearchState: StateFlow<XSearchTransientState>,
    val syncIndexingStatus: Flow<com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus> =
        kotlinx.coroutines.flow.flowOf(com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus.Idle),
    val syncRetryRequired: StateFlow<Boolean> = MutableStateFlow(false),
    val isGoogleSignInInFlight: StateFlow<Boolean> = MutableStateFlow(false),
    val accountSwitchWipe: Flow<AccountSwitchWipeState> = flowOf(AccountSwitchWipeState()),
    val usageSpendSummary: Flow<UsageSpendSummary>,
    val modelPackRows: Flow<List<ModelPackSettingsRow>> = kotlinx.coroutines.flow.flowOf(emptyList()),
    val localModelPresence: Flow<Map<com.browntowndev.enclave.domain.model.config.LocalModelId, LocalModelPresenceRow>> =
        kotlinx.coroutines.flow.flowOf(emptyMap()),
    val providedMonthlyUsageResult: Flow<com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult?> =
        kotlinx.coroutines.flow.flowOf(null),
    val enabledModelsState: Flow<EnabledModelsState> =
        flowOf(EnabledModelsState()),
    val enabledModelsTransient: StateFlow<EnabledModelsTransientState> =
        MutableStateFlow(EnabledModelsTransientState()),
    val providedRosterData: Flow<ProvidedRosterSnapshot> =
        flowOf(ProvidedRosterSnapshot()),
    val byokEnabledModelsState: Flow<ByokEnabledModelsState> =
        flowOf(ByokEnabledModelsState()),
    val localEnabledModelsState: Flow<LocalEnabledModelsState> =
        flowOf(LocalEnabledModelsState()),
    val providedMediaEnabledModelsState: Flow<ProvidedMediaEnabledModelsState> =
        flowOf(ProvidedMediaEnabledModelsState()),
    val providedMediaCatalogState: Flow<ProvidedMediaCatalogLoadState> =
        flowOf(ProvidedMediaCatalogLoadState.Loading),
)

class SettingsUiStateFactory
    @Inject
    constructor(
        private val assembler: SettingsUiStateAssembler,
    ) {
        internal fun observeUiState(sources: SettingsUiStateSources): Flow<SettingsUiState> =
            combine(
                SettingsUiStateFlowCombiner.observeRepositorySlice(sources),
                SettingsUiStateFlowCombiner.observeEditorSlice(sources),
                SettingsUiStateFlowCombiner.observeSearchAndSyncIndexingSlice(sources),
                SettingsUiStateFlowCombiner.observeUsageSpendSlice(sources),
                SettingsUiStateFlowCombiner.observePresenceSlice(sources),
            ) { repository, editor, searchAndSyncIndexing, usageSpendSlice, presenceSlice ->
                val usageSpendSummary = usageSpendSlice.usageSpendSummary
                val providedMonthlyUsageResult = usageSpendSlice.providedMonthlyUsageResult
                val modelPackRows = presenceSlice.modelPackRows
                val localModelPresence = presenceSlice.localModelPresence
                assembler.create(
                    SettingsUiStateCreateArgs(
                        persistedSettings = repository.persistedSettings,
                        localAssets = repository.localAssets,
                        apiAssets = repository.apiAssets,
                        ttsAssets = repository.ttsAssets,
                        liveVoiceAssets = repository.liveVoiceAssets,
                        mediaAssets = repository.mediaAssets,
                        defaultModels = repository.defaultModels,
                        authState = repository.authState,
                        entitlementState = repository.entitlementState,
                        sheetVisibility = editor.sheetVisibility,
                        memories = editor.memories,
                        feedbackText = editor.feedbackText,
                        localModelsState = editor.localModelsState,
                        apiState = editor.apiState,
                        ttsState = editor.ttsState,
                        liveVoiceState = editor.liveVoiceState,
                        mediaState = editor.mediaState,
                        searchSkillState = editor.searchSkillState,
                        assignmentsState = editor.assignmentsState,
                        deletionState = editor.deletionState,
                        memoriesState = editor.memoriesState,
                        dataControlsState = editor.dataControlsState,
                        currentTavilyApiKey = searchAndSyncIndexing.currentTavilyApiKey,
                        currentExaApiKey = searchAndSyncIndexing.currentExaApiKey,
                        currentXApiKey = searchAndSyncIndexing.currentXApiKey,
                        xSearchState = searchAndSyncIndexing.xSearchState,
                        usageSpendSummary = usageSpendSummary,
                        modelPackRows = modelPackRows,
                        syncIndexingStatus = searchAndSyncIndexing.syncIndexingStatus,
                        syncRetryRequired = searchAndSyncIndexing.syncRetryRequired,
                        isGoogleSignInInFlight = searchAndSyncIndexing.isGoogleSignInInFlight,
                        accountSwitchWipe = searchAndSyncIndexing.accountSwitchWipe,
                        localModelPresence = localModelPresence,
                        providedMonthlyUsageResult = providedMonthlyUsageResult,
                        enabledModelsState = repository.enabledModelsState,
                        enabledModelsTransient = editor.enabledModelsTransient,
                        providedRoster = repository.providedRosterData.roster,
                        providedDefaultEnabledIds = repository.providedRosterData.defaultEnabledModelIds,
                        providedCatalogState = repository.providedRosterData.catalogState,
                        byokEnabledModelsState = repository.byokEnabledModelsState,
                        localEnabledModelsState = repository.localEnabledModelsState,
                        providedMediaEnabledModelsState = repository.providedMediaEnabledModelsState,
                        providedMediaCatalogState = repository.providedMediaCatalogState,
                    ),
                )
            }

        /**
         * Destination-scoped variant (ENC-521): builds the full sources from
         * only the slices a configure destination owns. Every other slice
         * gets an inert default here, once, instead of per-destination fake
         * flows at each call site.
         */
        // ENC-1438 (LongParameterList): destination assembly inputs (persisted/api/tts/liveVoice/media asset flows, default models, auth, transient states, enabled-models slices); grouping would recreate this same input set at the sole SettingsUiStateProvider call site
        @Suppress("LongParameterList")
        internal fun observeDestinationUiState(
            persistedSettings: Flow<SettingsData>,
            apiAssets: Flow<List<ApiModelAsset>>,
            ttsAssets: Flow<List<TtsProviderAsset>>,
            liveVoiceAssets: Flow<List<LiveVoiceProviderAsset>>,
            mediaAssets: Flow<List<MediaProviderAsset>>,
            defaultModels: Flow<List<DefaultModelAssignment>>,
            authState: Flow<AuthState>,
            apiState: StateFlow<ApiProvidersTransientState>,
            ttsState: StateFlow<TtsProvidersTransientState> = MutableStateFlow(TtsProvidersTransientState()),
            liveVoiceState: StateFlow<LiveVoiceProvidersTransientState> = MutableStateFlow(LiveVoiceProvidersTransientState()),
            mediaState: StateFlow<MediaProvidersTransientState> = MutableStateFlow(MediaProvidersTransientState()),
            localModelsState: StateFlow<LocalModelsTransientState> = MutableStateFlow(LocalModelsTransientState()),
            assignmentsState: StateFlow<AssignmentDialogTransientState> = MutableStateFlow(AssignmentDialogTransientState()),
            localAssets: Flow<List<LocalModelAsset>> = flowOf(emptyList()),
            modelPackRows: Flow<List<ModelPackSettingsRow>> = flowOf(emptyList()),
            localModelPresence: Flow<Map<LocalModelId, LocalModelPresenceRow>> = flowOf(emptyMap()),
            enabledModelsState: Flow<EnabledModelsState> =
                flowOf(EnabledModelsState()),
            providedRosterData: Flow<ProvidedRosterSnapshot> =
                flowOf(ProvidedRosterSnapshot()),
            enabledModelsTransient: StateFlow<EnabledModelsTransientState> =
                MutableStateFlow(EnabledModelsTransientState()),
            byokEnabledModelsState: Flow<ByokEnabledModelsState> =
                flowOf(ByokEnabledModelsState()),
            localEnabledModelsState: Flow<LocalEnabledModelsState> =
                flowOf(LocalEnabledModelsState()),
            providedMediaEnabledModelsState: Flow<ProvidedMediaEnabledModelsState> =
                flowOf(ProvidedMediaEnabledModelsState()),
            providedMediaCatalogState: Flow<ProvidedMediaCatalogLoadState> =
                flowOf(ProvidedMediaCatalogLoadState.Loading),
            searchSkillState: StateFlow<SearchSkillTransientState>,
            deletionState: StateFlow<DeletionTransientState>,
            currentTavilyApiKey: StateFlow<String>,
            currentExaApiKey: StateFlow<String>,
        ): Flow<SettingsUiState> =
            observeUiState(
                SettingsUiStateSources(
                    persistedSettings = persistedSettings,
                    localAssets = localAssets,
                    apiAssets = apiAssets,
                    ttsAssets = ttsAssets,
                    liveVoiceAssets = liveVoiceAssets,
                    mediaAssets = mediaAssets,
                    defaultModels = defaultModels,
                    authState = authState,
                    sheetVisibility = MutableStateFlow(SheetVisibilityState()),
                    memories = flowOf(emptyList()),
                    feedbackText = MutableStateFlow(""),
                    localModelsState = localModelsState,
                    apiState = apiState,
                    ttsState = ttsState,
                    liveVoiceState = liveVoiceState,
                    mediaState = mediaState,
                    searchSkillState = searchSkillState,
                    assignmentsState = assignmentsState,
                    deletionState = deletionState,
                    memoriesState = MutableStateFlow(MemoriesTransientState()),
                    dataControlsState = MutableStateFlow(DataControlsTransientState()),
                    currentTavilyApiKey = currentTavilyApiKey,
                    currentExaApiKey = currentExaApiKey,
                    currentXApiKey = MutableStateFlow(""),
                    xSearchState = MutableStateFlow(XSearchTransientState()),
                    usageSpendSummary = flowOf(zeroUsageSpendSummary()),
                    modelPackRows = modelPackRows,
                    localModelPresence = localModelPresence,
                    enabledModelsState = enabledModelsState,
                    providedRosterData = providedRosterData,
                    enabledModelsTransient = enabledModelsTransient,
                    byokEnabledModelsState = byokEnabledModelsState,
                    localEnabledModelsState = localEnabledModelsState,
                    providedMediaEnabledModelsState = providedMediaEnabledModelsState,
                    providedMediaCatalogState = providedMediaCatalogState,
                ),
            )

        internal fun create(args: SettingsUiStateCreateArgs): SettingsUiState = assembler.create(args)
    }

private fun zeroUsageSpendSummary(): UsageSpendSummary =
    UsageSpendSummary(
        period = UsagePeriod.LIFETIME,
        periodStartUtcMs = null,
        periodEndUtcMs = null,
        totalCostUsd = BigDecimal.ZERO,
        telemetryBackedTurnCount = 0,
        missingCostTurnCount = 0,
        providerBreakdown = emptyList(),
    )
