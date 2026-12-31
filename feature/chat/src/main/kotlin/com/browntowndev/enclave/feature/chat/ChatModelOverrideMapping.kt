package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import com.browntowndev.enclave.feature.chat.delegates.PendingChatSwapDefault

/**
 * Pure model-assignment mapping for the chat override sheet and council
 * seat picker (ENC-1395). Display-name resolution for a picker selection
 * lives in [selectionToOverride]; the inverse preseeding map is
 * [toAssignmentSelection]. Both directions match against the same
 * visible sheet assets.
 */

internal fun PipelineStepUi.slotLabel(): String =
    when (this) {
        PipelineStepUi.DRAFT_ONE -> "Draft One"
        PipelineStepUi.DRAFT_TWO -> "Draft Two"
        PipelineStepUi.SYNTHESIS -> "Synthesis"
        PipelineStepUi.FINAL -> "Final Review"
    }

internal fun PipelineStepUi.toModelType(): ModelType =
    when (this) {
        PipelineStepUi.DRAFT_ONE -> ModelType.DRAFT_ONE
        PipelineStepUi.DRAFT_TWO -> ModelType.DRAFT_TWO
        PipelineStepUi.SYNTHESIS -> ModelType.MAIN
        PipelineStepUi.FINAL -> ModelType.FINAL_SYNTHESIS
    }

internal fun ChatModelOverride.toDefaultTarget(): DefaultModelTarget =
    when (this) {
        is ChatModelOverride.Local -> DefaultModelTarget.Local(configId)
        is ChatModelOverride.Api -> DefaultModelTarget.Api(configId)
        is ChatModelOverride.Provided -> DefaultModelTarget.Provided(configId.value)
    }

internal fun PendingChatSwapDefault.toPromptUi(): ChatSwapDefaultPromptUi =
    ChatSwapDefaultPromptUi(modelDisplayName = override.displayName)

/**
 * Shared selection-to-override mapping (ENC-623 R1): the chat model-override
 * picker and the council seat picker both resolve display names from the
 * same sheet assets through this one helper.
 */
internal fun selectionToOverride(
    selection: AssignmentSelection,
    sheetAssets: ModelOverrideSheetAssets,
): ChatModelOverride? =
    when (selection) {
        is AssignmentSelection.Local -> {
            val displayName =
                sheetAssets.localAssets
                    .flatMap { it.configurations }
                    .firstOrNull { it.id == selection.id }
                    ?.displayName
                    ?: sheetAssets.localAssets
                        .firstOrNull { asset -> asset.configurations.any { it.id == selection.id } }
                        ?.friendlyName
                    ?: "Local model"
            ChatModelOverride.Local(
                configId = LocalModelConfigurationId(selection.id),
                displayName = displayName,
            )
        }
        is AssignmentSelection.Api -> {
            val displayName =
                sheetAssets.apiAssets
                    .flatMap { it.configurations }
                    .firstOrNull { it.id == selection.id }
                    ?.let { it.displayName.ifBlank { it.modelId } }
                    ?: sheetAssets.apiAssets
                        .firstOrNull { asset -> asset.configurations.any { it.id == selection.id } }
                        ?.displayName
                    ?: "API model"
            ChatModelOverride.Api(
                configId = ApiModelConfigurationId(selection.id),
                displayName = displayName,
            )
        }
        is AssignmentSelection.Provided -> {
            val displayName =
                sheetAssets.providedAssets
                    .firstOrNull { it.modelId == selection.modelId }
                    ?.displayName
                    ?: selection.modelId
            ChatModelOverride.Provided(
                configId = ProvidedModelConfigurationId(selection.modelId),
                displayName = displayName,
            )
        }
        else -> null
    }

/**
 * Inverse of [selectionToOverride] for preseeding the model override picker
 * (ENC-1142). Matches each override kind against the same visible asset
 * identity the picker lists render by; stale/missing ids yield null.
 */
internal fun ChatModelOverride?.toAssignmentSelection(
    sheetAssets: ModelOverrideSheetAssets,
): AssignmentSelection? =
    when (this) {
        is ChatModelOverride.Local ->
            configId.value
                .takeIf { id -> sheetAssets.localAssets.any { asset -> asset.configurations.any { it.id == id } } }
                ?.let(AssignmentSelection::Local)
        is ChatModelOverride.Api ->
            configId.value
                .takeIf { id -> sheetAssets.apiAssets.any { asset -> asset.configurations.any { it.id == id } } }
                ?.let(AssignmentSelection::Api)
        is ChatModelOverride.Provided ->
            configId.value
                .takeIf { id -> sheetAssets.providedAssets.any { it.modelId == id } }
                ?.let(AssignmentSelection::Provided)
        null -> null
    }

internal fun ChatInputCoordinator.councilSeatOverridesBySlot(): Map<ModelType, ChatModelOverride> =
    councilSeatOverrides.value.mapKeys { (seat, _) -> seat.toModelType() }
