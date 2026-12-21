package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaCapabilityUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.config.toMediaTaskOrNull
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

@Composable
internal fun ModelConfigurationRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    ModelConfigurationScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onSetDefaultModel = { modelType, localId, apiId, ttsId, mediaId, liveVoiceId, providedId ->
            viewModel.onSetDefaultModel(
                modelType.toDomain(),
                localId?.let { LocalModelConfigurationId(it) },
                apiId?.let { ApiModelConfigurationId(it) },
                ttsId?.let { TtsProviderId(it) },
                mediaId?.let { MediaProviderId(it) },
                liveVoiceId?.let { LiveVoiceProviderId(it) },
                providedModelId = providedId,
            )
        },
        onShowAssignmentDialog = { show, slot -> viewModel.onShowAssignmentDialog(show, slot?.toDomain()) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelConfigurationScreen(
    uiState: SettingsUiState,
    onNavigateBack: () -> Unit,
    onSetDefaultModel: (
        ModelTypeUi,
        String?,
        String?,
        String?,
        String?,
        String?,
        String?,
    ) -> Unit,
    onShowAssignmentDialog: (Boolean, ModelTypeUi?) -> Unit,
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

        LazyColumn(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            contentPadding = PaddingValues(top = chrome.top),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            val generalChatTypes = listOf(ModelTypeUi.FAST, ModelTypeUi.THINKING)
            val crewModeTypes = listOf(ModelTypeUi.DRAFT_ONE, ModelTypeUi.DRAFT_TWO, ModelTypeUi.MAIN, ModelTypeUi.FINAL_SYNTHESIS)
            val audioTypes = listOf(ModelTypeUi.TTS, ModelTypeUi.LIVE_VOICE)
            val studioMediaTypes =
                listOf(
                    ModelTypeUi.IMAGE_GENERATION,
                    ModelTypeUi.IMAGE_EDIT,
                    ModelTypeUi.VIDEO_GENERATION,
                    ModelTypeUi.IMAGE_TO_VIDEO,
                )

            item {
                DefaultAssignmentsCard(
                    title = "General Chat",
                    assignments = uiState.assignments.assignments.filter { it.modelType in generalChatTypes },
                    onEditAssignment = { onShowAssignmentDialog(true, it) },
                    isLoading = isLoading,
                    shimmer = shimmer,
                    skeletonCount = 2,
                )
            }
            item {
                DefaultAssignmentsCard(
                    title = "Crew Mode",
                    assignments = uiState.assignments.assignments.filter { it.modelType in crewModeTypes },
                    onEditAssignment = { onShowAssignmentDialog(true, it) },
                    isLoading = isLoading,
                    shimmer = shimmer,
                    skeletonCount = 4,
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
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }

        if (uiState.assignments.isDialogOpen && uiState.assignments.editingSlot != null) {
            val assignmentSlot = uiState.assignments.editingSlot
            val slotLabel =
                uiState.assignments.assignments
                    .find { it.modelType == assignmentSlot }
                    ?.displayLabel ?: assignmentSlot.name

            val isVisionSlot = assignmentSlot == ModelTypeUi.VISION
            val isTtsSlot = assignmentSlot == ModelTypeUi.TTS
            val isLiveVoiceSlot = assignmentSlot == ModelTypeUi.LIVE_VOICE
            val isMediaSlot =
                assignmentSlot in
                    listOf(
                        ModelTypeUi.IMAGE_GENERATION,
                        ModelTypeUi.IMAGE_EDIT,
                        ModelTypeUi.VIDEO_GENERATION,
                        ModelTypeUi.IMAGE_TO_VIDEO,
                        ModelTypeUi.MUSIC_GENERATION,
                    )
            val localAssets =
                selectableLocalAssetsForSlot(
                    modelType = assignmentSlot,
                    assets = uiState.localModelsSheet.models,
                    modelPacks = uiState.localModelsSheet.modelPacks,
                )
            val apiAssets =
                when {
                    isVisionSlot -> uiState.apiProvidersSheet.assets.filter { asset -> asset.configurations.any { it.isMultimodal } }
                    isTtsSlot || isLiveVoiceSlot || isMediaSlot -> emptyList()
                    else -> uiState.apiProvidersSheet.assets
                }
            val ttsAssets = if (isTtsSlot) uiState.ttsProvidersSheet.assets else emptyList()
            val liveVoiceAssets =
                if (isLiveVoiceSlot) {
                    uiState.liveVoiceProvidersSheet.assets
                } else {
                    emptyList()
                }
            val mediaAssets =
                if (isMediaSlot) {
                    val slotTask = assignmentSlot.toDomain().toMediaTaskOrNull()
                    if (assignmentSlot == ModelTypeUi.MUSIC_GENERATION) {
                        uiState.mediaProvidersSheet.assets.filter { it.capability == MediaCapabilityUi.MUSIC }
                    } else {
                        uiState.mediaProvidersSheet.assets.filter { slotTask != null && slotTask.toAssignmentUi() in it.tasks }
                    }
                } else {
                    emptyList()
                }

            val providedAssets =
                selectableProvidedAssetsForSlot(
                    modelType = assignmentSlot,
                    isSignedIn = uiState.home.auth is AuthStateUi.Authenticated,
                )
            val currentAssignment =
                uiState.assignments.assignments.firstOrNull { it.modelType == assignmentSlot }
            val selectedProvidedModelId =
                currentAssignment
                    ?.takeIf { it.source == ModelSourceUi.PROVIDED }
                    ?.modelId

            AssignmentSelectionBottomSheet(
                slotLabel = slotLabel,
                localAssets = localAssets,
                apiAssets = apiAssets,
                ttsAssets = ttsAssets,
                liveVoiceAssets = liveVoiceAssets,
                mediaAssets = mediaAssets,
                providedAssets = providedAssets,
                selectedProvidedModelId = selectedProvidedModelId,
                onDismiss = { onShowAssignmentDialog(false, null) },
                onSelect = { localId, apiId, ttsId, mediaId, liveVoiceId, providedId ->
                    onSetDefaultModel(
                        assignmentSlot,
                        localId,
                        apiId,
                        ttsId,
                        mediaId,
                        liveVoiceId,
                        providedId,
                    )
                },
            )
        }
    }
}

/** Chat slots the settings picker offers local/API chat models for (ENC-1154). */
internal val PROVIDED_CHAT_SLOT_TYPES_UI =
    setOf(
        ModelTypeUi.FAST,
        ModelTypeUi.THINKING,
        ModelTypeUi.MAIN,
        ModelTypeUi.DRAFT_ONE,
        ModelTypeUi.DRAFT_TWO,
        ModelTypeUi.FINAL_SYNTHESIS,
    )

/**
 * Provided catalog candidates for an assignment slot (ENC-1154): chat slots
 * only, and only when signed in — Provided inference needs an account token,
 * so the never-sign-in local-only path never sees the tab. Signed-out users
 * keep the existing local/API lists unchanged.
 */
internal fun selectableProvidedAssetsForSlot(
    modelType: ModelTypeUi,
    isSignedIn: Boolean,
): List<com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi> =
    if (isSignedIn && modelType in PROVIDED_CHAT_SLOT_TYPES_UI) {
        ProvidedModelCatalog.models.map { it.toUi() }
    } else {
        emptyList()
    }

/**
 * Local candidates for an assignment slot, filtered by slot capability family
 * (ENC-867). Diffusion identity is the mapper-resolved `imageGenerationPackId`:
 * non-null for any asset whose registry descriptor or catalog config id
 * identifies a diffusion pack, so an image model never leaks into a chat
 * picker because its persisted SHA drifted from the registry pin. Chat slots
 * (Fast, Thinking, Crew Mode drafts/Main/Final) list only non-diffusion
 * assets; image slots list only diffusion assets serving that slot — declared
 * assignments win where present (Juggernaut catalogs as Image Edit only),
 * otherwise the registry's assignable slots for the pack decide; every other
 * slot family (Vision, TTS, Live Voice, video, music, Unassigned) lists no
 * local models.
 */
internal fun selectableLocalAssetsForSlot(
    modelType: ModelTypeUi,
    assets: List<LocalModelAssetUi>,
    modelPacks: List<ModelPackUi> = emptyList(),
): List<LocalModelAssetUi> =
    when (modelType) {
        ModelTypeUi.IMAGE_GENERATION, ModelTypeUi.IMAGE_EDIT -> {
            val slot = modelType.toDomain()
            applyLocalImageAssignmentEligibility(assets, modelPacks).filter { asset ->
                val packId = asset.imageGenerationPackId ?: return@filter false
                val declaredAssignments = asset.configurations.flatMap { it.defaultAssignments }
                if (declaredAssignments.isNotEmpty()) {
                    slot.toAssignmentUi() in declaredAssignments
                } else {
                    slot in LocalImageGenerationModelRegistry.assignableSlotsForPackId(packId)
                }
            }
        }
        ModelTypeUi.FAST,
        ModelTypeUi.THINKING,
        ModelTypeUi.MAIN,
        ModelTypeUi.DRAFT_ONE,
        ModelTypeUi.DRAFT_TWO,
        ModelTypeUi.FINAL_SYNTHESIS,
        -> assets.filter { it.imageGenerationPackId == null }
        else -> emptyList()
    }

/**
 * Hides diffusion assets whose pack is ineligible (e.g. insufficient RAM).
 * Blocking keys off the pack identity resolved by the mapper (descriptor or
 * catalog config id), so a diffusion asset whose persisted SHA drifted from
 * the registry pin is still hidden (ENC-867).
 */
internal fun applyLocalImageAssignmentEligibility(
    assets: List<LocalModelAssetUi>,
    modelPacks: List<ModelPackUi>,
): List<LocalModelAssetUi> {
    if (modelPacks.isEmpty()) {
        return assets
    }
    val blockedPackIds = modelPacks.filter { !it.isEligible }.map { it.packId }.toSet()
    if (blockedPackIds.isEmpty()) {
        return assets
    }
    return assets.filter { asset -> asset.imageGenerationPackId !in blockedPackIds }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DefaultAssignmentsCard(
    title: String,
    assignments: List<DefaultModelAssignmentUi>,
    onEditAssignment: (ModelTypeUi) -> Unit,
    isLoading: Boolean,
    shimmer: EnclaveShimmer,
    skeletonCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        EnclaveSectionHeader(text = title)
        if (isLoading) {
            repeat(skeletonCount) {
                SettingsAssignmentRowSkeleton(shimmer = shimmer)
            }
        } else {
            assignments.forEach { assignment ->
                val rowDisplay = assignment.assignmentRowDisplay
                SettingsAssignmentRow(
                    displayLabel = assignment.displayLabel,
                    presetName = rowDisplay.presetName,
                    providerName = rowDisplay.providerName,
                    modelName = rowDisplay.modelName,
                    isMultimodal = assignment.isMultimodal,
                    modelTypeDescription = assignment.modelType.toDomain().description,
                    onEditClick = { onEditAssignment(assignment.modelType) },
                )
            }
        }
    }
}

@Composable
private fun AssignmentAssetCard(
    title: String,
    subtitle: String,
    presetCount: Int,
    isMultimodal: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    EnclaveChevronCard(
        title = title,
        subtitle = subtitle,
        footer = "$presetCount Preset(s) available",
        isMultimodal = isMultimodal,
        isSelected = isSelected,
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    )
}

@Composable
private fun ModelCard(
    title: String,
    subtitle: String? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    // Preview-only card (ENC-437): spec-sourced on the canonical
    // selection card instead of a raw ListItem with literal corners.
    EnclaveSelectionCard(
        title = title,
        subtitle = subtitle,
        isSelected = isSelected,
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
    )
}

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "Model Role Assignments Screen")
@Composable
fun PreviewModelConfigurationScreen() {
    EnclaveTheme {
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState,
            onNavigateBack = {},
            onSetDefaultModel = { _, _, _, _, _, _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Preview(showBackground = true, name = "Default Assignments Card")
@Composable
fun PreviewDefaultAssignmentsCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments =
                    MockSettingsData.baseUiState.assignments.assignments
                        .take(3),
                onEditAssignment = {},
                isLoading = false,
                shimmer = EnclaveShimmer.fixed(progressState = remember { mutableStateOf(0f) }),
                skeletonCount = 2,
            )
        }
    }
}

