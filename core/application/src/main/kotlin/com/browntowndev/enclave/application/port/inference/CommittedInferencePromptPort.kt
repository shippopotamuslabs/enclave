package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Stores the exact user content committed into an inference session for a persisted user message.
 *
 * This content is inference-only context and must not replace the UI-visible message text.
 */
interface CommittedInferencePromptPort {
    fun commit(
        userMessageId: MessageId,
        content: String,
    ): Unit

    fun get(userMessageId: MessageId): String?

    /**
     * Batch read for history reconstruction: one call for all retained user
     * message ids instead of one lookup per message per pass (ENC-640).
     * Implementations backed by storage should override with a single
     * batch query; the default preserves semantics for simple stores.
     * Only ids with a committed prompt are present in the result.
     */
    fun getAll(userMessageIds: List<MessageId>): Map<MessageId, String> =
        userMessageIds.mapNotNull { id -> get(id)?.let { id to it } }.toMap()

    fun clear(userMessageId: MessageId): Unit
}

object NoopCommittedInferencePromptPort : CommittedInferencePromptPort {
    override fun commit(
        userMessageId: MessageId,
        content: String,
    ): Unit = Unit

    override fun get(userMessageId: MessageId): String? = null

    override fun clear(userMessageId: MessageId): Unit = Unit
}
