package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow

interface TurnSteerPort {
    /**
     * Inserts [row] as pending (ENC-1355: many pending steers may queue for
     * one assistant message, in submission order). False only when a row
     * with [SteerRow.id] already exists.
     */
    suspend fun insertPending(row: SteerRow): Boolean

    /**
     * Rewrites the verbatim of the stored row [id] (ENC-1355 edit flow).
     * Only a PENDING row changes; consumed rows keep the folded verbatim.
     * False when the row is missing or no longer pending.
     */
    suspend fun updatePendingVerbatim(
        id: SteerId,
        verbatim: String,
    ): Boolean

    /** Writes [row] only when the stored phase is still [from]. */
    suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean

    suspend fun load(id: SteerId): SteerRow?

    /**
     * Pending rows in submission (FIFO) order per assistant message
     * (ENC-1355); head-first consumers depend on this order.
     */
    suspend fun pending(): List<SteerRow>

    /**
     * Stored rows already claimed as DEGRADED whose plain save may not have
     * landed (a crash between claim and save). Reconcile presents these to
     * the degrade path so the resume branch can finish the save (ENC-1223).
     */
    suspend fun degraded(): List<SteerRow>
}

interface SteerHandoffPort {
    suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    )

    /** True when the plain user message for [steerId] is already saved, so a resume must not hand off again. */
    suspend fun plainMessageExists(steerId: SteerId): Boolean
}
