package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType

@Immutable
data class StoredMemory(
    val id: String = "",
    val text: String = "",
    val category: MemoryCategoryUi = MemoryCategoryUi.PREFERENCES,
)

@Immutable
data class UserProfileUi(
    val uid: String,
    val displayName: String?,
    val email: String?,
    val photoUrl: String?,
)

@Immutable
sealed interface AuthStateUi {
    data object Unauthenticated : AuthStateUi

    data class Authenticated(
        val user: UserProfileUi,
    ) : AuthStateUi

    data class Error(
        val message: String,
    ) : AuthStateUi

    data object Loading : AuthStateUi
}

/**
 * Subscription row state for the account area. Carries presentation strings only, never domain
 * types: the factory/assembler layer maps [com.browntowndev.enclave.domain.model.entitlement.EntitlementState]
 * into this model.
 */
@Immutable
sealed interface SubscriptionUiState {
    data class Subscribed(
        val expiryLabel: String?,
    ) : SubscriptionUiState

    data object NotSubscribed : SubscriptionUiState

    data object Error : SubscriptionUiState

    data object Hidden : SubscriptionUiState
}

@Immutable
data class SettingsUiState(
    val home: SettingsHomeUiState = SettingsHomeUiState(),
    val customization: CustomizationUiState = CustomizationUiState(),
    val dataControls: DataControlsUiState = DataControlsUiState(),
    val memories: MemoriesUiState = MemoriesUiState(),
    val feedback: FeedbackUiState = FeedbackUiState(),
    val usageSpend: UsageSpendSheetUiState = UsageSpendSheetUiState(yourKeysRows = emptyList()),
    val localModelsSheet: LocalModelsSheetUiState = LocalModelsSheetUiState(),
    val localModelEditor: LocalModelEditorUiState = LocalModelEditorUiState(),
    val apiProvidersSheet: ApiProvidersSheetUiState = ApiProvidersSheetUiState(),
    val apiProviderEditor: ApiProviderEditorUiState = ApiProviderEditorUiState(),
    val searchSkillEditor: SearchSkillEditorUiState = SearchSkillEditorUiState(),
    val xSearchEditor: XSearchEditorUiState = XSearchEditorUiState(),
    val ttsProvidersSheet: TtsProvidersSheetUiState = TtsProvidersSheetUiState(),
    val ttsProviderEditor: TtsProviderEditorUiState = TtsProviderEditorUiState(),
    val liveVoiceProvidersSheet: LiveVoiceProvidersSheetUiState = LiveVoiceProvidersSheetUiState(),
    val liveVoiceProviderEditor: LiveVoiceProviderEditorUiState = LiveVoiceProviderEditorUiState(),
    val mediaProvidersSheet: MediaProvidersSheetUiState = MediaProvidersSheetUiState(),
    val mediaProviderEditor: MediaProviderEditorUiState = MediaProviderEditorUiState(),
    val assignments: ModelAssignmentsUiState = ModelAssignmentsUiState(),
    val enabledModels: EnabledModelsUiState = EnabledModelsUiState(),
    val deletion: DeletionFlowUiState = DeletionFlowUiState(),
    val vaultReauthSheet: VaultReauthSheetState = VaultReauthSheetState.Hidden,
    val currentApiKey: String = "",
)

/**
 * Drives the post-Settings-sign-in re-auth bottom sheet. Sign-in alone is not enough to start
 * cloud sync — the user must also re-enter their vault password so we can reconcile local and
 * cloud DEKs before the Firestore listener spins up.
 *
 *  - [Hidden] — no sheet shown; default.
 *  - [EnterPassword] — sheet visible, awaiting user password. Carries any inline error
 *    message (e.g. "Incorrect Vault Password") and an `isUnlocking` flag for the spinner.
 *  - [ConfirmClobber] — local and cloud DEKs differ; the user must explicitly accept the
 *    destructive clobber via the dialog overlaid on top of the sheet.
 */
sealed interface VaultReauthSheetState {
    data object Hidden : VaultReauthSheetState

    @Immutable
    data class EnterPassword(
        val errorMessage: String? = null,
        val isUnlocking: Boolean = false,
    ) : VaultReauthSheetState

    @Immutable
    data class ConfirmClobber(
        val isReconciling: Boolean = false,
    ) : VaultReauthSheetState
}

@Immutable
sealed interface SyncIndexingStatusUi {
    data object Idle : SyncIndexingStatusUi

    data class Running(
        val label: String,
        val progressFraction: Float? = null,
    ) : SyncIndexingStatusUi

    data class Failed(
        val message: String,
    ) : SyncIndexingStatusUi
}

@Immutable
enum class AccountPresenceUi {
    NO_ACCOUNT,
    SIGNED_IN,
}

