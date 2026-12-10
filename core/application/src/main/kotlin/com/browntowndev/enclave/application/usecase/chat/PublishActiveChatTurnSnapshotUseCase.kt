package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import javax.inject.Inject

/**
 * Publishes an active-turn snapshot through the snapshot port (ENC-523):
 * driving services publish state through this use case, never the port.
 */
class PublishActiveChatTurnSnapshotUseCase
    @Inject
    constructor(
        private val activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
    ) {
        suspend operator fun invoke(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) = activeChatTurnSnapshotPort.publish(key, snapshot)
    }
