package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow

/**
 * In-memory [TurnSteerPort] for tests. Storage delegates to the production
 * [MemoryTurnSteerPort] so the fake tests the same semantics; this class
 * only adds the [failNextWrite] fault hook around the two write operations.
 */
class FakeTurnSteerPort : TurnSteerPort {
    private val delegate = MemoryTurnSteerPort()

    /** When set, the next write that would change a row throws this instead. */
    var failNextWrite: Throwable? = null

    override suspend fun insertPending(row: SteerRow): Boolean {
        if (failNextWrite != null) failIfArmed()
        return delegate.insertPending(row)
    }

    override suspend fun updatePendingVerbatim(
        id: SteerId,
        verbatim: String,
    ): Boolean {
        if (failNextWrite != null && delegate.load(id)?.phase == SteerPhase.PENDING) {
            failIfArmed()
        }
        return delegate.updatePendingVerbatim(id, verbatim)
    }

    override suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean {
        if (failNextWrite != null && delegate.load(row.id)?.phase == from) {
            failIfArmed()
        }
        return delegate.transition(row, from)
    }

    override suspend fun load(id: SteerId): SteerRow? = delegate.load(id)

    override suspend fun pending(): List<SteerRow> = delegate.pending()

    override suspend fun degraded(): List<SteerRow> = delegate.degraded()

    private fun failIfArmed() {
        val failure = failNextWrite ?: return
        failNextWrite = null
        throw failure
    }
}

/** Records each plain user message written for a degraded steer. */
class FakeSteerHandoffPort : SteerHandoffPort {
    val saved = mutableListOf<Triple<ChatId, SteerId, String>>()

    override suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    ) {
        saved += Triple(chatId, steerId, verbatim)
    }

    override suspend fun plainMessageExists(steerId: SteerId): Boolean = saved.any { it.second == steerId }
}
