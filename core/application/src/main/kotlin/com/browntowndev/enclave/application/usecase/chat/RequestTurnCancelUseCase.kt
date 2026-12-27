package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import javax.inject.Inject

/**
 * Stop as signal only (ENC-1194 slice E): forwards a user stop to the
 * owning [TurnSession] through the registry. The session performs the
 * terminal transition, persist, and publish; this use case writes
 * nothing itself. No live session for the key means no-op.
 */
open class RequestTurnCancelUseCase
    @Inject
    constructor(
        private val turnSessionRegistry: TurnSessionRegistry,
    ) {
        open suspend operator fun invoke(key: ActiveChatTurnKey) {
            turnSessionRegistry.requestCancel(key)
        }
    }
