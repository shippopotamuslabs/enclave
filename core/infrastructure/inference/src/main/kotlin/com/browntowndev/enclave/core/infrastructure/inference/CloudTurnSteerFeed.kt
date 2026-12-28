package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.consumePendingAtBoundary
import com.browntowndev.enclave.application.usecase.chat.pendingSteer
import com.browntowndev.enclave.application.usecase.chat.rollbackFoldedSteer
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit

internal class CloudTurnSteerFeed(
    private val registry: TurnSessionRegistry,
) {
    suspend fun peek(key: ActiveChatTurnKey): CloudSteerSubmit? {
        val pending = registry.sessionFor(key)?.pendingSteer() ?: return null
        return CloudSteerSubmit(id = pending.id.value, verbatim = pending.verbatim)
    }

    /** True only when [steerId] was the pending steer and is now consumed. */
    suspend fun consumeFolded(
        key: ActiveChatTurnKey,
        steerId: String,
    ): Boolean = registry.sessionFor(key)?.consumePendingAtBoundary(SteerId(steerId)) != null

    /** True only when [steerId] was fold-consumed and is now pending again (ENC-1232). */
    suspend fun rollbackFolded(
        key: ActiveChatTurnKey,
        steerId: String,
    ): Boolean = registry.sessionFor(key)?.rollbackFoldedSteer(SteerId(steerId)) ?: false
}
