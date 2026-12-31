package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MemoryTurnSteerPort : TurnSteerPort {
    private val mutex = Mutex()

    // LinkedHashMap in insertion-order mode (the default): values iterate in
    // insert order, and re-putting an existing key keeps its position, so
    // transitions and verbatim edits never reorder the pending queue (ENC-1355).
    private val rows = LinkedHashMap<SteerId, SteerRow>()

    override suspend fun insertPending(row: SteerRow): Boolean =
        mutex.withLock {
            if (rows.containsKey(row.id)) return false
            rows[row.id] = row
            true
        }

    override suspend fun updatePendingVerbatim(
        id: SteerId,
        verbatim: String,
    ): Boolean =
        mutex.withLock {
            val current = rows[id] ?: return false
            if (current.phase != SteerPhase.PENDING) return false
            rows[id] = current.copy(verbatim = verbatim)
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
