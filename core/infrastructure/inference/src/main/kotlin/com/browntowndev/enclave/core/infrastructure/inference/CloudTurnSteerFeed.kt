package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.consumePendingAtBoundary
import com.browntowndev.enclave.application.usecase.chat.pendingSteer
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit

/**
 * Reads the live turn's pending steer and consumes it only after the engine
 * has folded that same id into a model request.
 */
internal class CloudTurnSteerFeed(
    private val registry: TurnSessionRegistry,
) {
    suspend fun peek(chatId: ChatId): CloudSteerSubmit? {
        val pending = registry.sessionsFor(chatId).firstNotNullOfOrNull { it.pendingSteer() } ?: return null
        return CloudSteerSubmit(id = pending.id.value, verbatim = pending.verbatim)
    }

    suspend fun consumeFolded(
        chatId: ChatId,
        steerId: String,
    ) {
        val session =
            registry.sessionsFor(chatId).firstOrNull { it.pendingSteer()?.id?.value == steerId } ?: return
        session.consumePendingAtBoundary()
    }
}
