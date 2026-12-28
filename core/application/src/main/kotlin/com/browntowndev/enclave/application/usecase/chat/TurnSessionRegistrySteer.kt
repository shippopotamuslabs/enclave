package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.TurnPhase

/** The unfenced session for [chatId] that still has an active phase. A settling session is not live. */
internal fun TurnSessionRegistry.liveSession(chatId: ChatId): TurnSession? =
    keysSnapshot().firstNotNullOfOrNull { key ->
        sessionFor(key)?.takeIf { session -> session.isSteerable(chatId) }
    }

private fun TurnSession.isSteerable(chatId: ChatId): Boolean {
    if (key.chatId != chatId || fenced) return false
    return phasesSnapshot().values.any { phase -> phase is TurnPhase.Active }
}
