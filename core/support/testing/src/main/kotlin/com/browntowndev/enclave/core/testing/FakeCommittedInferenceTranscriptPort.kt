package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage

/** In-memory [CommittedInferenceTranscriptPort] fake (ENC-266). */
class FakeCommittedInferenceTranscriptPort : CommittedInferenceTranscriptPort {
    val commits = mutableListOf<Pair<ChatId, List<ChatMessage>>>()
    private val store = mutableMapOf<ChatId, List<ChatMessage>>()

    override fun commit(
        chatId: ChatId,
        messages: List<ChatMessage>,
    ) {
        commits += chatId to messages
        store[chatId] = messages
    }

    override fun get(chatId: ChatId): List<ChatMessage>? = store[chatId]

    override fun clear(chatId: ChatId) {
        store.remove(chatId)
    }
}
