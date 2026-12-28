package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow

/**
 * Durable steering rows (ENC-1206). [insertPending] and [transition]
 * are compare-and-set: a failed call leaves the stored row unchanged.
 */
interface TurnSteerPort {
    /** Inserts [row] only when this assistant message has no pending steer. */
    suspend fun insertPending(row: SteerRow): Boolean

    /** Writes [row] only when the stored phase is still [from]. */
    suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean

    suspend fun load(id: SteerId): SteerRow?

    suspend fun pending(): List<SteerRow>
}

/** Writes the plain user message a degraded steer becomes. Idempotent by steer id. */
interface SteerHandoffWriter {
    suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    )
}
