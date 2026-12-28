package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition

/** Optional session hooks: drop reporting, post-persist parity, and the steer slot. */
internal class TurnSessionHooks(
    val onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
    val persistParity: TurnPersistParity? = null,
    val steering: TurnSteering = TurnSteering(MemoryTurnSteerPort(), NoopSteerHandoffWriter),
)
