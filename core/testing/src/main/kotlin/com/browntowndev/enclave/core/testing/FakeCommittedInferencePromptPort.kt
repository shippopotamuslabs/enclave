package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.domain.model.chat.MessageId

/** In-memory [CommittedInferencePromptPort] fake (ENC-266). */
class FakeCommittedInferencePromptPort : CommittedInferencePromptPort {
    val commits = mutableListOf<Pair<MessageId, String>>()
    private val store = mutableMapOf<MessageId, String>()

    override fun commit(
        userMessageId: MessageId,
        content: String,
    ) {
        commits += userMessageId to content
        store[userMessageId] = content
    }

    override fun get(userMessageId: MessageId): String? = store[userMessageId]

    override fun clear(userMessageId: MessageId) {
        store.remove(userMessageId)
    }
}