@Immutable
data class SettingsHomeUiState(
    val theme: AppThemeUi = AppThemeUi.SYSTEM,
    val hapticResponse: Boolean = true,
    val backgroundInferenceEnabled: Boolean = true,
    val transcriptionMode: TranscriptionModeUi = TranscriptionModeUi.LOCAL,
    val dictationStyle: DictationStyleUi = DictationStyleUi.RAW,
    val auth: AuthStateUi = AuthStateUi.Loading,
    val accountPresence: AccountPresenceUi = AccountPresenceUi.NO_ACCOUNT,
    val subscription: SubscriptionUiState = SubscriptionUiState.Hidden,
    val isLocalModelsSheetOpen: Boolean = false,
    val isApiProvidersSheetOpen: Boolean = false,
    val isDataControlsSheetOpen: Boolean = false,
    val isMemoriesSheetOpen: Boolean = false,
    val isFeedbackSheetOpen: Boolean = false,
    val isUsageSpendSheetOpen: Boolean = false,
    val isVisionSettingsSheetOpen: Boolean = false,
    val isTtsProvidersSheetOpen: Boolean = false,
    val isLiveVoiceProvidersSheetOpen: Boolean = false,
    val isMediaProvidersSheetOpen: Boolean = false,
    val isSearchSkillSheetOpen: Boolean = false,
    val isOssLicensesSheetOpen: Boolean = false,
    val isTosSheetOpen: Boolean = false,
    val searchSkillTabIndex: Int = 0,
    val syncIndexingStatus: SyncIndexingStatusUi = SyncIndexingStatusUi.Idle,
)

@Immutable
data class CustomizationUiState(
    val isSheetOpen: Boolean = false,
    val enabled: Boolean = true,
    val selectedPromptOption: SystemPromptOptionUi = SystemPromptOptionUi.CONCISE,
    val customPromptText: String = "",
)

@Immutable
sealed interface DataControlsPendingAction {
    data object DeleteChats : DataControlsPendingAction

    data object DeleteMedia : DataControlsPendingAction

    data object DeleteMemories : DataControlsPendingAction

    data object DeleteArtifacts : DataControlsPendingAction

    data object DeleteAccount : DataControlsPendingAction
}

@Immutable
data class DataControlsUiState(
    val isSheetOpen: Boolean = false,
    val canDeleteAccount: Boolean = false,
    val allowMemories: Boolean = true,
    val automaticErrorTrackingEnabled: Boolean = false,
    val pendingAction: DataControlsPendingAction? = null,
    val isDeleting: Boolean = false,
    val deleteError: String? = null,
)

@Immutable
data class DataControlsActions(
    val onDismiss: () -> Unit,
    val onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    val onRequestDeleteAllChats: () -> Unit,
    val onConfirmDeleteAllChats: () -> Unit,
    val onRequestDeleteAllMedia: () -> Unit,
    val onConfirmDeleteAllMedia: () -> Unit,
    val onRequestDeleteAllMemories: () -> Unit,
    val onConfirmDeleteAllMemories: () -> Unit,
    val onRequestDeleteAllArtifacts: () -> Unit,
    val onConfirmDeleteAllArtifacts: () -> Unit,
    val onRequestDeleteAccount: () -> Unit,
    val onConfirmDeleteAccount: () -> Unit,
    val onDismissConfirmation: () -> Unit,
)

@Immutable
data class MemoriesUiState(
    val isSheetOpen: Boolean = false,
    val memories: List<StoredMemory> = emptyList(),
    val memoryDraft: StoredMemory? = null,
    val isEditing: Boolean = false,
)

@Immutable
data class FeedbackUiState(
    val isSheetOpen: Boolean = false,
    val feedbackText: String = "",
)

enum class OptionalPackStatusUi {
    NOT_CHOSEN,
    DECLINED,
    CHOSEN,
    DOWNLOADED,
    FAILED,
}

@Immutable
data class ModelPackUi(
    val packId: String,
    val displayName: String,
    val completenessLabel: String,
    val installedCount: Int,
    val totalCount: Int,
    val showDownloadAction: Boolean,
    val isDiffusionSoftDeleted: Boolean,
    val disabledReason: String? = null,
    val isEligible: Boolean = true,
    val status: OptionalPackStatusUi = OptionalPackStatusUi.NOT_CHOSEN,
    val statusLabel: String? = null,
)

@Immutable
data class LocalModelsSheetUiState(
    val isVisible: Boolean = false,
    val modelPacks: List<ModelPackUi> = emptyList(),
    val models: List<LocalModelAssetUi> = emptyList(),
    val availableDownloads: List<LocalModelAssetUi> = emptyList(),
    val selectedAsset: LocalModelAssetUi? = null,
)

@Immutable
data class LocalModelEditorUiState(
    val selectedAsset: LocalModelAssetUi? = null,
    val configDraft: LocalModelConfigUi? = null,
)

