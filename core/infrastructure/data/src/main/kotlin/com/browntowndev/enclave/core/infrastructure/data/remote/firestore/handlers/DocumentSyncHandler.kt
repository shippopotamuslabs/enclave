package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.DocumentFirestoreMapper
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.google.firebase.firestore.DocumentSnapshot

internal class DocumentSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryItemEntity> {
    override suspend fun repairForSync(entity: LibraryItemEntity): LibraryItemEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        ctx.daos.libraryItemDao.insertItem(repaired)
        return repaired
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
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "documentJson", local.id),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "json",
                ),
            "title" to
                local.title.reencryptForFirestore(
                    ctx = ctx,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "title", local.id),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "title",
                ),
            "author" to
                local.author?.reencryptForFirestore(
                    ctx = ctx,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "author", local.id),
                    collectionPath = collectionPath,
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
        val merged = mergedDocument(entity, existing)
        if (existing == null || entity.updatedAt > existing.updatedAt) {
            ctx.daos.libraryItemDao.insertItem(merged)
            if (existing == null || decryptDocumentJson(ctx, existing) != decryptDocumentJson(ctx, merged)) {
                ctx.embeddingCoordinator.enqueueDocument(entity.id)
            }
        } else if (entity.updatedAt == existing.updatedAt) {
            val mergedPlain = SensitiveEntityFieldEncryptors.decrypt(merged, ctx.sensitiveSelfHealer, null)
            val existingPlain = SensitiveEntityFieldEncryptors.decrypt(existing, ctx.sensitiveSelfHealer, null)
            if (mergedPlain != existingPlain.copy(pendingSync = 0)) {
                ctx.daos.libraryItemDao.insertItem(merged)
                if (existingPlain.documentJson != mergedPlain.documentJson) {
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

private fun mergedDocument(
    entity: LibraryItemEntity,
    existing: LibraryItemEntity?,
): LibraryItemEntity {
    if (existing == null) return entity.copy(pendingSync = 0)
    return entity.copy(
        folderId = existing.folderId,
        pinnedInLibrary = existing.pinnedInLibrary,
        pinnedToHistory = existing.pinnedToHistory,
        lastOpenedAt = existing.lastOpenedAt,
        sizeBytes = existing.sizeBytes,
        contentHash = existing.contentHash,
        previewUri = existing.previewUri,
        localUri = existing.localUri,
        remoteUrl = existing.remoteUrl,
        remotePreviewUrl = existing.remotePreviewUrl,
        stagingRemoteUrl = existing.stagingRemoteUrl,
        isInteractiveHtml = existing.isInteractiveHtml,
        extractedText = existing.extractedText,
        stateSchemaJson = existing.stateSchemaJson,
        schemaVersion = existing.schemaVersion,
        schemaHash = existing.schemaHash,
        pendingSync = 0,
    )
}

private fun decryptDocumentJson(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
): String? =
    LibraryLegacyAadRegistry.decryptField(
        healer = ctx.sensitiveSelfHealer,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "documentJson", entity.id),
        value = entity.documentJson,
    )
