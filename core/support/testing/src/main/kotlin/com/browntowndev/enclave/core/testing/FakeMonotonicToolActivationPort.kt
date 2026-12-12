package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/** In-memory [MonotonicToolActivationPort] fake (ENC-709). */
class FakeMonotonicToolActivationPort : MonotonicToolActivationPort {
    private val store = ConcurrentHashMap<ChatId, MutableSet<String>>()

    override fun activatedNames(chatId: ChatId): Set<String> = store[chatId]?.toSet() ?: emptySet()

    override fun recordActivation(
        chatId: ChatId,
        newNames: Set<String>,
    ) {
        if (newNames.isEmpty()) return
        val existing = store.getOrPut(chatId) { CopyOnWriteArraySet() }
        existing.addAll(newNames)
    }

    override fun clearSession(chatId: ChatId) {
        store.remove(chatId)
    }
}
