package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorRowUi
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorUi
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction

/**
 * Transient turn-level failure notice queued by the ViewModel and projected into [ChatTurnErrorRowUi].
 * Never persisted to message storage and never appended as a chat message.
 */
@Immutable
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
) {
    fun toTurnErrorUi(): ChatTurnErrorUi =
        ChatTurnErrorUi(
            id = "turn-error-$id",
            title = title,
            body = body,
            primaryAction = action,
            correlationId = correlationId,
        )

    fun toRowUi(): ChatTurnErrorRowUi =
        ChatTurnErrorRowUi(
            noticeId = id,
            statusLabel = if (isPartialStream) "Response stopped early" else "Not sent",
            canRetry = retryText != null && action != null,
            cardVisible = !cardDismissed,
            error = toTurnErrorUi(),
        )
}

object ChatNoticeMapper {
    fun titleFor(kind: ChatInferenceFailureKind): String =
        ChatInferenceErrorCopyMapper.copyFor(kind).title

    fun bodyFor(kind: ChatInferenceFailureKind): String =
        ChatInferenceErrorCopyMapper.copyFor(kind).body

    fun actionFor(kind: ChatInferenceFailureKind): ChatTurnErrorAction? =
        ChatInferenceErrorCopyMapper.copyFor(kind).action

    fun noticeFor(
        id: Long,
        kind: ChatInferenceFailureKind,
        retryText: String?,
        context: ChatNoticeContext = ChatNoticeContext(),
    ): ChatNotice {
        val normalizedRetryText = retryText?.takeIf { it.isNotBlank() }
        val copy = ChatInferenceErrorCopyMapper.copyFor(kind, isPartialStream = context.isPartialStream)
        val effectiveAction =
            if (copy.action == ChatTurnErrorAction.RETRY && normalizedRetryText == null) {
                null
            } else {
                copy.action
            }
        return ChatNotice(
            id = id,
            title = copy.title,
            body = copy.body,
            action = effectiveAction,
            retryText = normalizedRetryText,
            targetMessageId = context.targetMessageId,
            isPartialStream = context.isPartialStream,
            correlationId = context.correlationId,
        )
    }
}

/** Optional notice context (ENC-1437 grouping): failure target, partial-stream flag, and correlation id. */
data class ChatNoticeContext(
    val targetMessageId: String? = null,
    val isPartialStream: Boolean = false,
    val correlationId: String? = null,
)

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
