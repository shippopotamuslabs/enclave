package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.launch

/**
 * Council seat-swap events (ENC-623): tap a seat, pick a model for that
 * seat in this chat, then optionally make the pick the global default.
 * Seat state lives in [com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator]
 * with the same session lifetime as the chat model override; a new chat clears it.
 */

fun ChatViewModel.onCouncilSeatClick(seat: PipelineStepUi) {
    chatInputCoordinator.onCouncilSeatClick(seat)
}

fun ChatViewModel.onDismissCouncilSeatPicker() {
    chatInputCoordinator.dismissCouncilSeatPicker()
}

fun ChatViewModel.onCouncilSeatSelected(
    selection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
) {
    val seat = chatInputCoordinator.councilSeatPickerSeat.value ?: return
    val override = selectionToOverride(selection) ?: return
    chatInputCoordinator.onCouncilSeatSelected(seat, override)
}

fun ChatViewModel.onConfirmSeatDefault() {
    val pending = chatInputCoordinator.pendingSeatDefault.value ?: return
    chatInputCoordinator.clearPendingSeatDefault()
    vmScope.launch {
        val outcome =
            setDefaultModel(
                pending.seat.toModelType(),
                pending.override.toDefaultTarget(),
            )
        if (outcome != SetDefaultModelOutcome.Success) {
            chatErrorMessagesChannel().send(R.string.council_seat_default_failed)
        }
    }
}

fun ChatViewModel.onDismissSeatDefault() {
    chatInputCoordinator.clearPendingSeatDefault()
}

internal fun ChatViewModel.councilSeatOverridesBySlot():
    Map<ModelType, ChatModelOverride> =
    chatInputCoordinator.councilSeatOverrides.value.mapKeys { (seat, _) -> seat.toModelType() }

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

private fun ChatViewModel.selectionToOverride(
    selection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
): ChatModelOverride? {
    val sheetAssets = modelOverrideSheetAssetsStateFlow().value
    return when (selection) {
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Local -> {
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
                configId =
                    com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId(selection.id),
                displayName = displayName,
            )
        }
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api -> {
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
                configId =
                    com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId(selection.id),
                displayName = displayName,
            )
        }
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Provided -> {
            val displayName =
                sheetAssets.providedAssets
                    .firstOrNull { it.modelId == selection.modelId }
                    ?.displayName
                    ?: selection.modelId
            ChatModelOverride.Provided(
                configId =
                    com.browntowndev.enclave.domain.model.config
                        .ProvidedModelConfigurationId(selection.modelId),
                displayName = displayName,
            )
        }
        else -> null
    }
}