@Immutable
data class ApiProvidersSheetUiState(
    val isVisible: Boolean = false,
    val assets: List<ApiModelAssetUi> = emptyList(),
    val selectedAsset: ApiModelAssetUi? = null,
)

@Immutable
data class TtsProvidersSheetUiState(
    val isVisible: Boolean = false,
    val assets: List<TtsProviderAssetUi> = emptyList(),
    val selectedAsset: TtsProviderAssetUi? = null,
    /**
     * Picker-only combined TTS list (ENC-1158): [assets] plus the
     * synthetic Provided TTS entry when signed in, assembled in
     * `SettingsUiStateAssembler`. The synthetic entry stays out of
     * [assets] so the BYOK manage/edit sheet never tries to edit a
     * credential-less synthetic row.
     */
    val pickerAssets: List<TtsProviderAssetUi> = emptyList(),
)

@Immutable
data class TtsProviderEditorUiState(
    val isEditing: Boolean = false,
    val assetDraft: TtsProviderAssetUi? = null,
    val selectedReusableCredential: ReusableApiCredentialUi? = null,
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
)

@Immutable
data class LiveVoiceProvidersSheetUiState(
    val isVisible: Boolean = false,
    val assets: List<LiveVoiceProviderAssetUi> = emptyList(),
    val selectedAsset: LiveVoiceProviderAssetUi? = null,
)

@Immutable
data class LiveVoiceProviderEditorUiState(
    val isEditing: Boolean = false,
    val assetDraft: LiveVoiceProviderAssetUi? = null,
    val selectedReusableCredential: ReusableApiCredentialUi? = null,
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
)

@Immutable
data class MediaProvidersSheetUiState(
    val isVisible: Boolean = false,
    val assets: List<MediaProviderAssetUi> = emptyList(),
    val selectedAsset: MediaProviderAssetUi? = null,
)

@Immutable
data class MediaProviderEditorUiState(
    val isEditing: Boolean = false,
    val assetDraft: MediaProviderAssetUi? = null,
    val selectedReusableCredential: ReusableApiCredentialUi? = null,
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
)

@Immutable
data class ApiProviderEditorUiState(
    val assetDraft: ApiModelAssetUi? = null,
    val selectedReusableCredential: ReusableApiCredentialUi? = null,
    val presetDraft: ApiModelConfigUi? = null,
    val parameterSupport: ApiModelParameterSupportUi = ApiModelParameterSupportUi.DEFAULT,
    val discovery: ApiModelDiscoveryUiState = ApiModelDiscoveryUiState(),
    val connectionTestStatus: ApiConnectionTestStatus = ApiConnectionTestStatus.IDLE,
    val vaultEnrollmentApplies: Boolean = false,
    val vaultSaveError: String? = null,
    val isSavingCredentials: Boolean = false,
    val isOpenRouterProvidersSheetOpen: Boolean = false,
    val openRouterEndpointsState: OpenRouterEndpointsUiState = OpenRouterEndpointsUiState(),
)

@Immutable
data class SearchSkillEditorUiState(
    val isEditing: Boolean = false,
    val enabled: Boolean = false,
    val selectedProvider: SearchProviderUi = SearchProviderUi.TAVILY,
    val tavilyKeyPresent: Boolean = false,
    val exaKeyPresent: Boolean = false,
    val currentTavilyApiKey: String = "",
    val currentExaApiKey: String = "",
    val showSwitchAlert: Boolean = true,
)

@Immutable
data class XSearchEditorUiState(
    val enabled: Boolean = false,
    val apiKeyPresent: Boolean = false,
    val currentApiKey: String = "",
)

@Immutable
data class ModelAssignmentsUiState(
    val assignments: List<DefaultModelAssignmentUi> = emptyList(),
    val isDialogOpen: Boolean = false,
    val editingSlot: ModelTypeUi? = null,
    /** Provided catalog candidates for [editingSlot], computed outside composition (ENC-1154 F6). */
    val providedAssets: List<com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi> = emptyList(),
    /** Gated preselection: non-null only when the current Provided id is visible in [providedAssets]. */
    val selectedProvidedModelId: String? = null,
    /**
     * Enabled Fal picker rows for the three media role sheets (ENC-1315),
     * computed outside composition by the Model Configuration ViewModel.
     * Rows without a preset carry a synthetic `media-picker:` id.
     */
    val mediaPickerAssets: List<com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi> =
        emptyList(),
    /** Role-named save failure rendered inside the open sheet (ENC-1311). */
    val dialogErrorMessage: String? = null,
)

