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
        } else if (edit != null) {
            // Replacement re-hold: a queue emission for the editing steer
            // with held == false (e.g. a replacement session re-emitted the
            // row) re-asserts the hold. A held == true emission is a no-op,
            // so the re-hold cannot loop.
            val queued = queue.firstOrNull { it.id == edit.steerId }
            if (queued != null && !queued.held) {
                vmScope.launch(
                    errorHandler.chatCoroutineExceptionHandler(
                        "chat.steer.edit",
                        "Failed to edit the pending steer",
                        "Could not edit that message. Try again.",
                    ),
                ) {
                    val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
                    inferenceOrchestrator.setSteerHeld(chatId, SteerId(edit.steerId), true)
                }
            }
        }
    }

fun ChatViewModel.beginSteerEdit(steerId: String) {
    val active = steerEditFlow().value
    // Re-tapping the editing bubble keeps the in-progress draft.
    if (active?.steerId == steerId) return
    if (steerEditSaveInFlightFlow().value) return
    val queued = uiState.value.queuedSteers.firstOrNull { it.id == steerId } ?: return
    // Switching targets releases the previous hold, or that steer stays
    // held from delivery forever. Capture the chat synchronously, before
    // the edit state moves to the new steer.
    val previousChatId = inferenceOrchestrator.currentChatId.value
    steerEditFlow().value = SteerEditUi(steerId = steerId, draft = queued.text)
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        if (active != null && previousChatId != null) {
            inferenceOrchestrator.setSteerHeld(previousChatId, SteerId(active.steerId), false)
        }
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        inferenceOrchestrator.setSteerHeld(chatId, SteerId(steerId), true)
    }
}

fun ChatViewModel.onSteerEditTextChange(text: String) {
    if (steerEditSaveInFlightFlow().value) return
    val edit = steerEditFlow().value ?: return
    steerEditFlow().value = edit.copy(draft = text)
}

fun ChatViewModel.saveSteerEdit() {
    val edit = steerEditFlow().value ?: return
    if (edit.draft.isBlank()) return
    if (steerEditSaveInFlightFlow().value) return
    steerEditSaveInFlightFlow().value = true
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        try {
            val chatId = inferenceOrchestrator.currentChatId.value
            if (chatId != null) {
                // Atomic update + release: the hold releases only when the
                // new text lands, so a failed save cannot strand the steer.
                val saved =
                    inferenceOrchestrator.updateSteerTextAndRelease(chatId, SteerId(edit.steerId), edit.draft)
                if (saved) {
                    clearSteerEditIfCurrent(edit.steerId)
                }
                // A failed save keeps the edit and draft for retry or
                // cancel. If the steer is gone, the queue collector clears
                // the edit when the next queue emission lands.
            }
        } finally {
            steerEditSaveInFlightFlow().value = false
        }
    }
}

fun ChatViewModel.cancelSteerEdit() {
    if (steerEditSaveInFlightFlow().value) return
    val edit = steerEditFlow().value ?: return
    // Capture the chat synchronously, before clearing the edit state: the
    // release must land on the session that holds the steer, even when the
    // current chat moves on before the launch runs.
    val chatId = inferenceOrchestrator.currentChatId.value
    steerEditFlow().value = null
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        if (chatId != null) {
            inferenceOrchestrator.setSteerHeld(chatId, SteerId(edit.steerId), false)
        }
    }
}

fun ChatViewModel.removeSteerFromQueue() {
    if (steerEditSaveInFlightFlow().value) return
    val edit = steerEditFlow().value ?: return
    // Capture the chat synchronously and keep the edit open until the
    // retract lands: a refused retract (null) leaves the steer queued and
    // the edit intact for retry or cancel.
    val chatId = inferenceOrchestrator.currentChatId.value
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.remove",
            "Failed to remove the pending steer",
            "Could not remove that message. Try again.",
        ),
    ) {
        if (chatId != null) {
            val retracted = inferenceOrchestrator.retractSteer(chatId, SteerId(edit.steerId))
            if (retracted != null) {
                clearSteerEditIfCurrent(edit.steerId)
            }
        }
    }
}

/** Clears the edit state when it still names [steerId]; a newer edit wins. */
private fun ChatViewModel.clearSteerEditIfCurrent(steerId: String) {
    if (steerEditFlow().value?.steerId == steerId) {
        steerEditFlow().value = null
    }
}
