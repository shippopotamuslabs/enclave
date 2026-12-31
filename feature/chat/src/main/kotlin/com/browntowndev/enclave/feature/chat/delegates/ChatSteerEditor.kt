package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatToolDeps
import com.browntowndev.enclave.feature.chat.QueuedSteerUi
import com.browntowndev.enclave.feature.chat.SteerEditUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Queued-steer observation and edit actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1355, ENC-1395).
 * Owns the steer-edit state: the steer held for editing, with its draft,
 * and the save-in-flight flag. Editing holds the steer from delivery
 * while the composer shows the edit draft; the normal input text is
 * preserved untouched underneath. Removing a steer exists only in the
 * edit action row.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatSteerEditor(
    private val inputDeps: ChatInputDeps,
    private val toolDeps: ChatToolDeps,
    private val scope: CoroutineScope,
    private val queuedSteers: () -> List<QueuedSteerUi>,
) {
    private val inferenceOrchestrator: InferenceOrchestrator
        get() = inputDeps.inferenceOrchestrator

    private val errorHandler = toolDeps.errorHandler

    // ENC-1355: the queued steer held for editing, with its draft. The
    // normal composer input stays untouched underneath while this is set.
    private val _steerEdit = MutableStateFlow<SteerEditUi?>(null)

    val steerEditState: MutableStateFlow<SteerEditUi?> = _steerEdit

    // ENC-1355 correction: true while a steer edit save is in flight.
    // Typing and repeat edit actions wait for the save to land, so a
    // late keystroke cannot lose to the save clearing the edit.
    private val _steerEditSaveInFlight = MutableStateFlow(false)

    val steerEditSaveInFlightState: MutableStateFlow<Boolean> = _steerEditSaveInFlight

    fun queuedSteersFlow(): Flow<List<QueuedSteerUi>> =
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
            val edit = _steerEdit.value
            if (edit != null && queue.none { queued -> queued.id == edit.steerId }) {
                _steerEdit.value = null
            } else if (edit != null) {
                // Replacement re-hold: a queue emission for the editing steer
                // with held == false (e.g. a replacement session re-emitted the
                // row) re-asserts the hold. A held == true emission is a no-op,
                // so the re-hold cannot loop.
                val queued = queue.firstOrNull { it.id == edit.steerId }
                if (queued != null && !queued.held) {
                    scope.launch(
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

    fun beginSteerEdit(steerId: String) {
        val active = _steerEdit.value
        // Re-tapping the editing bubble keeps the in-progress draft.
        if (active?.steerId == steerId) return
        if (_steerEditSaveInFlight.value) return
        val queued = queuedSteers().firstOrNull { it.id == steerId } ?: return
        // Switching targets releases the previous hold, or that steer stays
        // held from delivery forever. Capture the chat synchronously, before
        // the edit state moves to the new steer.
        val previousChatId = inferenceOrchestrator.currentChatId.value
        _steerEdit.value = SteerEditUi(steerId = steerId, draft = queued.text)
        scope.launch(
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

    fun onSteerEditTextChange(text: String) {
        if (_steerEditSaveInFlight.value) return
        val edit = _steerEdit.value ?: return
        _steerEdit.value = edit.copy(draft = text)
    }

    fun saveSteerEdit() {
        val edit = _steerEdit.value ?: return
        if (edit.draft.isBlank()) return
        if (_steerEditSaveInFlight.value) return
        _steerEditSaveInFlight.value = true
        scope.launch(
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
                _steerEditSaveInFlight.value = false
            }
        }
    }

    fun cancelSteerEdit() {
        if (_steerEditSaveInFlight.value) return
        val edit = _steerEdit.value ?: return
        // Capture the chat synchronously, before clearing the edit state: the
        // release must land on the session that holds the steer, even when the
        // current chat moves on before the launch runs.
        val chatId = inferenceOrchestrator.currentChatId.value
        _steerEdit.value = null
        scope.launch(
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

    fun removeSteerFromQueue() {
        if (_steerEditSaveInFlight.value) return
        val edit = _steerEdit.value ?: return
        // Capture the chat synchronously and keep the edit open until the
        // retract lands: a refused retract (null) leaves the steer queued and
        // the edit intact for retry or cancel.
        val chatId = inferenceOrchestrator.currentChatId.value
        scope.launch(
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
    private fun clearSteerEditIfCurrent(steerId: String) {
        if (_steerEdit.value?.steerId == steerId) {
            _steerEdit.value = null
        }
    }
}