/** Sort choices for the Enabled Models list (ENC-644). */
@Immutable
enum class EnabledModelsSortUi(
    /** Direction a field starts in when newly picked from the sort sheet (ENC-1075). */
    val defaultDirection: EnabledModelsSortDirectionUi,
) {
    NAME(EnabledModelsSortDirectionUi.ASCENDING),
    PRICE(EnabledModelsSortDirectionUi.ASCENDING),
    CONTEXT(EnabledModelsSortDirectionUi.DESCENDING),
    CATEGORY(EnabledModelsSortDirectionUi.ASCENDING),
    ;

    /** The option this field selects at its [defaultDirection]. */
    val defaultOption: EnabledModelsSortOptionUi
        get() =
            EnabledModelsSortOptionUi.entries.first { option ->
                option.sort == this && option.direction == defaultDirection
            }
}

/** Sort fields available for each Enabled Models source tab. */
internal fun allowedEnabledModelsSortFields(sourceTab: EnabledModelsSourceTabUi): List<EnabledModelsSortUi> =
    when (sourceTab) {
        EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
        EnabledModelsSourceTabUi.BYOK,
        -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.PRICE, EnabledModelsSortUi.CONTEXT)
        EnabledModelsSourceTabUi.LOCAL -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.CONTEXT)
        EnabledModelsSourceTabUi.MEDIA -> listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.CATEGORY)
    }

/** Sort direction for the Enabled Models list (ENC-1075). */
@Immutable
enum class EnabledModelsSortDirectionUi {
    ASCENDING,
    DESCENDING,
}

/**
 * One sort choice for the Enabled Models list (ENC-1075): field and
 * direction travel together, modeled on `ProviderSortOption`. [label] is
 * the sort-sheet row text; [fieldLabel] is the chip text ("Sort: Name").
 */
@Immutable
enum class EnabledModelsSortOptionUi(
    val sort: EnabledModelsSortUi,
    val direction: EnabledModelsSortDirectionUi,
    val label: String,
) {
    NAME_ASCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.ASCENDING, "Name ascending"),
    NAME_DESCENDING(EnabledModelsSortUi.NAME, EnabledModelsSortDirectionUi.DESCENDING, "Name descending"),
    PRICE_ASCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.ASCENDING, "Price ascending"),
    PRICE_DESCENDING(EnabledModelsSortUi.PRICE, EnabledModelsSortDirectionUi.DESCENDING, "Price descending"),
    CONTEXT_ASCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.ASCENDING, "Context ascending"),
    CONTEXT_DESCENDING(EnabledModelsSortUi.CONTEXT, EnabledModelsSortDirectionUi.DESCENDING, "Context descending"),
    CATEGORY_ASCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.ASCENDING, "Category ascending"),
    CATEGORY_DESCENDING(EnabledModelsSortUi.CATEGORY, EnabledModelsSortDirectionUi.DESCENDING, "Category descending"),
    ;

    val fieldLabel: String
        get() =
            when (sort) {
                EnabledModelsSortUi.NAME -> "Name"
                EnabledModelsSortUi.PRICE -> "Price"
                EnabledModelsSortUi.CONTEXT -> "Context"
                EnabledModelsSortUi.CATEGORY -> "Category"
            }

    /** Same field, opposite direction (the sort sheet's tap-to-flip, ENC-1075). */
    val flipped: EnabledModelsSortOptionUi
        get() = entries.first { it.sort == sort && it.direction != direction }
}

/** One row in the Enabled Models section. Presentation strings only (ENC-644). */
@Immutable
data class EnabledModelUi(
    val id: String,
    val displayName: String,
    val lab: String,
    val priceLabel: String,
    val contextLabel: String,
    val capabilityLabel: String,
    val isEnabled: Boolean,
    val assignedSlotLabels: List<String> = emptyList(),
    /** True when every catalog endpoint is known down (ENC-1077, Provided rows only). */
    val allProvidersDown: Boolean = false,
    /** True when every live endpoint requires data collection (ENC-1306, Provided rows only). */
    val requiresDataCollection: Boolean = false,
    /** Media category chip text (e.g. "Text to image"); blank for non-media rows. */
    val categoryLabel: String = "",
    /** 1-based rank badge when displayed inside the Trending section. */
    val trendingRank: Int? = null,
)

/** Explicit state of the server-side Fal search section on the Media tab. */
@Immutable
enum class MediaSearchStatusUi {
    IDLE,
    LOADING,
    LOADED,
    BACKOFF,
    FAILED,
}

@Immutable
data class MediaSearchUiState(
    val query: String = "",
    val category: String? = null,
    val statusFilter: String = MEDIA_STATUS_ACTIVE,
    val status: MediaSearchStatusUi = MediaSearchStatusUi.IDLE,
    val results: List<EnabledModelUi> = emptyList(),
    val message: String? = null,
)

/** Explicit catalog load state shown on Enabled Models (ENC-1081). */
@Immutable
enum class EnabledModelsCatalogStatusUi {
    LOADING,
    SIGNED_OUT,
    LOADED,
    FAILED,
}

/** Source filter tab inside Enabled Models (ENC-1157), matching the model picker order. */
@Immutable
enum class EnabledModelsSourceTabUi(
    val label: String,
) {
    ENCLAVE_CLOUD("Cloud"),
    BYOK("BYOK"),
    LOCAL("Local"),
    MEDIA("Media"),
}

