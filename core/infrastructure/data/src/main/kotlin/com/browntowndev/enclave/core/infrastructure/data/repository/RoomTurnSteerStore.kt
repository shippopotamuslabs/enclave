package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.SteerRowCodec
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persists one steer row per assistant message in the transcript table. */
@Singleton
class RoomTurnSteerStore
    @Inject
    constructor(
        private val segments: MessageTranscriptSegmentDao,
        private val steers: SteerSegmentDao,
        private val clock: Clock,
        private val healer: SensitivePersistenceSelfHealer,
    ) : TurnSteerPort {
        private val mutex = Mutex()

        override suspend fun insertPending(row: SteerRow): Boolean =
            mutex.withLock {
                val occupied =
                    steers.activeSteers().any { entity ->
                        entity.messageId == row.assistantMessageId && entity.toSteerRow(healer)?.phase == SteerPhase.PENDING
                    }
                if (occupied) return false
                segments.upsert(row.toEntity(now = clock.currentTimeMillis(), healer = healer))
                true
            }

        override suspend fun transition(
            row: SteerRow,
            from: SteerPhase,
        ): Boolean =
            mutex.withLock {
                val current = segments.getById(row.id.value)?.toSteerRow(healer) ?: return false
                if (current.phase != from) return false
                segments.upsert(
                    row.toEntity(
                        now = clock.currentTimeMillis(),
                        healer = healer,
                        deleted = row.phase == SteerPhase.RETRACTED,
                    ),
                )
                true
            }

        override suspend fun load(id: SteerId): SteerRow? = segments.getById(id.value)?.toSteerRow(healer)

        override suspend fun pending(): List<SteerRow> =
            mutex.withLock {
                steers.activeSteers().mapNotNull { entity ->
                    entity.toSteerRow(healer)?.takeIf { it.phase == SteerPhase.PENDING }
                }
            }

        override suspend fun degraded(): List<SteerRow> =
            mutex.withLock {
                steers.activeSteers().mapNotNull { entity ->
                    entity.toSteerRow(healer)?.takeIf { it.phase == SteerPhase.DEGRADED_TO_NEXT_TURN }
                }
            }
    }

private fun SteerRow.toEntity(
    now: Long,
    healer: SensitivePersistenceSelfHealer,
    deleted: Boolean = false,
): MessageTranscriptSegmentEntity {
    val plain =
        MessageTranscriptSegmentEntity(
            id = id.value,
            messageId = assistantMessageId,
            ordinal = ordinal,
            kind = MessageTranscriptKindEntity.USER_STEER,
            text =
                SteerRowCodec.encode(
                    phase = phase,
                    chatId = chatId.value,
                    verbatim = verbatim,
                ),
            pendingSync = 1,
            updatedAt = now,
            deleted = deleted,
        )
    return SensitiveEntityFieldEncryptors.encrypt(plain, healer)
}

private fun MessageTranscriptSegmentEntity.toSteerRow(healer: SensitivePersistenceSelfHealer): SteerRow? {
    if (kind != MessageTranscriptKindEntity.USER_STEER) return null
    val plain = SensitiveEntityFieldEncryptors.decrypt(this, healer)
    val decoded = SteerRowCodec.decode(plain.text) ?: return null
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
