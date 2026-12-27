package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition

/** Optional session hooks: drop reporting plus post-persist parity steps. */
internal class TurnSessionHooks(
    val onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
    val persistParity: TurnPersistParity? = null,
)
