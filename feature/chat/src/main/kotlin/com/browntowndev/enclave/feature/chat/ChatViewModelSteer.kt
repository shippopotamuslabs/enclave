package com.browntowndev.enclave.feature.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Pending-steer observation and chip actions. Kept off [ChatViewModel] so that class stays
 * under the function cap (ENC-1031).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun ChatViewModel.pendingSteerTextFlow(): Flow<String?> =
    inferenceOrchestrator.currentChatId.flatMapLatest { chatId ->
        if (chatId == null) flowOf(null) else inferenceOrchestrator.observePendingSteer(chatId)
    }

fun ChatViewModel.editPendingSteer() {
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.edit",
            "Failed to edit the pending steer",
            "Could not edit that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        val text = inferenceOrchestrator.retractPendingSteer(chatId) ?: return@launch
        if (inferenceOrchestrator.currentChatId.value == chatId) onInputChange(text)
    }
}

fun ChatViewModel.removePendingSteer() {
    vmScope.launch(
        errorHandler.chatCoroutineExceptionHandler(
            "chat.steer.remove",
            "Failed to remove the pending steer",
            "Could not remove that message. Try again.",
        ),
    ) {
        val chatId = inferenceOrchestrator.currentChatId.value ?: return@launch
        inferenceOrchestrator.retractPendingSteer(chatId)
    }
}