/** Enabled Models section state (ENC-644, ENC-1081). [models] is already filtered and sorted. */
@Immutable
data class EnabledModelsUiState(
    val accountPresence: AccountPresenceUi = AccountPresenceUi.NO_ACCOUNT,
    val sourceTab: EnabledModelsSourceTabUi = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
    val catalogStatus: EnabledModelsCatalogStatusUi = EnabledModelsCatalogStatusUi.LOADING,
    val builtAtMillis: Long? = null,
    val searchQuery: String = "",
    val selectedLabs: Set<String> = emptySet(),
    val labs: List<String> = emptyList(),
    /** True hides Provided models with no usable provider (ENC-1075). */
    val availableOnly: Boolean = false,
    /** True shows enabled models only, in every source tab (ENC-1159). */
    val enabledOnly: Boolean = false,
    val sortOption: EnabledModelsSortOptionUi = EnabledModelsSortOptionUi.NAME_ASCENDING,
    val models: List<EnabledModelUi> = emptyList(),
    val enabledCount: Int = 0,
    val totalCount: Int = 0,
    val providedEnabledCount: Int = 0,
    val providedTotalCount: Int = 0,
    val blockedMessage: String? = null,
    /** OpenRouter BYOK subsection rows (ENC-1045); [EnabledModelUi.id] is the API configuration id. */
    val byokModels: List<EnabledModelUi> = emptyList(),
    /** Local subsection rows (ENC-1045); [EnabledModelUi.id] is the local configuration id. */
    val localModels: List<EnabledModelUi> = emptyList(),
    val byokEnabledCount: Int = 0,
    val byokTotalCount: Int = 0,
    val localEnabledCount: Int = 0,
    val localTotalCount: Int = 0,
    /** Provided media (live Fal catalog) rows (ENC-1158); [EnabledModelUi.id] is the Fal model id. */
    val mediaModels: List<EnabledModelUi> = emptyList(),
    val mediaEnabledCount: Int = 0,
    val mediaTotalCount: Int = 0,
    /** Fal catalog load state for the Media tab (ENC-1158). */
    val mediaCatalogStatus: EnabledModelsCatalogStatusUi = EnabledModelsCatalogStatusUi.LOADING,
    /** Pinned enabled rows displayed above Trending/Browse per source. */
    val enabledModels: List<EnabledModelUi> = emptyList(),
    val trendingModels: List<EnabledModelUi> = emptyList(),
    val byokEnabledModels: List<EnabledModelUi> = emptyList(),
    val localEnabledModels: List<EnabledModelUi> = emptyList(),
    val mediaEnabledModels: List<EnabledModelUi> = emptyList(),
    val mediaTrendingModels: List<EnabledModelUi> = emptyList(),
    val mediaSearch: MediaSearchUiState = MediaSearchUiState(),
)

@Immutable
data class DeletionFlowUiState(
    val showLastModelAlert: Boolean = false,
    val pendingTarget: PendingDeletionTarget? = null,
    val modelTypesNeedingReassignment: List<ModelTypeUi> = emptyList(),
    val reassignmentOptions: List<ReassignmentOptionUi> = emptyList(),
)

sealed interface PendingDeletionTarget {
    data class LocalModelAsset(
        val id: String,
    ) : PendingDeletionTarget

    data class LocalModelPreset(
        val id: String,
    ) : PendingDeletionTarget

    data class ApiProvider(
        val id: String,
    ) : PendingDeletionTarget

    data class ApiPreset(
        val id: String,
    ) : PendingDeletionTarget

    data class ModelPack(
        val packId: String,
    ) : PendingDeletionTarget
}

internal fun ModelDeletionTarget.toUi(): PendingDeletionTarget =
    when (this) {
        is ModelDeletionTarget.LocalModelAsset -> PendingDeletionTarget.LocalModelAsset(id.value)
        is ModelDeletionTarget.LocalModelPreset -> PendingDeletionTarget.LocalModelPreset(id.value)
        is ModelDeletionTarget.ApiProvider -> PendingDeletionTarget.ApiProvider(id.value)
        is ModelDeletionTarget.ApiPreset -> PendingDeletionTarget.ApiPreset(id.value)
        is ModelDeletionTarget.ModelPack -> PendingDeletionTarget.ModelPack(packId)
    }

@Immutable
data class ReassignmentOptionUi(
    val configId: String? = null,
    val mediaProviderId: String? = null,
    val displayName: String,
    val source: ModelSourceUi,
    val providerName: String? = null,
    val apiCredentialsId: String? = null,
    val localModelId: String? = null,
)

