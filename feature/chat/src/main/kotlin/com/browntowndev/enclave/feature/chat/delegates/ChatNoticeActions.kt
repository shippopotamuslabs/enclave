package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatNotice
import com.browntowndev.enclave.feature.chat.ChatNoticeQueue
import com.browntowndev.enclave.feature.chat.ChatUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Callbacks the notice actions read from the owning ViewModel (ENC-1395). */
class ChatNoticeCallbacks(
    val uiState: () -> ChatUiState,
    val onSendMessage: () -> Unit,
)

/**
 * Failure-notice actions for [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395).
 * Owns the FIFO notice queue (ENC-1073): the ViewModel pipeline enrols new
 * notices through [enqueueNotices] and projects [noticeQueueFlow] into the
 * UI state; the snackbar host drains it one at a time.
 */
class ChatNoticeActions(
    private val inputDeps: ChatInputDeps,
    private val callbacks: ChatNoticeCallbacks,
) {
    private val chatInputCoordinator: ChatInputCoordinator
        get() = inputDeps.chatInputCoordinator

    // ENC-1073: FIFO queue of chat-level failure notices drained by the
    // snackbar host one at a time, in arrival order.
    private val _noticeQueue = MutableStateFlow<List<ChatNotice>>(emptyList())

    val noticeQueue: List<ChatNotice> get() = _noticeQueue.value

    val noticeQueueFlow: StateFlow<List<ChatNotice>> = _noticeQueue.asStateFlow()

    internal val mutableNoticeQueue: MutableStateFlow<List<ChatNotice>> get() = _noticeQueue

    fun enqueueNotices(notices: List<ChatNotice>) {
        _noticeQueue.update { queue -> ChatNoticeQueue.enqueue(queue, notices) }
    }

    /** Hide the inline error card while keeping the message's failed status and Retry affordance. */
    fun dismissChatNoticeCard(noticeId: Long) {
        _noticeQueue.update { queue -> ChatNoticeQueue.dismissCard(queue, noticeId) }
    }

    /** Drop one queued notice completely (after navigating to Settings, picking another model, or retrying). */
    fun dismissChatNotice(noticeId: Long) {
        _noticeQueue.update { queue -> ChatNoticeQueue.remove(queue, noticeId) }
    }

    /**
     * ENC-1073: resend the failed user text through the normal send path.
     * The send path appends a fresh user bubble, same as a manual resend.
     */
    fun retryChatNotice(noticeId: Long) {
        val notice = noticeQueue.firstOrNull { it.id == noticeId } ?: return
        dismissChatNotice(noticeId)
        val retryText = notice.retryText
        // Never clobber an in-progress draft, staged attachments, or a running
        // generation: the notice dismisses and nothing sends (ENC-1073).
        val canRetry =
            !callbacks.uiState().isGenerating &&
                chatInputCoordinator.inputText.value.isBlank() &&
                chatInputCoordinator.selectedImageUris.value.isEmpty() &&
                chatInputCoordinator.selectedFileText.value == null &&
                chatInputCoordinator.selectedFileName.value == null
        if (retryText == null || !canRetry) return
        chatInputCoordinator.onInputChange(retryText)
        callbacks.onSendMessage()
    }

    internal fun clearNotices() {
        _noticeQueue.update { emptyList() }
    }
}
