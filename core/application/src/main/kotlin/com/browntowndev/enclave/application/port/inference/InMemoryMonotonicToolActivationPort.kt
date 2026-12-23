package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shared in-memory [MonotonicToolActivationPort] implementation (ENC-942).
 *
 * This is the one implementation behind both entry points: the production
 * `InMemoryMonotonicToolActivationStore` (in `:core:infrastructure:inference`,
 * bound by Hilt) and the `FakeMonotonicToolActivationPort` test double (in
 * `:core:support:testing`) delegate to it. It lives in the port's own module
 * because that is the only module both consumers already depend on:
 * `:core:support:testing` must not depend on the inference implementation
 * (wrong direction — fakes depend inward on the port), and the inference
 * implementation must not depend on the testing module.
 *
 * Keyed by [ChatId]. No persistence; cleared when the chat is deleted.
 */
class InMemoryMonotonicToolActivationPort : MonotonicToolActivationPort {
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