@Immutable
data class DefaultModelAssignmentUi(
    val modelType: ModelTypeUi,
    val source: ModelSourceUi,
    val currentModelName: String,
    val displayLabel: String,
    val providerName: String? = null,
    val presetName: String? = null,
    val modelId: String? = null,
    val isMultimodal: Boolean = false,
)

@Immutable
internal data class AssignmentRowDisplay(
    val presetName: String,
    val providerName: String? = null,
    val modelName: String? = null,
)

private fun String.isReadableAssignmentLabel(): Boolean = isNotBlank() && this != "None Assigned"

private fun String?.toReadableAssignmentLabel(): String? = this?.takeIf { it.isReadableAssignmentLabel() }

private val MEDIA_ASSIGNMENT_TYPES =
    setOf(
        ModelTypeUi.IMAGE_GENERATION,
        ModelTypeUi.IMAGE_EDIT,
        ModelTypeUi.VIDEO_GENERATION,
        ModelTypeUi.IMAGE_TO_VIDEO,
        ModelTypeUi.MUSIC_GENERATION,
    )

/**
 * Model Role Assignment card body: preset name, provider, then catalog/base model id.
 * Mapping differs by source (API preset vs local config vs media/TTS provider).
 */
internal val DefaultModelAssignmentUi.assignmentRowDisplay: AssignmentRowDisplay
    get() {
        if (currentModelName == "None Assigned") {
            return AssignmentRowDisplay(presetName = currentModelName)
        }
        return when (source) {
            ModelSourceUi.ON_DEVICE ->
                AssignmentRowDisplay(
                    presetName = presetName.toReadableAssignmentLabel() ?: currentModelName,
                    providerName = providerName ?: "Local",
                    modelName = currentModelName.toReadableAssignmentLabel(),
                )
            ModelSourceUi.PROVIDED ->
                AssignmentRowDisplay(
                    presetName = presetName.toReadableAssignmentLabel() ?: currentModelName,
                    providerName = providerName ?: PROVIDED_PROVIDER_LABEL,
                    modelName = modelId.toReadableAssignmentLabel() ?: currentModelName.toReadableAssignmentLabel(),
                )
            ModelSourceUi.API ->
                when (modelType) {
                    in MEDIA_ASSIGNMENT_TYPES ->
                        AssignmentRowDisplay(
                            presetName = currentModelName.toReadableAssignmentLabel() ?: currentModelName,
                            providerName = providerName,
                            modelName = presetName.toReadableAssignmentLabel(),
                        )
                    ModelTypeUi.TTS,
                    ModelTypeUi.LIVE_VOICE,
                    ->
                        AssignmentRowDisplay(
                            presetName = currentModelName.toReadableAssignmentLabel() ?: currentModelName,
                            providerName = providerName,
                            modelName = presetName.toReadableAssignmentLabel(),
                        )
                    else ->
                        AssignmentRowDisplay(
                            presetName = presetName.toReadableAssignmentLabel() ?: currentModelName,
                            providerName = providerName,
                            modelName = modelId.toReadableAssignmentLabel(),
                        )
                }
        }
    }

internal val ModelType.displayLabel: String
    get() =
        when (this) {
            ModelType.MAIN -> "Synthesis"
            ModelType.DEFAULT -> "Default"
            ModelType.VISION -> "Vision (API)"
            ModelType.TTS -> "Text-to-Speech"
            ModelType.LIVE_VOICE -> "Live Voice"
            ModelType.IMAGE_GENERATION -> "Image Generation"
            ModelType.IMAGE_EDIT -> "Image Edit"
            ModelType.VIDEO_GENERATION -> "Video Generation"
            ModelType.IMAGE_TO_VIDEO -> "Image to Video"
            ModelType.MUSIC_GENERATION -> "Music Generation"
            ModelType.DRAFT_ONE -> "Draft 1"
            ModelType.DRAFT_TWO -> "Draft 2"
            ModelType.FINAL_SYNTHESIS -> "Final Refinement"
            ModelType.UNASSIGNED -> "Unassigned"
        }

internal val ModelType.description: String
    get() =
        when (this) {
            ModelType.MAIN -> "The primary model responsible for synthesizing the draft content into a cohesive response."
            ModelType.DEFAULT ->
                "A lightweight, efficient model for quick, non-reasoning responses."
            ModelType.VISION -> "A dedicated API vision model that acts as the chat's eyes for image inspection."
            ModelType.TTS -> "Synthesize text responses into natural-sounding speech."
            ModelType.LIVE_VOICE -> "Realtime speech-to-speech voice conversation."
            ModelType.IMAGE_GENERATION -> "Generate images from text prompts."
            ModelType.IMAGE_EDIT -> "Edit or transform images using a reference image."
            ModelType.VIDEO_GENERATION -> "Generate videos from text prompts."
            ModelType.IMAGE_TO_VIDEO -> "Animate a reference image into video."
            ModelType.MUSIC_GENERATION -> "Generate music from text prompts."
            ModelType.DRAFT_ONE -> "Generates the initial analytical draft for the Council pipeline."
            ModelType.DRAFT_TWO -> "Produces a secondary creative draft for the Council pipeline."
            ModelType.FINAL_SYNTHESIS -> "Polishes and refines the synthesized content for a professional final output."
            ModelType.UNASSIGNED -> "A model that is downloaded but not currently assigned to a specific engine role."
        }

