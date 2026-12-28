package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Steering rows live in [message_transcript_segment] as kind USER_STEER.
 * The row id is the steer id. Assistant segment replace does not delete
 * this kind. Unknown kinds are omitted from the assistant transcript.
 */
@Singleton
class RoomTurnSteerStore
    @Inject
    constructor(
        private val segments: MessageTranscriptSegmentDao,
        private val steers: SteerSegmentDao,
        private val clock: Clock,
    ) : TurnSteerPort {
        private val mutex = Mutex()

        override suspend fun insertPending(row: SteerRow): Boolean =
            mutex.withLock {
                val occupied =
                    steers.activeSteers().any { entity ->
                        entity.messageId == row.assistantMessageId && entity.toSteerRow()?.phase == SteerPhase.PENDING
                    }
                if (occupied) return false
                segments.upsert(row.toEntity(clock.currentTimeMillis()))
                true
            }

        override suspend fun transition(
            row: SteerRow,
            from: SteerPhase,
        ): Boolean =
            mutex.withLock {
                val current = segments.getById(row.id.value)?.toSteerRow() ?: return false
                if (current.phase != from) return false
                segments.upsert(row.toEntity(clock.currentTimeMillis(), deleted = row.phase == SteerPhase.RETRACTED))
                true
            }

        override suspend fun load(id: SteerId): SteerRow? = segments.getById(id.value)?.toSteerRow()

        override suspend fun pending(): List<SteerRow> =
            mutex.withLock {
                steers.activeSteers().mapNotNull { entity ->
                    entity.toSteerRow()?.takeIf { it.phase == SteerPhase.PENDING }
                }
            }
    }

private fun SteerRow.toEntity(
    now: Long,
    deleted: Boolean = false,
): MessageTranscriptSegmentEntity =
    MessageTranscriptSegmentEntity(
        id = id.value,
        messageId = assistantMessageId,
        ordinal = ordinal,
        kind = MessageTranscriptKindEntity.USER_STEER,
        text = SteerRowText.encode(phase, chatId.value, verbatim),
        pendingSync = 1,
        updatedAt = now,
        deleted = deleted,
    )

private fun MessageTranscriptSegmentEntity.toSteerRow(): SteerRow? {
    if (kind != MessageTranscriptKindEntity.USER_STEER) return null
    val decoded = SteerRowText.decode(text) ?: return null
    val (phase, chatId, verbatim) = decoded
    return SteerRow(
        id = SteerId(id),
        assistantMessageId = messageId,
        chatId = ChatId(chatId),
        phase = phase,
        verbatim = verbatim,
        ordinal = ordinal,
    )
}
