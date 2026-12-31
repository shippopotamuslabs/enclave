package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatCoreDeps
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatToolDeps
import com.browntowndev.enclave.feature.chat.ChatUiDeps
import com.browntowndev.enclave.feature.chat.ModelOverrideSheetAssets
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.selectionToOverride
import com.browntowndev.enclave.feature.chat.toDefaultTarget
import com.browntowndev.enclave.feature.chat.toModelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Model assignment actions for [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395):
 * the chat model-override sheet and the council seat picker (ENC-623) —
 * tap a seat, pick a model for that seat in this chat, then optionally
 * make the pick the global default. Owns the sheet-visibility state and
 * the sheet-assets flow; seat state itself lives in [ChatInputCoordinator]
 * with the same session lifetime as the chat model override.
 */
class ChatModelAssignment(
    private val coreDeps: ChatCoreDeps,
    private val inputDeps: ChatInputDeps,
    private val uiDeps: ChatUiDeps,
    private val toolDeps: ChatToolDeps,
    private val scope: CoroutineScope,
    private val chatErrorMessagesChannel: Channel<Int>,
) {
    private val chatInputCoordinator: ChatInputCoordinator
        get() = inputDeps.chatInputCoordinator

    private val setDefaultModel = toolDeps.setDefaultModel

    private val localModelAssetUiMapper: LocalModelAssetUiMapper
        get() = uiDeps.localModelAssetUiMapper

    private val apiModelAssetUiMapper: ApiModelAssetUiMapper
        get() = uiDeps.apiModelAssetUiMapper

    private val _isSheetVisible = MutableStateFlow(false)

    val sheetVisibleState: StateFlow<Boolean> = _isSheetVisible

    internal val mutableSheetVisibleState: MutableStateFlow<Boolean> get() = _isSheetVisible

    internal val sheetAssets: StateFlow<ModelOverrideSheetAssets> =
        coreDeps.chatUseCases
            .getChatCapablePresetsUseCase()
            .map { presets ->
                ModelOverrideSheetAssets(
                    localAssets = presets.localAssets.map(localModelAssetUiMapper::map),
                    apiAssets = presets.apiAssets.map(apiModelAssetUiMapper::map),
                    providedAssets = presets.providedAssets.map { it.toUi() },
                )
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
                initialValue = ModelOverrideSheetAssets(),
            )

    fun onOtherClick() {
        _isSheetVisible.value = true
    }

    fun onDismissModelOverrideSheet() {
        _isSheetVisible.value = false
    }

    fun onModelOverrideSelected(selection: AssignmentSelection) {
        // Shared mapping with the council seat picker (ENC-623 R1): display-name
        // resolution lives in selectionToOverride (ChatModelOverrideMapping).
        selectionToOverride(selection, sheetAssets.value)?.let { override ->
            chatInputCoordinator.onModelOverrideSelected(override)
            chatInputCoordinator.stageSwapDefaultPrompt(override)
        }
        _isSheetVisible.value = false
    }

    fun onCouncilSeatClick(seat: PipelineStepUi) {
        chatInputCoordinator.onCouncilSeatClick(seat)
    }

    fun onDismissCouncilSeatPicker() {
        chatInputCoordinator.dismissCouncilSeatPicker()
    }

    fun onCouncilSeatSelected(selection: AssignmentSelection) {
        val seat = chatInputCoordinator.councilSeatPickerSeat.value ?: return
        val override = selectionToOverride(selection, sheetAssets.value) ?: return
        chatInputCoordinator.onCouncilSeatSelected(seat, override)
    }

    fun onConfirmSeatDefault() {
        val pending = chatInputCoordinator.pendingSeatDefault.value ?: return
        chatInputCoordinator.clearPendingSeatDefault()
        scope.launch {
            val outcome =
                setDefaultModel(
                    pending.seat.toModelType(),
                    pending.override.toDefaultTarget(),
                )
            if (outcome != SetDefaultModelOutcome.Success) {
                chatErrorMessagesChannel.send(R.string.council_seat_default_failed)
            }
        }
    }

    fun onDismissSeatDefault() {
        chatInputCoordinator.clearPendingSeatDefault()
    }

    fun onConfirmSwapDefault() {
        val pending = chatInputCoordinator.pendingSwapDefault.value ?: return
        chatInputCoordinator.clearPendingSwapDefault()
        scope.launch {
            val outcome =
                setDefaultModel(
                    ModelType.DEFAULT,
                    pending.override.toDefaultTarget(),
                )
            if (outcome != SetDefaultModelOutcome.Success) {
                chatErrorMessagesChannel.send(R.string.chat_swap_default_failed)
            }
        }
    }

    fun onDismissSwapDefault() {
        chatInputCoordinator.clearPendingSwapDefault()
    }

    private companion object {
        const val SUBSCRIBE_TIMEOUT_MS = 5000L
    }
}
