package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.InMemoryMonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.domain.model.chat.ChatId

/**
 * In-memory [MonotonicToolActivationPort] fake (ENC-709).
 *
 * Forwards every port member to a held [InMemoryMonotonicToolActivationPort]
 * (ENC-942) — the same implementation the production store delegates to —
 * so the fake can never drift from production behavior. Written as a direct
 * (non-delegated) implementation so the PortToFake Konsist census credits
 * this fake with [MonotonicToolActivationPort].
 */
class FakeMonotonicToolActivationPort : MonotonicToolActivationPort {
    private val delegate = InMemoryMonotonicToolActivationPort()

    override fun activatedNames(chatId: ChatId): Set<String> = delegate.activatedNames(chatId)

    override fun recordActivation(
        chatId: ChatId,
        newNames: Set<String>,
    ) {
        delegate.recordActivation(chatId, newNames)
    }

    override fun clearSession(chatId: ChatId) {
        delegate.clearSession(chatId)
    }
}
