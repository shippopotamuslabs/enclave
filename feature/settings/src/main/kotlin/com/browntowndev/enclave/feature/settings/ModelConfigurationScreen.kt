package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDefaultModelTarget
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.config.toMediaTaskOrNull

@Composable
internal fun ModelConfigurationRoute(
    onNavigateBack: () -> Unit,
    onOpenProvidedModel: (String) -> Unit = {},
    viewModel: ModelConfigurationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ModelConfigurationScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onSetDefaultModel = { modelType, selection ->
            viewModel.onSetDefaultModel(
                modelType.toDomain(),
                selection.toDefaultModelTarget(),
            )
        },
        onShowAssignmentDialog = { show, slot -> viewModel.onShowAssignmentDialog(show, slot?.toDomain()) },
        onModelConfigurationTabChange = viewModel.enabledModelsHandlers::onModelConfigurationTabChange,
        onEnabledModelsSourceTabChange = viewModel.enabledModelsHandlers::onEnabledModelsSourceTabChange,
        onEnabledModelsSearchQueryChange = viewModel.enabledModelsHandlers::onEnabledModelsSearchQueryChange,
        onEnabledModelsLabToggle = { lab ->
            viewModel.enabledModelsHandlers.onEnabledModelsLabToggle(uiState.enabledModels.labs, lab)
        },
        onEnabledModelsSelectAllLabs = { selectAll ->
            viewModel.enabledModelsHandlers.onEnabledModelsSelectAllLabs(uiState.enabledModels.labs, selectAll)
        },
        onEnabledModelsSortSelection = viewModel.enabledModelsHandlers::onEnabledModelsSortSelection,
        onEnabledModelsAvailableOnlyChange = viewModel.enabledModelsHandlers::onEnabledModelsAvailableOnlyChange,
        onEnabledModelsEnabledOnlyChange = viewModel.enabledModelsHandlers::onEnabledModelsEnabledOnlyChange,
        onToggleEnabledModel = viewModel.enabledModelsHandlers::onToggleEnabledModel,
        onToggleByokModelEnabled = viewModel.enabledModelsHandlers::onToggleByokModelEnabled,
        onToggleLocalModelEnabled = viewModel.enabledModelsHandlers::onToggleLocalModelEnabled,
        onToggleProvidedMediaModelEnabled = viewModel.enabledModelsHandlers::onToggleProvidedMediaModelEnabled,
        onRetryProvidedMediaCatalog = viewModel.enabledModelsHandlers::onRetryProvidedMediaCatalog,
        onRetryEnabledModelsCatalog = viewModel.enabledModelsHandlers::onRetryEnabledModelsCatalog,
        onRefreshEnabledModelsCatalog = viewModel.enabledModelsHandlers::onRefreshEnabledModelsCatalog,
        onOpenProvidedModel = onOpenProvidedModel,
    )
}

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 60+ lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelConfigurationScreen(
    uiState: SettingsUiState,
    onNavigateBack: () -> Unit,
    onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onShowAssignmentDialog: (Boolean, ModelTypeUi?) -> Unit,
    onModelConfigurationTabChange: (ModelConfigurationTabUi) -> Unit = {},
    onEnabledModelsSourceTabChange: (EnabledModelsSourceTabUi) -> Unit = {},
    onEnabledModelsSearchQueryChange: (String) -> Unit = {},
    onEnabledModelsLabToggle: (String) -> Unit = {},
    onEnabledModelsSelectAllLabs: (Boolean) -> Unit = {},
    onEnabledModelsSortSelection: (EnabledModelsSortOptionUi) -> Unit = {},
    onEnabledModelsAvailableOnlyChange: (Boolean) -> Unit = { _ -> },
    onEnabledModelsEnabledOnlyChange: (Boolean) -> Unit = { _ -> },
    onToggleEnabledModel: (String, Boolean) -> Unit = { _, _ -> },
    onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleProvidedMediaModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onRetryProvidedMediaCatalog: () -> Unit = {},
    onRetryEnabledModelsCatalog: () -> Unit = {},
    onRefreshEnabledModelsCatalog: () -> Unit = {},
    onOpenProvidedModel: (String) -> Unit = {},
) {
    // Glass-host detail route (ENC-437, ENC-431/432/433/434/435/436 seam):
    // with an EnclaveGlassHost above and the Tonal family, the content
    // list is the haze source and the back header glazes over the
    // assignment rows scrolling beneath it; without a host or under Neo
    // the header renders solid in-flow (chrome.top = 0 there). The
    // scaffold owns the horizontal screen padding, replacing the old
    // content inset.
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            EnclaveBackScreenHeader(
                title = "Model Role Assignments",
                onBackClick = onNavigateBack,
            )
        },
    ) { chrome ->
        val shimmer = rememberEnclaveShimmer(label = "shimmer")
        val isLoading = uiState.assignments.assignments.isEmpty()
        val enabledState = uiState.enabledModels

        EnclaveSegmentedControl(
            options = listOf("Enabled Models", "Model Roles"),
            selectedIndex =
                if (enabledState.tab == ModelConfigurationTabUi.ENABLED_MODELS) 0 else 1,
            onOptionSelected = { index ->
                onModelConfigurationTabChange(
                    if (index == 0) ModelConfigurationTabUi.ENABLED_MODELS else ModelConfigurationTabUi.MODEL_ROLES,
                )
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    // ENC-1052: chrome.top is 0 without a glass host, which
                    // left the track flush against the header divider.
                    .padding(top = chrome.top + ShippopotamusSpacing.s8),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))

        if (enabledState.tab == ModelConfigurationTabUi.ENABLED_MODELS) {
            EnabledModelsList(
                state = enabledState,
                onSourceTabChange = onEnabledModelsSourceTabChange,
                onSearchQueryChange = onEnabledModelsSearchQueryChange,
                onLabToggle = onEnabledModelsLabToggle,
                onSelectAllLabs = onEnabledModelsSelectAllLabs,
                onSortSelection = onEnabledModelsSortSelection,
                onAvailableOnlyChange = onEnabledModelsAvailableOnlyChange,
                onEnabledOnlyChange = onEnabledModelsEnabledOnlyChange,
                onToggleEnabledModel = onToggleEnabledModel,
                onToggleByokModelEnabled = onToggleByokModelEnabled,
                onToggleLocalModelEnabled = onToggleLocalModelEnabled,
                onToggleProvidedMediaModelEnabled = onToggleProvidedMediaModelEnabled,
                onRetryProvidedMediaCatalog = onRetryProvidedMediaCatalog,
                onOpenProvidedModel = onOpenProvidedModel,
                onRetryCatalog = onRetryEnabledModelsCatalog,
                onRefreshCatalog = onRefreshEnabledModelsCatalog,
                modifier = Modifier.weight(1f),
            )
        } else {
            ModelAssignmentsList(
                uiState = uiState,
                shimmer = shimmer,
                isLoading = isLoading,
                onShowAssignmentDialog = onShowAssignmentDialog,
            )
        }

        AssignmentDialogSection(
            uiState = uiState,
            onDismiss = { onShowAssignmentDialog(false, null) },
            onSelectDefaultModel = onSetDefaultModel,
        )
    }
}

