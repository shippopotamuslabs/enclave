package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorAction
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorUi
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper

/**
 * Transient turn-level failure notice rendered inline on the failed turn.
 * Never persisted to message storage and never appended as a chat message.
 */
data class ChatNotice(
    val id: Long,
    val title: String,
    val body: String,
    val action: ChatTurnErrorAction? = null,
    val retryText: String? = null,
    val targetMessageId: String? = null,
    val isPartialStream: Boolean = false,
    val correlationId: String? = null,
    val cardDismissed: Boolean = false,
    val kind: ChatInferenceFailureKind = ChatInferenceFailureKind.UNKNOWN,
) {
    fun toTurnErrorUi(): ChatTurnErrorUi =
        ChatTurnErrorUi(
            id = "turn-error-$id",
            title = title,
            body = body,
            primaryAction = action,
            correlationId = correlationId,
        )
}

object ChatNoticeMapper {
    fun titleFor(kind: ChatInferenceFailureKind): String =
        ChatInferenceErrorCopyMapper.copyFor(kind).title

    fun bodyFor(kind: ChatInferenceFailureKind): String =
        ChatInferenceErrorCopyMapper.copyFor(kind).body

    fun actionFor(kind: ChatInferenceFailureKind): ChatTurnErrorAction? =
        ChatInferenceErrorCopyMapper.copyFor(kind).action

    @Suppress("LongParameterList")
    fun noticeFor(
        id: Long,
        kind: ChatInferenceFailureKind,
        retryText: String?,
        targetMessageId: String? = null,
        isPartialStream: Boolean = false,
        correlationId: String? = null,
    ): ChatNotice {
        val normalizedRetryText = retryText?.takeIf { it.isNotBlank() }
        val mappedAction = actionFor(kind)
        val effectiveAction =
            if (mappedAction == ChatTurnErrorAction.RETRY && normalizedRetryText == null) {
                null
            } else {
                mappedAction
            }
        val title =
            if (isPartialStream) "The response didn't finish" else titleFor(kind)
        val body =
            if (isPartialStream) {
                "Retry to send your message again. Your partial text stays above."
            } else {
                bodyFor(kind)
            }
        return ChatNotice(
            id = id,
            title = title,
            body = body,
            action = effectiveAction,
            retryText = normalizedRetryText,
            targetMessageId = targetMessageId,
            isPartialStream = isPartialStream,
            correlationId = correlationId,
            kind = kind,
        )
    }
}

object ChatNoticeQueue {
    fun enqueue(
        queue: List<ChatNotice>,
        notices: List<ChatNotice>,
    ): List<ChatNotice> {
        val knownIds = queue.mapTo(mutableSetOf()) { it.id }
        val fresh = notices.filter { knownIds.add(it.id) }
        return if (fresh.isEmpty()) queue else queue + fresh
    }

    fun dismissCard(
        queue: List<ChatNotice>,
        noticeId: Long,
    ): List<ChatNotice> =
        queue.map { notice ->
            if (notice.id == noticeId) notice.copy(cardDismissed = true) else notice
        }

    fun remove(
        queue: List<ChatNotice>,
        noticeId: Long,
    ): List<ChatNotice> = queue.filterNot { it.id == noticeId }
}
