package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MemoryTurnSteerPort : TurnSteerPort {
    private val mutex = Mutex()
    private val rows = mutableMapOf<SteerId, SteerRow>()

    override suspend fun insertPending(row: SteerRow): Boolean =
        mutex.withLock {
            val occupied =
                rows.values.any { existing ->
                    existing.assistantMessageId == row.assistantMessageId &&
                        existing.phase == SteerPhase.PENDING
                }
            if (occupied) return false
            rows[row.id] = row
            true
        }

    override suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean =
        mutex.withLock {
            val current = rows[row.id] ?: return false
            if (current.phase != from) return false
            rows[row.id] = row
            true
        }

    override suspend fun load(id: SteerId): SteerRow? = mutex.withLock { rows[id] }

    override suspend fun pending(): List<SteerRow> =
        mutex.withLock { rows.values.filter { it.phase == SteerPhase.PENDING } }

    override suspend fun degraded(): List<SteerRow> =
        mutex.withLock { rows.values.filter { it.phase == SteerPhase.DEGRADED_TO_NEXT_TURN } }
}
