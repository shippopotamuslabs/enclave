package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.DocumentFirestoreMapper
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.google.firebase.firestore.DocumentSnapshot

internal class DocumentSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryItemEntity> {
    override suspend fun repairForSync(entity: LibraryItemEntity): LibraryItemEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        persistRepaired(repaired)
        return repaired
    }

    private suspend fun persistRepaired(entity: LibraryItemEntity) {
        ctx.daos.libraryItemDao.insertItem(entity)
    }

    override val collectionPath = "documents"

    override suspend fun claimPending() =
        ctx.daos.libraryItemSyncDao.claimPendingBySegmentAndSource("DOCUMENTS", "DOCGEN")

    override suspend fun getClaimedForSync() =
        ctx.daos.libraryItemSyncDao.getClaimedForSyncBySegmentAndSource("DOCUMENTS", "DOCGEN")

    override suspend fun markSynced(entities: List<LibraryItemEntity>) =
        ctx.daos.libraryItemSyncDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LibraryItemEntity) = entity.id

    override suspend fun toFirestore(local: LibraryItemEntity): Map<String, Any?> {
        val messageId = local.messageId
        val resolvedChatId =
            local.chatId?.value
                ?: messageId?.let { ctx.daos.messageDao.getMessageChatIdById(it)?.value }
        return mapOf(
            "message_id" to messageId?.value,
            "chat_id" to resolvedChatId,
            "json" to
                (local.documentJson ?: "").reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = "documentJson",
                    legacyRoomRefs = listOf("DocumentEntity" to "json"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "json",
                ),
            "title" to
                local.title.reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = "title",
                    legacyRoomRefs = listOf("DocumentEntity" to "title"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "title",
                ),
            "author" to
                local.author?.reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = "author",
                    legacyRoomRefs = listOf("DocumentEntity" to "author"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "author",
                ),
            "target_format" to local.targetFormat?.name,
            "created_at" to local.createdAt,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )
    }

    override fun fromFirestore(doc: DocumentSnapshot): LibraryItemEntity? = DocumentFirestoreMapper.fromDocument(ctx, doc)

    override suspend fun upsertLocal(
        entity: LibraryItemEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val messageId = entity.messageId
        if (messageId != null) {
            missingParentSkip(
                parentExists = ctx.daos.messageDao.existsByIdIncludingDeleted(messageId),
                entityKind = "Document",
                entityId = entity.id,
                parentKind = "Message",
                parentId = messageId.value,
            )?.let { return it }
        }
        val existing = ctx.daos.libraryItemDao.getItemById(entity.id)
        if (existing == null || entity.updatedAt > existing.updatedAt) {
            ctx.daos.libraryItemDao.insertItem(entity.copy(pendingSync = 0))
            if (existing?.documentJson != entity.documentJson) {
                ctx.embeddingCoordinator.enqueueDocument(entity.id)
            }
        } else if (entity.updatedAt == existing.updatedAt) {
            val merged = entity.copy(pendingSync = 0)
            if (merged != existing.copy(pendingSync = 0)) {
                ctx.daos.libraryItemDao.insertItem(merged)
                if (existing.documentJson != entity.documentJson) {
                    ctx.embeddingCoordinator.enqueueDocument(entity.id)
                }
            }
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "Document ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.libraryItemMutationDao.softDeleteByIds(listOf(id))
    }
}
