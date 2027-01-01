package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.util.SystemClock

/** Optional session hooks: drop reporting, post-persist parity, the steer slot, and publish gating. */
internal class TurnSessionHooks(
    val onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
    val persistParity: TurnPersistParity? = null,
    val steering: TurnSteering = TurnSteering(MemoryTurnSteerPort(), NoopSteerHandoffWriter),
    val publishCoalescer: TurnPublishCoalescer = TurnPublishCoalescer(SystemClock()),
)