/**
 * Robust mock data provider for Settings UI Previews.
 */
object MockSettingsData {
    val localModels =
        listOf(
            LocalModelAssetUi(
                metadataId = "1",
                huggingFaceModelName = "meta-llama/Meta-Llama-3-8B-Instruct",
                friendlyName = "Meta Llama 3 8B Instruct",
                providerName = "meta-llama",
                format = MODEL_FORMAT_GGUF,
                remoteFileName = "Meta-Llama-3-8B-Instruct-Q4_K_M.gguf",
                sizeInBytes = 4_920_000_000L,
                configurations =
                    listOf(
                        LocalModelConfigUi(
                            id = "cfg-1",
                            localModelId = "1",
                            displayName = "Default",
                            temperature = 0.7,
                        ),
                        LocalModelConfigUi(
                            id = "cfg-2",
                            localModelId = "1",
                            displayName = "Creative",
                            temperature = 1.2,
                        ),
                        LocalModelConfigUi(
                            id = "cfg-3",
                            localModelId = "1",
                            displayName = "Precise",
                            temperature = 0.1,
                        ),
                    ),
                isMultimodal = true,
            ),
            LocalModelAssetUi(
                metadataId = "2",
                huggingFaceModelName = "google/gemma-2-9b-it",
                friendlyName = "gemma 2 9b it",
                providerName = "google",
                format = MODEL_FORMAT_GGUF,
                remoteFileName = "gemma-2-9b-it-Q4_K_M.gguf",
                sizeInBytes = 5_400_000_000L,
                configurations =
                    listOf(
                        LocalModelConfigUi(
                            id = "cfg-4",
                            localModelId = "2",
                            displayName = "Standard",
                            temperature = 0.8,
                        ),
                    ),
            ),
        )

    val apiModels =
        listOf(
            ApiModelAssetUi(
                credentialsId = "1",
                displayName = "GPT-4o",
                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                baseUrl = null,
                credentialAlias = "OpenAI Primary",
                configurations =
                    listOf(
                        ApiModelConfigUi(
                            id = "cfg-1",
                            credentialsId = "1",
                            modelId = "gpt-4o",
                            isMultimodal = true,
                            displayName = "Balanced",
                            temperature = 0.7,
                        ),
                        ApiModelConfigUi(
                            id = "cfg-2",
                            credentialsId = "1",
                            modelId = "gpt-4o",
                            isMultimodal = true,
                            displayName = "Creative",
                            temperature = 1.0,
                        ),
                    ),
            ),
            ApiModelAssetUi(
                credentialsId = "2",
                displayName = "Claude 3.5 Sonnet",
                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.ANTHROPIC,
                baseUrl = null,
                credentialAlias = "Anthropic Work",
                configurations =
                    listOf(
                        ApiModelConfigUi(
                            id = "cfg-3",
                            credentialsId = "2",
                            modelId = "claude-3-5-sonnet-20240620",
                            isMultimodal = true,
                            displayName = "Standard",
                            temperature = 0.7,
                        ),
                    ),
            ),
            ApiModelAssetUi(
                credentialsId = "3",
                displayName = "OpenRouter GPT-5.2",
                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENROUTER,
                baseUrl = ApiProvider.OPENROUTER.defaultBaseUrl(),
                credentialAlias = "OpenRouter",
                configurations =
                    listOf(
                        ApiModelConfigUi(
                            id = "cfg-4",
                            credentialsId = "3",
                            modelId = "openai/gpt-5.2",
                            isMultimodal = true,
                            displayName = "Reliability",
                            temperature = 0.3,
                            openRouterRouting = OpenRouterRoutingConfigurationUi(),
                        ),
                    ),
            ),
        )

    val defaultAssignments =
        listOf(
            DefaultModelAssignmentUi(ModelTypeUi.MAIN, ModelSourceUi.API, "GPT-4o (Balanced)", "Synthesis", "OpenAI", isMultimodal = true),
            DefaultModelAssignmentUi(ModelTypeUi.DEFAULT, ModelSourceUi.ON_DEVICE, "Llama 3 8B (Default)", "Default", isMultimodal = true),
            DefaultModelAssignmentUi(
                ModelTypeUi.VISION,
                ModelSourceUi.API,
                "Claude 3.5 Sonnet (Standard)",
                "Vision (API)",
                "Anthropic",
                isMultimodal = true,
            ),
            DefaultModelAssignmentUi(
                ModelTypeUi.TTS,
                ModelSourceUi.API,
                "Default OpenAI TTS",
                "Text-to-Speech",
                "OpenAI",
                presetName = "alloy",
            ),
            DefaultModelAssignmentUi(
                ModelTypeUi.LIVE_VOICE,
                ModelSourceUi.API,
                "Gemini Live",
                "Live Voice",
                "Google",
                presetName = "Puck",
            ),
        )

