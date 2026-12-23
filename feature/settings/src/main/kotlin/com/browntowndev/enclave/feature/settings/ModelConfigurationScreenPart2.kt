package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry

private data class AssignmentAssetCardArgs(
    val title: String,
    val subtitle: String,
    val presetCount: Int,
    val isMultimodal: Boolean = false,
    val isSelected: Boolean = false,
    val onClick: () -> Unit,
)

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

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
private fun AssignmentAssetCard(assignmentAssetCardArgs: AssignmentAssetCardArgs) {
    EnclaveChevronCard(
        title = assignmentAssetCardArgs.title,
        subtitle = assignmentAssetCardArgs.subtitle,
        footer = "${assignmentAssetCardArgs.presetCount} Preset(s) available",
        isMultimodal = assignmentAssetCardArgs.isMultimodal,
        isSelected = assignmentAssetCardArgs.isSelected,
        onClick = assignmentAssetCardArgs.onClick,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    )
}

@Composable
internal fun ModelCard(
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
            onSetDefaultModel = { _, _ -> },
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
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, name = "Assignment Asset Card")
@Composable
fun PreviewAssignmentAssetCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AssignmentAssetCard(
                assignmentAssetCardArgs =
                    AssignmentAssetCardArgs(
                        title = "Meta Llama 3 8B (Vision)",
                        subtitle = "meta-llama • GGUF",
                        presetCount = 3,
                        isMultimodal = true,
                        isSelected = false,
                        onClick = {},
                    ),
            )
            AssignmentAssetCard(
                assignmentAssetCardArgs =
                    AssignmentAssetCardArgs(
                        title = "Meta Llama 3 8B",
                        subtitle = "meta-llama • GGUF",
                        presetCount = 3,
                        isSelected = true,
                        onClick = {},
                    ),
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
