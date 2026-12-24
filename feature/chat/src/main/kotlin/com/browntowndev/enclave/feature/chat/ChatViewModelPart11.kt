package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.delegates.ChatInputCoordinator
import kotlinx.coroutines.launch

/**
 * Council seat-swap events (ENC-623): tap a seat, pick a model for that
 * seat in this chat, then optionally make the pick the global default.
 * Seat state lives in [ChatInputCoordinator]
 * with the same session lifetime as the chat model override; a new chat clears it.
 */

fun ChatViewModel.onCouncilSeatClick(seat: PipelineStepUi) {
    chatInputCoordinator.onCouncilSeatClick(seat)
}

fun ChatViewModel.onDismissCouncilSeatPicker() {
    chatInputCoordinator.dismissCouncilSeatPicker()
}

fun ChatViewModel.onCouncilSeatSelected(selection: AssignmentSelection) {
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

fun ChatViewModel.onConfirmSwapDefault() {
    val pending = chatInputCoordinator.pendingSwapDefault.value ?: return
    chatInputCoordinator.clearPendingSwapDefault()
    vmScope.launch {
        val outcome =
            setDefaultModel(
                ModelType.DEFAULT,
                pending.override.toDefaultTarget(),
            )
        if (outcome != SetDefaultModelOutcome.Success) {
            chatErrorMessagesChannel().send(R.string.chat_swap_default_failed)
        }
    }
}

fun ChatViewModel.onDismissSwapDefault() {
    chatInputCoordinator.clearPendingSwapDefault()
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

/**
 * Shared selection-to-override mapping (ENC-623 R1): the chat model-override
 * picker ([onModelOverrideSelected]) and the council seat picker both resolve
 * display names from the same sheet assets through this one helper.
 */
internal fun ChatViewModel.selectionToOverride(selection: AssignmentSelection): ChatModelOverride? {
    val sheetAssets = modelOverrideSheetAssetsStateFlow().value
    return when (selection) {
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
}
