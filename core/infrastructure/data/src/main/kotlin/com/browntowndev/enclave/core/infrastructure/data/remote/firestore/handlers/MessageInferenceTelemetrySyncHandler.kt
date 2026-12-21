package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.coalesceTokenFieldsWith
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.messageInferenceTelemetryFromFirestore
import com.browntowndev.enclave.core.infrastructure.data.remote.messageInferenceTelemetryToFirestoreMap
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.google.firebase.firestore.DocumentSnapshot

internal class MessageInferenceTelemetrySyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<MessageInferenceTelemetryEntity> {
    override suspend fun repairForSync(entity: MessageInferenceTelemetryEntity): MessageInferenceTelemetryEntity = entity

    override val collectionPath = "message_inference_telemetry"

    override suspend fun claimPending() = ctx.daos.messageInferenceTelemetryDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.messageInferenceTelemetryDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<MessageInferenceTelemetryEntity>) =
        ctx.daos.messageInferenceTelemetryDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: MessageInferenceTelemetryEntity) = entity.id

    override suspend fun toFirestore(local: MessageInferenceTelemetryEntity): Map<String, Any?> =
        messageInferenceTelemetryToFirestoreMap(local)

    override fun fromFirestore(doc: DocumentSnapshot): MessageInferenceTelemetryEntity? = messageInferenceTelemetryFromFirestore(doc)

    override suspend fun upsertLocal(
        entity: MessageInferenceTelemetryEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        // The telemetry's message parent is a Room foreign key: a cloud doc whose
        // message has not landed locally yet can never be written, and letting
        // Room throw would abort the surrounding sync (ENC-1088, same shape as
        // ENC-928). Report a typed Skipped instead; reconciliation re-scans the
        // cloud collection in dependency order on a later pass, so the doc gets
        // another chance once its parent lands. The check includes soft-deleted
        // rows: they still exist physically and satisfy the foreign key.
        if (ctx.daos.messageDao.getByIdIncludingDeleted(MessageId(entity.messageId)) == null) {
            return UpsertLocalOutcome.Skipped(
                "MessageInferenceTelemetry ${entity.id} references missing Message ${entity.messageId}",
            )
        }
        val existing = ctx.daos.messageInferenceTelemetryDao.getById(entity.id)
        if (existing == null || entity.updatedAt > existing.updatedAt) {
            ctx.daos.messageInferenceTelemetryDao.upsert(entity.copy(pendingSync = 0))
        } else if (entity.updatedAt == existing.updatedAt) {
            val merged = entity.coalesceTokenFieldsWith(existing)
            if (merged != existing.copy(pendingSync = 0)) {
                ctx.daos.messageInferenceTelemetryDao.upsert(merged)
            }
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "MessageInferenceTelemetry ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.messageInferenceTelemetryDao.softDeleteById(id)
    }
}
