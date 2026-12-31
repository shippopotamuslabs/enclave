package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.SteerId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Queued-steer observation and edit actions (ENC-1355). Kept off
 * [ChatViewModel] so that class stays under the function cap (ENC-1031).
 *
 * Editing holds the steer from delivery while the composer shows the edit
 * draft; the normal input text is preserved untouched underneath. Removing
 * a steer exists only in the edit action row.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun ChatViewModel.queuedSteersFlow(): Flow<List<QueuedSteerUi>> =
    inferenceOrchestrator.currentChatId.flatMapLatest { chatId ->
        if (chatId == null) flowOf(emptyList()) else inferenceOrchestrator.observeQueuedSteers(chatId)
    }.map { queue ->
        queue.map { queued ->
            QueuedSteerUi(
                id = queued.row.id.value,
                text = queued.row.verbatim,
                held = queued.held,
            )
        }
    }.onEach { queue ->
        // The editing steer left the queue (delivered, retracted, or degraded):
        // drop the edit state; there is nothing left to hold or release.
        val edit = steerEditFlow().value
        if (edit != null && queue.none { queued -> queued.id == edit.steerId }) {
            steerEditFlow().value = null
        }
    }

fun ChatViewModel.beginSteerEdit(steerId: String) {
    val queued = uiState.value.queuedSteers.firstOrNull { it.id == steerId } ?: return
    steerEditFlow().value = SteerEditUi(steerId = steerId, draft = queued.text)
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        inferenceOrchestrator.setSteerHeld(chatId, SteerId(steerId), true)
    }
}

fun ChatViewModel.onSteerEditTextChange(text: String) {
    val edit = steerEditFlow().value ?: return
    steerEditFlow().value = edit.copy(draft = text)
}

fun ChatViewModel.saveSteerEdit() {
    val edit = steerEditFlow().value ?: return
    if (edit.draft.isBlank()) return
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value
        if (chatId == null) {
            clearSteerEditIfCurrent(edit.steerId)
            return@launch
        }
        val updated = inferenceOrchestrator.updateSteerText(chatId, SteerId(edit.steerId), edit.draft)
        if (updated) {
            inferenceOrchestrator.setSteerHeld(chatId, SteerId(edit.steerId), false)
        }
        clearSteerEditIfCurrent(edit.steerId)
    }
}

fun ChatViewModel.cancelSteerEdit() {
    val edit = steerEditFlow().value ?: return
    steerEditFlow().value = null
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        inferenceOrchestrator.setSteerHeld(chatId, SteerId(edit.steerId), false)
    }
}

fun ChatViewModel.removeSteerFromQueue() {
    val edit = steerEditFlow().value ?: return
    steerEditFlow().value = null
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.remove",
            "Failed to remove the pending steer",
            "Could not remove that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        inferenceOrchestrator.retractSteer(chatId, SteerId(edit.steerId))
    }
}

/** Clears the edit state when it still names [steerId]; a newer edit wins. */
private fun ChatViewModel.clearSteerEditIfCurrent(steerId: String) {
    if (steerEditFlow().value?.steerId == steerId) {
        steerEditFlow().value = null
    }
}