    val baseUiState =
        SettingsUiState(
            home =
                SettingsHomeUiState(
                    theme = AppThemeUi.SYSTEM,
                    accountPresence = AccountPresenceUi.SIGNED_IN,
                ),
            memories =
                MemoriesUiState(
                    memories =
                        listOf(
                            StoredMemory("1", "User prefers concise answers."),
                            StoredMemory("2", "User is a senior software engineer."),
                        ),
                ),
            localModelsSheet = LocalModelsSheetUiState(models = localModels),
            apiProvidersSheet = ApiProvidersSheetUiState(assets = apiModels),
            ttsProvidersSheet =
                TtsProvidersSheetUiState(
                    assets =
                        listOf(
                            TtsProviderAssetUi(
                                id = "tts-1",
                                displayName = "Default OpenAI TTS",
                                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                voiceName = "alloy",
                            ),
                        ),
                    pickerAssets =
                        listOf(
                            TtsProviderAssetUi(
                                id = "tts-1",
                                displayName = "Default OpenAI TTS",
                                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                voiceName = "alloy",
                            ),
                        ),
                ),
            liveVoiceProvidersSheet =
                LiveVoiceProvidersSheetUiState(
                    assets =
                        listOf(
                            LiveVoiceProviderAssetUi(
                                id = "lv-1",
                                displayName = "Gemini Live",
                                provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.GOOGLE,
                                voiceName = "Puck",
                            ),
                        ),
                ),
            searchSkillEditor =
                SearchSkillEditorUiState(
                    isEditing = false,
                    enabled = false,
                    selectedProvider = SearchProviderUi.TAVILY,
                    tavilyKeyPresent = false,
                    exaKeyPresent = false,
                    currentTavilyApiKey = "",
                    currentExaApiKey = "",
                    showSwitchAlert = true,
                ),
            xSearchEditor =
                XSearchEditorUiState(
                    enabled = false,
                    apiKeyPresent = false,
                    currentApiKey = "",
                ),
            assignments = ModelAssignmentsUiState(assignments = defaultAssignments),
        )
}

@Immutable
enum class UsagePeriodUi {
    LIFETIME,
    CURRENT_MONTH,
}

@Immutable
data class UsageSpendProviderRowUi(
    val providerLabel: String,
    val costLabel: String,
    val turnCount: Int,
    val activityLabel: String,
    val secondaryLabel: String,
)

@Immutable
data class UsageSpendSheetUiState(
    val isVisible: Boolean = false,
    val selectedPeriod: UsagePeriodUi = UsagePeriodUi.LIFETIME,
    val totalCostLabel: String = "",
    val providerRows: List<UsageSpendProviderRowUi> = emptyList(),
    val yourKeysRows: List<UsageSpendProviderRowUi>,
    val emptyMessage: String? = null,
    val missingCostTurnsLabel: String? = null,
    val providedUsage: ProvidedUsageSectionUi = ProvidedUsageSectionUi.Hidden,
)

/** Meter state for the Provided section (ENC-578/ENC-512). */
@Immutable
enum class ProvidedUsageMeterStateUi {
    NORMAL,
    NEAR_CAP,
    EXHAUSTED,
}

/**
 * Provided-pool section of the usage sheet (ENC-1155). `Hidden` is the
 * signed-out / not-loaded-offscreen state: the sheet then renders
 * exactly its local telemetry content as before. Failure states carry
 * their own message and never zero-filled amounts.
 */
@Immutable
sealed interface ProvidedUsageSectionUi {
    data object Hidden : ProvidedUsageSectionUi

    data object Loading : ProvidedUsageSectionUi

    /** Current-month included-usage card (ENC-512): fractions clamped 0..1; headline/percent settled only. */
    data class ProvidedUsageMeterUi(
        val settledFraction: Float,
        val totalFraction: Float,
        val headlineLabel: String,
        val percentLabel: String,
        val chipLabel: String,
        val legendLabel: String?,
        val resetLabel: String,
        val statusLabel: String?,
        val tokensLabel: String,
        val computeLabel: String,
        val state: ProvidedUsageMeterStateUi,
    )

    data class Success(
        val planLabel: String,
        val allowanceLabel: String,
        val usedLabel: String,
        val remainingLabel: String,
        val tokensLabel: String,
        val computeLabel: String,
        val reservedLabel: String?,
        val meter: ProvidedUsageMeterUi?,
    ) : ProvidedUsageSectionUi

    data class Error(
        val message: String,
    ) : ProvidedUsageSectionUi
}