@Preview(showBackground = true, name = "Assignment Selection Content")
@Composable
fun PreviewAssignmentSelectionContent() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = MockSettingsData.localModels,
            apiAssets = MockSettingsData.apiModels,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = { _, _, _, _, _, _ -> },
        )
    }
}

@Preview(showBackground = true, name = "Assignment Asset Card")
@Composable
fun PreviewAssignmentAssetCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AssignmentAssetCard(
                title = "Meta Llama 3 8B (Vision)",
                subtitle = "meta-llama • GGUF",
                presetCount = 3,
                isMultimodal = true,
                isSelected = false,
                onClick = {},
            )
            AssignmentAssetCard(
                title = "Meta Llama 3 8B",
                subtitle = "meta-llama • GGUF",
                presetCount = 3,
                isSelected = true,
                onClick = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Provided Assignment Card")
@Composable
fun PreviewProvidedAssignmentCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments =
                    listOf(
                        DefaultModelAssignmentUi(
                            modelType = ModelTypeUi.MAIN,
                            source = ModelSourceUi.PROVIDED,
                            currentModelName = "OpenAI: GPT-5",
                            displayLabel = "Synthesis",
                            providerName = PROVIDED_PROVIDER_LABEL,
                            presetName = "OpenAI: GPT-5",
                            modelId = "openai/gpt-5",
                        ),
                    ),
                onEditAssignment = {},
                isLoading = false,
                shimmer = EnclaveShimmer.fixed(progressState = remember { mutableStateOf(0f) }),
                skeletonCount = 1,
            )
        }
    }
}

@Preview(showBackground = true, name = "Model Card")
@Composable
fun PreviewModelCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelCard(
                title = "Llama 3 8B",
                subtitle = "Local • GGUF",
                isSelected = false,
                onClick = {},
            )
            ModelCard(
                title = "GPT-4o",
                subtitle = "OpenAI • Cloud",
                isSelected = true,
                onClick = {},
            )
        }
    }
}
