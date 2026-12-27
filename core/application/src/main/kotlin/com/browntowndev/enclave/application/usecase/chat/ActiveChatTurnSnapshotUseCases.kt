package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import javax.inject.Inject

class ObserveActiveChatTurnSnapshotUseCase
    @Inject
    constructor(
        private val port: ActiveChatTurnSnapshotPort,
    ) {
        // By message, not by exact key (ENC-1194 chomp): council seats
        // 2..n are published under the primary key, so observing the seat
        // key itself would miss the live snapshot entirely.
        operator fun invoke(key: ActiveChatTurnKey) =
            port.observeForMessage(key.chatId, key.assistantMessageId)
    }

class ClearActiveChatTurnSnapshotUseCase
    @Inject
    constructor(
        private val port: ActiveChatTurnSnapshotPort,
    ) {
        suspend operator fun invoke(key: ActiveChatTurnKey) = port.clear(key)

        /** Clears the entry actually holding [key]'s message, under any key. */
        suspend fun clearForMessage(key: ActiveChatTurnKey) =
            port.clearForMessage(key.chatId, key.assistantMessageId)
    }

class MarkWebSearchSourcesExtractedUseCase
    @Inject
    constructor(
        private val port: ActiveChatTurnSnapshotPort,
    ) {
        suspend operator fun invoke(
            key: ActiveChatTurnKey,
            urls: List<String>,
        ) = port.markWebSearchSourcesExtracted(key, urls)
    }
