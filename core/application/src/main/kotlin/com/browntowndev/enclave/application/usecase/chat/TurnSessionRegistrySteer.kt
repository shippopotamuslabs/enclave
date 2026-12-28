package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId

internal fun TurnSessionRegistry.liveSession(chatId: ChatId): TurnSession? =
    keysSnapshot().firstNotNullOfOrNull { key ->
        sessionFor(key)?.takeIf { session -> session.key.chatId == chatId && !session.fenced }
    }
