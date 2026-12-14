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
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterEndpointsUiState
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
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
    val usageSpend: UsageSpendSheetUiState = UsageSpendSheetUiState(),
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
    val deletion: DeletionFlowUiState = DeletionFlowUiState(),
    val vaultReauthSheet: VaultReauthSheetState = VaultReauthSheetState.Hidden,
    val currentApiKey: String = "",
    val cacEditor: CacEditorUiState = CacEditorUiState(),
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

enum class ThemeFamilyUi {
    Tonal,
    NeoBrutalist,
}

@Immutable
data class SettingsHomeUiState(
    val theme: AppThemeUi = AppThemeUi.SYSTEM,
    val themeFamily: ThemeFamilyUi = ThemeFamilyUi.Tonal,
    val hapticResponse: Boolean = true,
    val backgroundInferenceEnabled: Boolean = true,
    val auth: AuthStateUi = AuthStateUi.Loading,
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
    val isReindexing: Boolean = false,
    val reindexProgress: Float = 0f,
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

/**
 * Bundled search-editor state (ENC-880): the web-search and X-search editors plus the
 * sheet tab index render together in the single search-skill sheet sub-tree, so they
 * share one independent state instead of three coupled ones.
 */
@Immutable
data class SearchEditorsUiState(
    val searchSkill: SearchSkillEditorUiState = SearchSkillEditorUiState(),
    val xSearch: XSearchEditorUiState = XSearchEditorUiState(),
    val tabIndex: Int = 0,
    val isSheetOpen: Boolean = false,
)

/** Assembles the bundled search-editor slice from its four homes in [SettingsUiState]. */
internal fun SettingsUiState.toSearchEditorsUiState(): SearchEditorsUiState =
    SearchEditorsUiState(
        searchSkill = searchSkillEditor,
        xSearch = xSearchEditor,
        tabIndex = home.searchSkillTabIndex,
        isSheetOpen = home.isSearchSkillSheetOpen,
    )

/** Inverse of [toSearchEditorsUiState]: writes the bundle back to its four homes. */
internal fun SettingsUiState.withSearchEditors(editors: SearchEditorsUiState): SettingsUiState =
    copy(
        searchSkillEditor = editors.searchSkill,
        xSearchEditor = editors.xSearch,
        home =
            home.copy(
                searchSkillTabIndex = editors.tabIndex,
                isSearchSkillSheetOpen = editors.isSheetOpen,
            ),
    )

/**
 * Single-owner stitch (ENC-880): overlays the split slices onto this state and mirrors
 * each slice's visibility into the matching home sheet-open flag. Omitted slices keep
 * the receiver's values, so routes pass only the slices they render.
 */
@Suppress("LongParameterList")
internal fun SettingsUiState.withSettingsSlices(
    customizationState: CustomizationUiState = customization,
    dataControlsState: DataControlsUiState = dataControls,
    memoriesState: MemoriesUiState = memories,
    feedbackState: FeedbackUiState = feedback,
    usageSpendState: UsageSpendSheetUiState = usageSpend,
    localModelsSheetState: LocalModelsSheetUiState = localModelsSheet,
    localModelEditorState: LocalModelEditorUiState = localModelEditor,
    apiProvidersSheetState: ApiProvidersSheetUiState = apiProvidersSheet,
    apiProviderEditorState: ApiProviderEditorUiState = apiProviderEditor,
    searchEditorsState: SearchEditorsUiState = toSearchEditorsUiState(),
    ttsProvidersSheetState: TtsProvidersSheetUiState = ttsProvidersSheet,
    ttsProviderEditorState: TtsProviderEditorUiState = ttsProviderEditor,
    liveVoiceProvidersSheetState: LiveVoiceProvidersSheetUiState = liveVoiceProvidersSheet,
    liveVoiceProviderEditorState: LiveVoiceProviderEditorUiState = liveVoiceProviderEditor,
    mediaProvidersSheetState: MediaProvidersSheetUiState = mediaProvidersSheet,
    mediaProviderEditorState: MediaProviderEditorUiState = mediaProviderEditor,
    assignmentsState: ModelAssignmentsUiState = assignments,
    deletionState: DeletionFlowUiState = deletion,
    vaultReauthState: VaultReauthSheetState = vaultReauthSheet,
    currentApiKeyState: String = currentApiKey,
): SettingsUiState =
    copy(
        customization = customizationState,
        dataControls = dataControlsState,
        memories = memoriesState,
        feedback = feedbackState,
        usageSpend = usageSpendState,
        localModelsSheet = localModelsSheetState,
        localModelEditor = localModelEditorState,
        apiProvidersSheet = apiProvidersSheetState,
        apiProviderEditor = apiProviderEditorState,
        ttsProvidersSheet = ttsProvidersSheetState,
        ttsProviderEditor = ttsProviderEditorState,
        liveVoiceProvidersSheet = liveVoiceProvidersSheetState,
        liveVoiceProviderEditor = liveVoiceProviderEditorState,
        mediaProvidersSheet = mediaProvidersSheetState,
        mediaProviderEditor = mediaProviderEditorState,
        assignments = assignmentsState,
        deletion = deletionState,
        vaultReauthSheet = vaultReauthState,
        currentApiKey = currentApiKeyState,
        home =
            home.copy(
                isLocalModelsSheetOpen = localModelsSheetState.isVisible,
                isApiProvidersSheetOpen = apiProvidersSheetState.isVisible,
                isDataControlsSheetOpen = dataControlsState.isSheetOpen,
                isMemoriesSheetOpen = memoriesState.isSheetOpen,
                isFeedbackSheetOpen = feedbackState.isSheetOpen,
                isUsageSpendSheetOpen = usageSpendState.isVisible,
                isTtsProvidersSheetOpen = ttsProvidersSheetState.isVisible,
                isLiveVoiceProvidersSheetOpen = liveVoiceProvidersSheetState.isVisible,
                isMediaProvidersSheetOpen = mediaProvidersSheetState.isVisible,
            ),
    ).withSearchEditors(searchEditorsState)

/**
 * CAC remote-coding configure-screen editor state (ENC-380/381).
 * [url], [defaultEnvironment], and [defaultProject] are the effective values
 * (transient edits overlaid on the persisted config); [currentPassword] is the
 * transiently entered password and is never persisted in this state.
 */
@Immutable
data class CacEditorUiState(
    val url: String = "",
    val currentPassword: String = "",
    val passwordPresent: Boolean = false,
    val connectionTestStatus: CacConnectionTestStatus = CacConnectionTestStatus.IDLE,
    val connectionTestFingerprint: String? = null,
    val connectionTestDiagnostic: CacConnectionDiagnosticUi? = null,
    val environments: List<String> = emptyList(),
    val defaultEnvironment: String = "",
    val defaultProject: String = "",
) {
    val hasPassword: Boolean
        get() = currentPassword.isNotBlank() || passwordPresent

    val canSave: Boolean
        get() = url.isNotBlank() && hasPassword
}

@Immutable
data class ModelAssignmentsUiState(
    val assignments: List<DefaultModelAssignmentUi> = emptyList(),
    val isDialogOpen: Boolean = false,
    val editingSlot: ModelTypeUi? = null,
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

enum class CacConnectionTestStatus {
    IDLE,
    TESTING,
    SUCCESS,
}

/**
 * UI-layer mirror of the domain CAC connection diagnostic (ENC-383).
 * Editor state never carries domain types; the delegate maps the typed
 * domain result onto this enum when landing a test outcome.
 */
enum class CacConnectionDiagnosticUi {
    NOT_CONFIGURED,
    INVALID_URL,
    UNAUTHORIZED,
    UNREACHABLE,
    NOT_MCP_ENDPOINT,
    TRANSPORT_IO,
    ENV_LIST_FAILED,
}

/** Domain mirror of [CacConnectionDiagnosticUi] for shared copy mapping. */
internal fun CacConnectionDiagnosticUi.toDomainDiagnostic(): CacConnectionDiagnostic =
    when (this) {
        CacConnectionDiagnosticUi.NOT_CONFIGURED -> CacConnectionDiagnostic.NOT_CONFIGURED
        CacConnectionDiagnosticUi.INVALID_URL -> CacConnectionDiagnostic.INVALID_URL
        CacConnectionDiagnosticUi.UNAUTHORIZED -> CacConnectionDiagnostic.UNAUTHORIZED
        CacConnectionDiagnosticUi.UNREACHABLE -> CacConnectionDiagnostic.UNREACHABLE
        CacConnectionDiagnosticUi.NOT_MCP_ENDPOINT -> CacConnectionDiagnostic.NOT_MCP_ENDPOINT
        CacConnectionDiagnosticUi.TRANSPORT_IO -> CacConnectionDiagnostic.TRANSPORT_IO
        CacConnectionDiagnosticUi.ENV_LIST_FAILED -> CacConnectionDiagnostic.ENV_LIST_FAILED
    }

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
            ModelType.FAST -> "Fast"
            ModelType.THINKING -> "Thinking"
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
            ModelType.FAST -> "A lightweight, efficient model for quick, non-reasoning responses."
            ModelType.THINKING -> "A reasoning model with extended context for complex tasks."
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
            DefaultModelAssignmentUi(ModelTypeUi.FAST, ModelSourceUi.ON_DEVICE, "Llama 3 8B (Default)", "Fast", isMultimodal = true),
            DefaultModelAssignmentUi(
                ModelTypeUi.VISION,
                ModelSourceUi.API,
                "Claude 3.5 Sonnet (Standard)",
                "Vision (API)",
                "Anthropic",
                isMultimodal = true,
            ),
            DefaultModelAssignmentUi(ModelTypeUi.THINKING, ModelSourceUi.ON_DEVICE, "Llama 3 8B (Precise)", "Thinking"),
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
            home = SettingsHomeUiState(theme = AppThemeUi.SYSTEM),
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
)

@Immutable
data class UsageSpendSheetUiState(
    val isVisible: Boolean = false,
    val selectedPeriod: UsagePeriodUi = UsagePeriodUi.LIFETIME,
    val totalCostLabel: String = "",
    val providerRows: List<UsageSpendProviderRowUi> = emptyList(),
    val emptyMessage: String? = null,
    val missingCostTurnsLabel: String? = null,
)