private val generalChatTypes = listOf(ModelTypeUi.DEFAULT)

private val audioTypes = listOf(ModelTypeUi.TTS, ModelTypeUi.LIVE_VOICE)

private val studioMediaTypes =
    listOf(
        ModelTypeUi.IMAGE_GENERATION,
        ModelTypeUi.IMAGE_EDIT,
        ModelTypeUi.VIDEO_GENERATION,
        ModelTypeUi.IMAGE_TO_VIDEO,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ModelAssignmentsList(
    uiState: SettingsUiState,
    shimmer: com.browntowndev.enclave.core.ui.component.EnclaveShimmer,
    isLoading: Boolean,
    onShowAssignmentDialog: (Boolean, ModelTypeUi?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        contentPadding = PaddingValues(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        item {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments = uiState.assignments.assignments.filter { it.modelType in generalChatTypes },
                onEditAssignment = { onShowAssignmentDialog(true, it) },
                isLoading = isLoading,
                shimmer = shimmer,
                skeletonCount = 1,
            )
        }
        item {
            DefaultAssignmentsCard(
                title = "Voice & Audio",
                assignments = uiState.assignments.assignments.filter { it.modelType in audioTypes },
                onEditAssignment = { onShowAssignmentDialog(true, it) },
                isLoading = isLoading,
                shimmer = shimmer,
                skeletonCount = 2,
            )
        }
        item {
            DefaultAssignmentsCard(
                title = "Studio & Media",
                assignments = uiState.assignments.assignments.filter { it.modelType in studioMediaTypes },
                onEditAssignment = { onShowAssignmentDialog(true, it) },
                isLoading = isLoading,
                shimmer = shimmer,
                skeletonCount = 4,
            )
        }
        item { Spacer(modifier = Modifier.height(ShippopotamusSpacing.s24)) }
    }
}

private val MEDIA_SLOT_TYPES =
    setOf(
        ModelTypeUi.IMAGE_GENERATION,
        ModelTypeUi.IMAGE_EDIT,
        ModelTypeUi.VIDEO_GENERATION,
        ModelTypeUi.IMAGE_TO_VIDEO,
        ModelTypeUi.MUSIC_GENERATION,
    )

private fun isMediaSlot(slot: ModelTypeUi): Boolean = slot in MEDIA_SLOT_TYPES

private fun slotLabelFor(
    assignments: List<DefaultModelAssignmentUi>,
    slot: ModelTypeUi,
): String =
    assignments
        .find { it.modelType == slot }
        ?.displayLabel ?: slot.name

private fun apiAssetsForSlot(
    slot: ModelTypeUi,
    uiState: SettingsUiState,
): List<com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi> =
    when {
        slot == ModelTypeUi.VISION ->
            uiState.apiProvidersSheet.assets.filter { asset -> asset.configurations.any { it.isMultimodal } }
        slot == ModelTypeUi.TTS || slot == ModelTypeUi.LIVE_VOICE || isMediaSlot(slot) -> emptyList()
        else -> uiState.apiProvidersSheet.assets
    }

private fun ttsAssetsForSlot(
    slot: ModelTypeUi,
    uiState: SettingsUiState,
): List<com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi> =
    if (slot == ModelTypeUi.TTS) {
        uiState.ttsProvidersSheet.pickerAssets
    } else {
        emptyList()
    }

private fun liveVoiceAssetsForSlot(
    slot: ModelTypeUi,
    uiState: SettingsUiState,
): List<com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi> =
    if (slot == ModelTypeUi.LIVE_VOICE) {
        uiState.liveVoiceProvidersSheet.assets
    } else {
        emptyList()
    }

private fun mediaAssetsForSlot(
    slot: ModelTypeUi,
    uiState: SettingsUiState,
): List<com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi> {
    if (!isMediaSlot(slot)) return emptyList()
    if (slot == ModelTypeUi.MUSIC_GENERATION) {
        return uiState.mediaProvidersSheet.assets.filter { it.capability == MediaCapabilityUi.MUSIC }
    }
    val slotTask = slot.toDomain().toMediaTaskOrNull()
    return uiState.mediaProvidersSheet.assets.filter {
        slotTask != null && slotTask.toAssignmentUi() in it.tasks
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignmentDialogSection(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onSelectDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
) {
    if (!uiState.assignments.isDialogOpen) return
    val assignmentSlot = uiState.assignments.editingSlot ?: return

    // Provided sourcing is computed in the ViewModel state path (F6);
    // the screen only forwards already-computed uiState.
    AssignmentSelectionBottomSheet(
        slotLabel = slotLabelFor(uiState.assignments.assignments, assignmentSlot),
        localAssets =
            selectableLocalAssetsForSlot(
                modelType = assignmentSlot,
                assets = uiState.localModelsSheet.models,
                modelPacks = uiState.localModelsSheet.modelPacks,
            ),
        apiAssets = apiAssetsForSlot(assignmentSlot, uiState),
        ttsAssets = ttsAssetsForSlot(assignmentSlot, uiState),
        liveVoiceAssets = liveVoiceAssetsForSlot(assignmentSlot, uiState),
        mediaAssets = mediaAssetsForSlot(assignmentSlot, uiState),
        providedAssets = uiState.assignments.providedAssets,
        selectedProvidedModelId = uiState.assignments.selectedProvidedModelId,
        onDismiss = onDismiss,
        onSelect = { selection -> onSelectDefaultModel(assignmentSlot, selection) },
    )
}

/**
 * Local candidates for an assignment slot, filtered by slot capability family
 * (ENC-867). Diffusion identity is the mapper-resolved `imageGenerationPackId`:
 * non-null for any asset whose registry descriptor or catalog config id
 * identifies a diffusion pack, so an image model never leaks into a chat
 * picker because its persisted SHA drifted from the registry pin. Chat slots
 * (Default, Crew Mode drafts/Main/Final) list only non-diffusion
 * assets; image slots list only diffusion assets serving that slot — declared
 * assignments win where present (Juggernaut catalogs as Image Edit only),
 * otherwise the registry's assignable slots for the pack decide; every other
 * slot family (Vision, TTS, Live Voice, video, music, Unassigned) lists no
 * local models.
 */
