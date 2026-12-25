package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper

/**
 * Chat-level failure notice (ENC-1073): shown in the screen's snackbar host,
 * never in the transcript. Carries only the plain-language message, the
 * action beside Ok, and the user text to resend on Retry. Raw provider
 * detail, status codes, and exception text never enter this type.
 */
data class ChatNotice(
    val id: Long,
    val message: String,
    val subtitle: String? = null,
    val action: ChatNoticeAction? = null,
    val retryText: String? = null,
)

/** The single secondary action a notice offers beside Ok (dismiss). */
enum class ChatNoticeAction {
    RETRY,
    UPGRADE,
}

/**
 * Maps a typed failure kind to snackbar copy and action (ENC-1073).
 * Provider detail is deliberately not passed in: it stays in logs only.
 */
object ChatNoticeMapper {
    /** Title line: the provider-down snackbar override, else the copy title. */
    fun messageFor(kind: ChatInferenceFailureKind): String {
        val copy = ChatInferenceErrorCopyMapper.copyFor(kind)
        return copy.snackbarMessage ?: copy.title
    }

    /** Muted subtitle line: the copy hint, shown under the title (ENC-1073). */
    fun subtitleFor(kind: ChatInferenceFailureKind): String? =
        ChatInferenceErrorCopyMapper.copyFor(kind).hint?.takeIf { it.isNotBlank() }

    fun actionFor(kind: ChatInferenceFailureKind): ChatNoticeAction? =
        ChatInferenceErrorCopyMapper.copyFor(kind).noticeAction

    fun noticeFor(
        id: Long,
        kind: ChatInferenceFailureKind,
        retryText: String?,
    ): ChatNotice {
        val normalizedRetryText = retryText?.takeIf { it.isNotBlank() }
        val mappedAction = actionFor(kind)
        return ChatNotice(
            id = id,
            message = messageFor(kind),
            subtitle = subtitleFor(kind),
            // A Retry with nothing to resend is a dead action: offer Ok only.
            action = if (mappedAction == ChatNoticeAction.RETRY && normalizedRetryText == null) null else mappedAction,
            retryText = normalizedRetryText,
        )
    }
}

/** FIFO queue ops for [ChatNotice] lists (arrival order, deduped by id). */
object ChatNoticeQueue {
    fun enqueue(
        queue: List<ChatNotice>,
        notices: List<ChatNotice>,
    ): List<ChatNotice> {
        val knownIds = queue.mapTo(mutableSetOf()) { it.id }
        val fresh = notices.filter { knownIds.add(it.id) }
        return if (fresh.isEmpty()) queue else queue + fresh
    }

    fun remove(
        queue: List<ChatNotice>,
        noticeId: Long,
    ): List<ChatNotice> = queue.filterNot { it.id == noticeId }
}
