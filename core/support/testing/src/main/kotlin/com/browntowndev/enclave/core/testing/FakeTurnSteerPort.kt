package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** In-memory [TurnSteerPort]. One pending steer per assistant message. */
class FakeTurnSteerPort : TurnSteerPort {
    private val mutex = Mutex()
    private val rows = mutableMapOf<SteerId, SteerRow>()

    /** When set, the next write throws this and does not change a row. */
    var failNextWrite: Throwable? = null

    override suspend fun insertPending(row: SteerRow): Boolean =
        mutex.withLock {
            val occupied =
                rows.values.any { existing ->
                    existing.assistantMessageId == row.assistantMessageId &&
                        existing.phase == SteerPhase.PENDING
                }
            if (occupied) return false
            failIfArmed()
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
            failIfArmed()
            rows[row.id] = row
            true
        }

    override suspend fun load(id: SteerId): SteerRow? = mutex.withLock { rows[id] }

    override suspend fun pending(): List<SteerRow> =
        mutex.withLock { rows.values.filter { it.phase == SteerPhase.PENDING } }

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
}
