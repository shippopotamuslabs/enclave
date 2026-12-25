package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper

/**
 * Chat-level failure notice (ENC-1073): shown in the screen's snackbar host,
 * never in the transcript. Carries the typed kind for action routing plus the
 * plain-language message and the user text to resend on Retry. Raw provider
 * detail, status codes, and exception text never enter this type.
 */
data class ChatNotice(
    val id: Long,
    val kind: ChatInferenceFailureKind,
    val message: String,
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
    private const val PROVIDER_DOWN_MESSAGE = "This model's providers are unavailable right now."

    private val RETRY_KINDS =
        setOf(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            ChatInferenceFailureKind.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.RATE_LIMITED,
            ChatInferenceFailureKind.GENERIC,
        )

    fun messageFor(kind: ChatInferenceFailureKind): String =
        when (kind) {
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            ChatInferenceFailureKind.TRANSPORT_FAILURE,
            -> PROVIDER_DOWN_MESSAGE
            else -> {
                val copy = ChatInferenceErrorCopyMapper.copyFor(kind)
                listOfNotNull(copy.title, copy.hint).joinToString(separator = " ")
            }
        }

    fun actionFor(kind: ChatInferenceFailureKind): ChatNoticeAction? =
        when (kind) {
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED -> ChatNoticeAction.UPGRADE
            in RETRY_KINDS -> ChatNoticeAction.RETRY
            else -> null
        }

    fun noticeFor(
        id: Long,
        kind: ChatInferenceFailureKind,
        retryText: String?,
    ): ChatNotice =
        ChatNotice(
            id = id,
            kind = kind,
            message = messageFor(kind),
            action = actionFor(kind),
            retryText = retryText?.takeIf { it.isNotBlank() },
        )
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
